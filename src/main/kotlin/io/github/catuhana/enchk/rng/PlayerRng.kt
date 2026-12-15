package io.github.catuhana.enchk.rng

import io.github.catuhana.enchk.interfaces.ICreativeSlot
import io.github.catuhana.enchk.util.Chat
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientEntityEvents
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.Registries
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceKey
import net.minecraft.tags.BlockTags
import net.minecraft.util.Prediction
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.ExperienceOrb
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.inventory.ContainerInput
import net.minecraft.world.inventory.Slot
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.ItemUseAnimation
import net.minecraft.world.item.Items
import net.minecraft.world.item.component.Consumable
import net.minecraft.world.item.consume_effects.ApplyStatusEffectsConsumeEffect
import net.minecraft.world.item.consume_effects.TeleportRandomlyConsumeEffect
import net.minecraft.world.item.enchantment.Enchantment
import net.minecraft.world.item.enchantment.EnchantmentEffectComponents
import net.minecraft.world.item.enchantment.EnchantmentHelper
import net.minecraft.world.item.enchantment.Enchantments
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.max

sealed interface PlayerCrackState {
    val translationKey: String
    val knowsSeed: Boolean get() = false

    data object Uncracked : PlayerCrackState {
        override val translationKey = "enchk.rng.state.uncracked"
    }

    data object Cracking : PlayerCrackState {
        override val translationKey = "enchk.rng.state.cracking"
    }

    data object EnchCracking1 : PlayerCrackState {
        override val translationKey = "enchk.rng.state.ench_cracking_1"
    }

    data class HalfCracked(val firstXpSeed: Int) : PlayerCrackState {
        override val translationKey = "enchk.rng.state.half_cracked"
    }

    data class EnchCracking2(val firstXpSeed: Int) : PlayerCrackState {
        override val translationKey = "enchk.rng.state.ench_cracking_2"
    }

    data class Cracked(val seed: Long) : PlayerCrackState {
        override val translationKey = "enchk.rng.state.cracked"
        override val knowsSeed = true
    }
}

enum class RngCallType(key: String) {
    AMETHYST_CHIME("amethystChime"),
    ANVIL("anvil"),
    CONSUME("consume"),
    CONSUME_STATUS_EFFECTS("consumeStatusEffects"),
    CROSSBOW("crossbow"),
    DESYNC("desync"),
    DRINK("drink"),
    DROP_ITEM("dropItem"),
    ENCHANTING("enchanting"),
    ENTER_WATER("enterWater"),
    ENTITY_CRAMMING("entityCramming"),
    EQUIP_ITEM("equipItem"),
    FALL_FLYING("fallFlying"),
    FIRE_EXTINGUISH("fireExtinguish"),
    FOOD("food"),
    GIVE("give"),
    MENDING("mending"),
    PLAYER_HURT("playerHurt"),
    RECREATED("recreated"),
    SHOULDER_PARROT("shoulderParrot"),
    SOUL_SPEED("soulSpeed"),
    SPRINT("sprint"),
    SWIM("swim"),
    TELEPORT("teleport"),
    XP("xp");

    val resetMessage: Component = Component.translatable("enchk.rng.reset.$key")
}

class RngCallEvent(val type: RngCallType, var maintained: Boolean) {
    var maintainedEvenIfUnknown: Boolean = false
}

fun interface RngCallListener {
    fun onRngCall(event: RngCallEvent)
}

object PlayerRng {
    const val MULTIPLIER: Long = 0x5DEECE66DL
    const val ADDEND: Long = 0xBL
    const val MASK: Long = (1L shl 48) - 1

    private const val INV_MULTIPLIER_4: Long = 0xDBA6ED0471F1L
    private const val INV_ADDEND_4: Long = 0x25493D2C3B3CL

    private val listeners = CopyOnWriteArrayList<RngCallListener>()

    var state: PlayerCrackState = PlayerCrackState.Uncracked
        private set

    val currentSeed: Long?
        get() = (state as? PlayerCrackState.Cracked)?.seed

    sealed interface ThrowResult {
        data object Success : ThrowResult
        data object Busy : ThrowResult

        sealed interface Failure : ThrowResult {
            fun sendError()
        }

        data object NotEnoughItems : Failure {
            override fun sendError() {
                Chat.sendError("enchk.rng.throw.notEnoughItems")
                Chat.sendHelp("enchk.rng.throw.notEnoughItems.help")
            }
        }

        data object Throttled : Failure {
            override fun sendError() {
                Chat.sendError("enchk.rng.throw.throttled")
                Chat.sendHelp("enchk.rng.throw.throttled.help")
            }
        }
    }

