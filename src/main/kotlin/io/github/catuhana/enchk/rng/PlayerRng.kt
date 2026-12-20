package io.github.catuhana.enchk.rng

import io.github.catuhana.enchk.Enchk.logger
import io.github.catuhana.enchk.Registrable
import io.github.catuhana.enchk.util.Chat
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientEntityEvents
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.minecraft.client.Minecraft
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.Registries
import net.minecraft.network.chat.Component
import net.minecraft.tags.BlockTags
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.ExperienceOrb
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.ItemUseAnimation
import net.minecraft.world.item.component.Consumable
import net.minecraft.world.item.consume_effects.ApplyStatusEffectsConsumeEffect
import net.minecraft.world.item.consume_effects.TeleportRandomlyConsumeEffect
import net.minecraft.world.item.enchantment.EnchantmentEffectComponents
import net.minecraft.world.item.enchantment.EnchantmentHelper
import net.minecraft.world.item.enchantment.Enchantments
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.max

sealed interface PlayerCrackState {
    val translationKey: String

    data object Uncracked : PlayerCrackState {
        override val translationKey = "enchk.rng.state.uncracked"
    }

    data object Cracking : PlayerCrackState {
        override val translationKey = "enchk.rng.state.cracking"
    }

    data object EnchantmentCracking1 : PlayerCrackState {
        override val translationKey = "enchk.rng.state.ench_cracking_1"
    }

    data class HalfCracked(val firstXpSeed: Int) : PlayerCrackState {
        override val translationKey = "enchk.rng.state.half_cracked"
    }

    data class EnchantmentCracking2(val firstXpSeed: Int) : PlayerCrackState {
        override val translationKey = "enchk.rng.state.ench_cracking_2"
    }

    data class Cracked(val seed: Long) : PlayerCrackState {
        override val translationKey = "enchk.rng.state.cracked"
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

sealed interface RngEvent {
    val type: RngCallType

    data class Maintained(override val type: RngCallType) : RngEvent

    data class Enchanted(val nextXpSeed: Int?, val item: Item, val slot: Int) : RngEvent {
        override val type: RngCallType = RngCallType.ENCHANTING
    }

    data class Reset(override val type: RngCallType) : RngEvent
}

fun interface RngEventListener {
    fun onRngEvent(event: RngEvent)
}

internal object PlayerRng : Registrable {
    private const val MULTIPLIER: Long = 0x5DEECE66DL
    private const val ADDEND: Long = 0xBL
    const val MASK: Long = (1L shl 48) - 1

    private const val INVERSE_MULTIPLIER_4: Long = 0xDBA6ED0471F1L
    private const val INVERSE_ADDEND_4: Long = 0x25493D2C3B3CL

    private data class ExpectedDrop(val allowUncracked: Boolean)

    private val listeners = CopyOnWriteArrayList<RngEventListener>()
    private var expectedDrop: ExpectedDrop? = null

    var state: PlayerCrackState = PlayerCrackState.Uncracked
        private set

    val currentSeed: Long?
        get() = when (val current = state) {
            is PlayerCrackState.Cracked -> current.seed
            else -> null
        }

    override fun register() {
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

    fun addListener(listener: RngEventListener): () -> Unit {
        listeners.add(listener)

        return { listeners.remove(listener) }
    }

    fun <T> expectDrop(allowUncracked: Boolean, block: () -> T): T {
        val previous = expectedDrop
        expectedDrop = ExpectedDrop(allowUncracked)

        return try {
            block()
        } finally {
            expectedDrop = previous
        }
    }

    fun beginCracking() {
        state = PlayerCrackState.Cracking
    }

    fun setCracked(seed: Long) {
        state = PlayerCrackState.Cracked(seed and MASK)
    }

    fun resetSilently() {
        state = PlayerCrackState.Uncracked
    }

    /**
     * 2-enchant player-seed cracking fallback: derives the 48-bit player LCG seed from
     * two consecutive cracked 32-bit XP seeds.
     */
    fun onXpSeedCracked(xpSeed: Int) {
        when (val current = state) {
            PlayerCrackState.EnchantmentCracking1 -> {
                state = PlayerCrackState.HalfCracked(xpSeed)
            }

            is PlayerCrackState.EnchantmentCracking2 -> {
                val firstXpSeed = current.firstXpSeed

                val firstMax = firstXpSeed.toUInt().toLong() + 1L
                val firstMin = firstXpSeed.toUInt().toLong()
                val secondMax = xpSeed.toUInt().toLong() + 1L

                val firstCoefficient = (24667315L * firstMax + 18218081L * secondMax) shr 32
                val secondCoefficient = (-4824621L * firstMin + 7847617L * secondMax) shr 32

                var seed = (7847617L * firstCoefficient - 18218081L * secondCoefficient) and MASK
                var valid = (seed ushr 16).toInt() == firstXpSeed
                seed = (seed * MULTIPLIER + ADDEND) and MASK

                if ((seed ushr 16).toInt() != xpSeed) {
                    valid = false
                }

                if (valid) {
                    setCracked(seed)
                } else {
                    resetSilently()

                    logger.warn(
                        "Invalid player RNG information from consecutive XP seeds. Has the server got unknown mods, is there a desync, or has an operator used /give?"
                    )
                }
            }

            else -> Unit
        }
    }

    fun advanceSeed(seed: Long, calls: Long): Long {
        var stepMultiplier = MULTIPLIER
        var stepAddend = ADDEND

        var accumulatedMultiplier = 1L
        var accumulatedAddend = 0L

        var remaining = calls
        while (remaining > 0L) {
            if ((remaining and 1L) != 0L) {
                accumulatedMultiplier = (accumulatedMultiplier * stepMultiplier) and MASK
                accumulatedAddend = (accumulatedAddend * stepMultiplier + stepAddend) and MASK
            }

            stepAddend = (stepAddend * (stepMultiplier + 1L)) and MASK
            stepMultiplier = (stepMultiplier * stepMultiplier) and MASK

            remaining = remaining ushr 1
        }

        return (seed * accumulatedMultiplier + accumulatedAddend) and MASK
    }

    fun peekNextInt(seed: Long): Int =
        (((seed * MULTIPLIER + ADDEND) and MASK) ushr 16).toInt()

    fun unthrowItem() {
        val current = state
        if (current is PlayerCrackState.Cracked) {
            state = PlayerCrackState.Cracked((current.seed * INVERSE_MULTIPLIER_4 + INVERSE_ADDEND_4) and MASK)
        }
    }

    @JvmStatic
    fun reset(reason: RngCallType) {
        clearAndWarnIfTracked(reason)
        notifyListeners(RngEvent.Reset(reason))
    }

    @JvmStatic
    fun onDropItem() {
        val drop = expectedDrop
        if (drop != null) {
            expectedDrop = null

            when (val current = state) {
                is PlayerCrackState.Cracked -> {
                    state = PlayerCrackState.Cracked(advanceSeed(current.seed, 4L))

                    return
                }

                else -> {
                    if (drop.allowUncracked) return
                }
            }
        }

        maintainOrReset(RngCallType.DROP_ITEM, calls = 4)
    }

    @JvmStatic
    fun onConsume(stack: ItemStack, particleCount: Int, remainingTicks: Int, consumable: Consumable) {
        val callType = when (consumable.animation()) {
            ItemUseAnimation.EAT -> RngCallType.FOOD
            ItemUseAnimation.DRINK -> RngCallType.DRINK
            else -> RngCallType.CONSUME
        }

        val event = when (val current = state) {
            is PlayerCrackState.Cracked -> {
                if (remainingTicks > 0 || particleCount == 16) {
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

                RngEvent.Maintained(callType)
            }

            else -> {
                clearAndWarnIfTracked(callType)

                RngEvent.Reset(callType)
            }
        }

        notifyListeners(event)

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
    fun onEnchantedItem(item: Item, slot: Int) {
        when (val current = state) {
            is PlayerCrackState.Cracked -> {
                val nextSeed = advanceSeed(current.seed, 1L)
                val nextXpSeed = (nextSeed ushr 16).toInt()
                state = PlayerCrackState.Cracked(nextSeed)

                notifyListeners(RngEvent.Enchanted(nextXpSeed, item, slot))
            }

            is PlayerCrackState.HalfCracked -> {
                state = PlayerCrackState.EnchantmentCracking2(current.firstXpSeed)

                notifyListeners(RngEvent.Enchanted(nextXpSeed = null, item, slot))
            }

            PlayerCrackState.Uncracked,
            PlayerCrackState.EnchantmentCracking1,
            is PlayerCrackState.EnchantmentCracking2 -> {
                state = PlayerCrackState.EnchantmentCracking1

                notifyListeners(RngEvent.Enchanted(nextXpSeed = null, item, slot))
            }

            PlayerCrackState.Cracking -> {
                reset(RngCallType.ENCHANTING)
            }
        }
    }

    @JvmStatic
    fun checkSoulSpeed(player: LocalPlayer) {
        if (player.hasSoulSpeed()
            && player.level().getBlockState(player.blockPosBelowThatAffectsMyMovement).`is`(BlockTags.SOUL_SPEED_BLOCKS)
        ) {
            reset(RngCallType.SOUL_SPEED)
        }
    }

    private fun maintainOrReset(callType: RngCallType, calls: Int) {
        val event = when (val current = state) {
            is PlayerCrackState.Cracked -> {
                state = PlayerCrackState.Cracked(advanceSeed(current.seed, calls.toLong()))

                RngEvent.Maintained(callType)
            }

            else -> {
                clearAndWarnIfTracked(callType)

                RngEvent.Reset(callType)
            }
        }

        notifyListeners(event)
    }

    private fun clearAndWarnIfTracked(reason: RngCallType) {
        if (state !is PlayerCrackState.Uncracked) {
            Chat.sendError("enchk.rng.reset", reason.resetMessage)

            state = PlayerCrackState.Uncracked
        }
    }

    private fun notifyListeners(event: RngEvent) {
        for (listener in listeners) {
            listener.onRngEvent(event)
        }
    }

    private fun LocalPlayer.hasSoulSpeed(): Boolean {
        val holder = registryAccess().lookupOrThrow(Registries.ENCHANTMENT)
            .get(Enchantments.SOUL_SPEED)
            .orElse(null) ?: return false

        return EquipmentSlot.VALUES.any { getItemBySlot(it).enchantments.getLevel(holder) > 0 }
    }
}