    internal fun registerEvents() {
        ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register { _, _ ->
            reset(RngCallType.RECREATED)
        }

        ClientPlayConnectionEvents.DISCONNECT.register { _, _ ->
            resetSilently()
        }

        ClientTickEvents.END_CLIENT_TICK.register { client ->
            val player = client.player ?: return@register
            if (player.shoulderParrotLeft.isPresent || player.shoulderParrotRight.isPresent) {
                reset(RngCallType.SHOULDER_PARROT)
            }
        }

        ClientEntityEvents.ENTITY_UNLOAD.register { entity, _ ->
            if (entity !is ExperienceOrb) return@register

            val player = Minecraft.getInstance().player ?: return@register

            if (player.boundingBox.inflate(1.25, 0.75, 1.25).intersects(entity.boundingBox)) {
                onXpOrb()

                for (slot in EquipmentSlot.VALUES) {
                    val stack = player.getItemBySlot(slot)
                    if (EnchantmentHelper.has(stack, EnchantmentEffectComponents.REPAIR_WITH_XP) && stack.isDamaged) {
                        reset(RngCallType.MENDING)
                        break
                    }
                }
            }
        }
    }

    fun addListener(listener: RngCallListener): () -> Unit {
        listeners.add(listener)

        return { listeners.remove(listener) }
    }

    fun beginCracking() {
        state = PlayerCrackState.Cracking
    }

    fun setCracked(seed: Long) {
        state = PlayerCrackState.Cracked(seed and MASK)
    }

    fun updateState(newState: PlayerCrackState) {
        state = newState
    }

    fun resetSilently() {
        state = PlayerCrackState.Uncracked
    }

    fun advanceSeed(seed: Long, calls: Long): Long {
        var curA = MULTIPLIER
        var curC = ADDEND

        var accA = 1L
        var accC = 0L

        var remaining = calls
        while (remaining > 0L) {
            if ((remaining and 1L) != 0L) {
                accA = (accA * curA) and MASK
                accC = (accC * curA + curC) and MASK
            }

            curC = (curC * (curA + 1L)) and MASK
            curA = (curA * curA) and MASK

            remaining = remaining ushr 1
        }

        return (seed * accA + accC) and MASK
    }

    fun peekNextInt(seed: Long): Int =
        (((seed * MULTIPLIER + ADDEND) and MASK) ushr 16).toInt()

    fun unthrowItem() {
        val cracked = state as? PlayerCrackState.Cracked ?: return
        state = PlayerCrackState.Cracked((cracked.seed * INV_MULTIPLIER_4 + INV_ADDEND_4) and MASK)
    }

    @JvmStatic
    fun reset(reason: RngCallType) {
        resetInternal(reason, notifyListeners = true)
    }

    @JvmStatic
    fun onDropItem() {
        maintainOrReset(RngCallType.DROP_ITEM, calls = 4)
    }

    @JvmStatic
    fun onConsume(stack: ItemStack, particleCount: Int, remainingTicks: Int, consumable: Consumable) {
        val callType = when (consumable.animation()) {
            ItemUseAnimation.EAT -> RngCallType.FOOD
            ItemUseAnimation.DRINK -> RngCallType.DRINK
            else -> RngCallType.CONSUME
        }

        val event = RngCallEvent(callType, maintained = state.knowsSeed)
        notifyListeners(event)

        val current = state
        when {
            event.maintained && current is PlayerCrackState.Cracked -> {
                if (remainingTicks <= 0 && particleCount != 16) {
                    return
                }

                val soundCalls = when {
                    consumable.sound().isEmpty -> 0
                    consumable.animation() == ItemUseAnimation.DRINK -> 1
                    else -> 3
                }
                val particleCalls = if (consumable.hasConsumeParticles()) particleCount * 4 else 0
                val finishFoodCalls = if (particleCount == 16 && stack.has(DataComponents.FOOD)) {
                    if (consumable.sound().isEmpty) 1 else 3
                } else {
                    0
                }

                val calls = soundCalls + particleCalls + finishFoodCalls
                if (calls > 0) {
                    state = PlayerCrackState.Cracked(advanceSeed(current.seed, calls.toLong()))
                }
            }

            event.maintainedEvenIfUnknown -> Unit
            else -> resetInternal(callType, notifyListeners = false)
        }

        if (particleCount == 16) {
            onConsumeEffects(consumable)
        }
    }

    private fun onConsumeEffects(consumable: Consumable) {
        for (effect in consumable.onConsumeEffects()) {
            when (effect) {
                is ApplyStatusEffectsConsumeEffect -> maintainOrReset(RngCallType.CONSUME_STATUS_EFFECTS, calls = 1)
                is TeleportRandomlyConsumeEffect -> reset(RngCallType.TELEPORT)
            }
        }
    }

    @JvmStatic
    fun onEquipItem() {
        maintainOrReset(RngCallType.EQUIP_ITEM, calls = 2)
    }

    @JvmStatic
    fun onAnvilUse() {
        maintainOrReset(RngCallType.ANVIL, calls = 1)
    }

    @JvmStatic
    fun onCrossbowUse(projectileCount: Int) {
        val calls = max(0, projectileCount - 1)
        if (calls > 0) {
            maintainOrReset(RngCallType.CROSSBOW, calls = calls)
        }
    }

    @JvmStatic
    fun onXpOrb() {
        reset(RngCallType.XP)
    }

    @JvmStatic
    fun onEnchantedItem() {
        maintainOrReset(RngCallType.ENCHANTING, calls = 1)
    }

    @JvmStatic
    fun checkSoulSpeed(player: LocalPlayer) {
        if (player.enchantmentLevel(Enchantments.SOUL_SPEED) > 0
            && player.level().getBlockState(player.blockPosBelowThatAffectsMyMovement).`is`(BlockTags.SOUL_SPEED_BLOCKS)
        ) {
            reset(RngCallType.SOUL_SPEED)
        }
    }

    fun throwItem(): ThrowResult {
        val minecraft = Minecraft.getInstance()

        val player = minecraft.player ?: return ThrowResult.NotEnoughItems
        val gameMode = minecraft.gameMode ?: return ThrowResult.NotEnoughItems

        if (!player.canDropItems()) {
            return ThrowResult.Throttled
        }

        val isInContainer = minecraft.gui.screen() is AbstractContainerScreen<*>
                && minecraft.gui.screen() !is CreativeModeInventoryScreen
        if (player.hasInfiniteMaterials() && !isInContainer) {
            val stackToDrop = ItemStack(Items.COBBLESTONE)

            player.drop(stackToDrop, true, Prediction.PREDICTED)
            gameMode.handleCreativeModeItemDrop(stackToDrop)

            return ThrowResult.Success
        }

        if (!player.containerMenu.carried.isEmpty) {
            return ThrowResult.Busy
        }

        val slot = findBestThrowSlot(player, player.containerMenu.slots) ?: return ThrowResult.NotEnoughItems
        gameMode.handleContainerInput(
            player.containerMenu.containerId,
            slot.index,
            0,
            ContainerInput.THROW,
            player
        )

        return ThrowResult.Success
    }

    private fun findBestThrowSlot(player: LocalPlayer, slots: List<Slot>): Slot? {
        val eligible = slots.filter { slot ->
            slot.hasItem()
                    && slot !is ICreativeSlot
                    && slot.allowModification(player)
                    && !EnchantmentHelper.has(slot.item, EnchantmentEffectComponents.PREVENT_ARMOR_CHANGE)
                    && slot.item.item != Items.CHORUS_FRUIT
        }

        if (eligible.isEmpty()) return null

        val countsByItem = mutableMapOf<Item, Int>()

        for (slot in eligible) {
            val item = slot.item.item

            countsByItem[item] = (countsByItem[item] ?: 0) + slot.item.count
        }

        val preferredItem = countsByItem.entries.maxWith(
            compareBy<Map.Entry<Item, Int>> { it.key.defaultMaxStackSize }.thenBy { it.value }
        ).key

        return eligible.first { it.item.item == preferredItem }
    }

    private fun maintainOrReset(callType: RngCallType, calls: Int) {
        val event = RngCallEvent(callType, maintained = state.knowsSeed)

        notifyListeners(event)

        val current = state
        when {
            event.maintained && current is PlayerCrackState.Cracked -> {
                state = PlayerCrackState.Cracked(advanceSeed(current.seed, calls.toLong()))
            }

            event.maintainedEvenIfUnknown -> Unit

            else -> resetInternal(callType, notifyListeners = false)
        }
    }

    private fun resetInternal(reason: RngCallType, notifyListeners: Boolean) {
        if (notifyListeners) {
            notifyListeners(RngCallEvent(reason, maintained = false))
        }

        if (state !is PlayerCrackState.Uncracked) {
            Chat.sendFeedback(
                Component.translatable("enchk.rng.reset", reason.resetMessage)
                    .withStyle(ChatFormatting.RED)
                    .append(" ")
                    .append(Chat.syncButton("enchk.commands.button.resync"))
            )

            state = PlayerCrackState.Uncracked
        }
    }

    private fun notifyListeners(event: RngCallEvent) {
        for (listener in listeners) {
            listener.onRngCall(event)
        }
    }

    private fun LivingEntity.enchantmentLevel(key: ResourceKey<Enchantment>): Int {
        val holder = registryAccess().lookupOrThrow(Registries.ENCHANTMENT).get(key).orElse(null) ?: return 0
        var maxLevel = 0

        for (slot in EquipmentSlot.VALUES) {
            val level = getItemBySlot(slot).enchantments.getLevel(holder)
            if (level > maxLevel) {
                maxLevel = level
            }
        }

        return maxLevel
    }
}
