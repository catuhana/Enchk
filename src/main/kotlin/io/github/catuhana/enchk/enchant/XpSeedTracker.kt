package io.github.catuhana.enchk.enchant

import io.github.catuhana.enchk.Enchk.logger
import io.github.catuhana.enchk.Registrable
import io.github.catuhana.enchk.rng.PlayerCrackState
import io.github.catuhana.enchk.rng.PlayerRng
import io.github.catuhana.enchk.rng.RngCallEvent
import io.github.catuhana.enchk.rng.RngCallType
import it.unimi.dsi.fastutil.ints.IntArrayList
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.minecraft.client.Minecraft
import net.minecraft.core.BlockPos
import net.minecraft.core.Holder
import net.minecraft.core.IdMap
import net.minecraft.core.registries.Registries
import net.minecraft.util.RandomSource
import net.minecraft.world.inventory.EnchantmentMenu
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.enchantment.Enchantment
import net.minecraft.world.item.enchantment.EnchantmentHelper
import net.minecraft.world.item.enchantment.EnchantmentInstance
import net.minecraft.world.level.Level
import kotlin.math.min

sealed interface XpSeedState {
    val translationKey: String

    data object Uncracked : XpSeedState {
        override val translationKey = "enchk.enchant.state.uncracked"
    }

    class Cracking(val candidates: IntArray) : XpSeedState {
        override val translationKey = "enchk.enchant.state.cracking"
    }

    data class Cracked(val xpSeed: Int) : XpSeedState {
        override val translationKey = "enchk.enchant.state.cracked"
    }
}

internal object XpSeedTracker : Registrable {
    private const val XP_SEED_MASK = 0xFFFF

    var state: XpSeedState = XpSeedState.Uncracked
        private set

    var enchantingTablePosition: BlockPos? = null
        private set

    val crackedXpSeed: Int?
        get() = (state as? XpSeedState.Cracked)?.xpSeed

    private data class PendingAutoSample(val menu: EnchantmentMenu, var remainingTicks: Int)

    private var pendingAutoSample: PendingAutoSample? = null
    private var lastSampledSignature: TableSignature? = null

    private data class TableSignature(
        val containerId: Int,
        val stack: ItemStack,
        val bookshelves: Int,
        val maskedSeed: Int,
        val costs: IntArray,
        val clues: IntArray,
        val levels: IntArray
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is TableSignature) return false

            return containerId == other.containerId
                    && bookshelves == other.bookshelves
                    && maskedSeed == other.maskedSeed
                    && ItemStack.isSameItemSameComponents(stack, other.stack)
                    && costs.contentEquals(other.costs)
                    && clues.contentEquals(other.clues)
                    && levels.contentEquals(other.levels)
        }

        override fun hashCode(): Int {
            var result = containerId

            result = 31 * result + bookshelves
            result = 31 * result + maskedSeed
            result = 31 * result + stack.item.hashCode()
            result = 31 * result + costs.contentHashCode()
            result = 31 * result + clues.contentHashCode()
            result = 31 * result + levels.contentHashCode()

            return result
        }
    }

    override fun register() {
        ClientPlayConnectionEvents.DISCONNECT.register { _, _ ->
            reset()
            enchantingTablePosition = null
        }

        ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register { _, _ ->
            enchantingTablePosition = null
            clearAutoSample()
        }

        ClientTickEvents.END_CLIENT_TICK.register { client ->
            tickAutoSample(client)
        }

        PlayerRng.addListener { onRngCall(it) }
    }

    fun reset() {
        state = XpSeedState.Uncracked
        clearAutoSample()
    }

    @JvmStatic
    fun isXpSeedCracked(): Boolean = state is XpSeedState.Cracked

    @JvmStatic
    fun onOpenEnchantingTable(position: BlockPos) {
        enchantingTablePosition = position.immutable()
        clearAutoSample()
    }

    @JvmStatic
    fun onMenuDataUpdated(menu: EnchantmentMenu, isSeedSlot: Boolean) {
        if (isSeedSlot) {
            checkXpSeedState(menu)
        }

        if (state !is XpSeedState.Cracked) {
            pendingAutoSample = PendingAutoSample(menu, remainingTicks = 1)
        }
    }

    @JvmStatic
    fun addSeedInfoManual(level: Level?, menu: EnchantmentMenu) {
        if (level == null) return

        addSeedInfo(level, menu, automatic = false)
    }

    internal fun getEnchantmentsInTable(slot: Int, menu: EnchantmentMenu): MutableList<EnchantmentInstance>? {
        val player = Minecraft.getInstance().player ?: return null
        val enchantmentRegistry = player.registryAccess().lookupOrThrow(Registries.ENCHANTMENT)

        return when (val current = state) {
            is XpSeedState.Cracked -> {
                val random = RandomSource.createThreadLocalInstance()
                val stack = menu.getSlot(0).item
                val cost = menu.costs[slot]
                val applicable = EnchantmentSearch.applicableEnchantments(enchantmentRegistry, stack)

                ArrayList(EnchantmentSearch.getEnchantmentList(applicable, random, current.xpSeed, stack, slot, cost))
            }

            else -> {
                val clueId = menu.enchantClue[slot]

                if (clueId == -1) {
                    null
                } else {
                    val enchantment = enchantmentRegistry.asHolderIdMap().byId(clueId) ?: return null

                    mutableListOf(EnchantmentInstance(enchantment, menu.levelClue[slot]))
                }
            }
        }
    }

    private fun checkXpSeedState(menu: EnchantmentMenu) {
        val current = state

        if (current is XpSeedState.Uncracked) return

        val expectedBits = menu.enchantmentSeed and XP_SEED_MASK
        val matches = when (current) {
            is XpSeedState.Cracked -> (current.xpSeed and XP_SEED_MASK) == expectedBits
            is XpSeedState.Cracking -> current.candidates.any { (it and XP_SEED_MASK) == expectedBits }
            XpSeedState.Uncracked -> true
        }

        if (!matches) {
            reset()
            EnchantmentCracker.clearTargets()
            PlayerRng.reset(RngCallType.DESYNC)
        }
    }

    private fun tickAutoSample(client: Minecraft) {
        val pending = pendingAutoSample ?: return

        if (pending.remainingTicks > 0) {
            pending.remainingTicks--

            return
        }

        pendingAutoSample = null

        val menu = pending.menu
        val player = client.player ?: return
        val level = client.level ?: return

        if (player.containerMenu !== menu) return

        if (state is XpSeedState.Cracked) return

        val tablePosition = enchantingTablePosition ?: return
        val stack = menu.getSlot(0).item

        if (stack.isEmpty || !stack.isEnchantable) return

        val bookshelves = EnchantmentSearch.countBookshelves(level, tablePosition)
        val signature = TableSignature(
            containerId = menu.containerId,
            stack = stack.copy(),
            bookshelves = bookshelves,
            maskedSeed = menu.enchantmentSeed and XP_SEED_MASK,
            costs = menu.costs.copyOf(),
            clues = menu.enchantClue.copyOf(),
            levels = menu.levelClue.copyOf()
        )

        if (signature == lastSampledSignature) return

        lastSampledSignature = signature

        addSeedInfo(level, menu, automatic = true)
    }

    private fun clearAutoSample() {
        pendingAutoSample = null
        lastSampledSignature = null
    }

    private fun addSeedInfo(level: Level, menu: EnchantmentMenu, automatic: Boolean) {
        if (state is XpSeedState.Cracked) return

        val itemToEnchant = menu.getSlot(0).item
        if (itemToEnchant.isEmpty || !itemToEnchant.isEnchantable) return

        val tablePosition = enchantingTablePosition ?: return
        val bookshelves = EnchantmentSearch.countBookshelves(level, tablePosition)

        val candidates: IntArray = when (val current = state) {
            is XpSeedState.Cracking -> current.candidates

            XpSeedState.Uncracked -> {
                val lowBits = menu.enchantmentSeed and XP_SEED_MASK
                IntArray(65_536) { highBits -> (highBits shl 16) or lowBits }
            }

            is XpSeedState.Cracked -> return
        }

        val actualCosts = menu.costs
        val actualClues = menu.enchantClue
        val actualLevels = menu.levelClue
        val enchantmentRegistry = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT)
        val enchantmentIdMap = enchantmentRegistry.asHolderIdMap()
        val applicableEnchantments = EnchantmentSearch.applicableEnchantments(enchantmentRegistry, itemToEnchant)
        val random = RandomSource.createThreadLocalInstance()
        val matching = IntArrayList(min(candidates.size, 1024))

        for (xpSeed in candidates) {
            if (matchesTableState(
                    applicableEnchantments,
                    enchantmentIdMap,
                    random,
                    xpSeed,
                    bookshelves,
                    itemToEnchant,
                    actualCosts,
                    actualClues,
                    actualLevels
                )
            ) {
                matching.add(xpSeed)
            }
        }

        when (matching.size) {
            0 -> {
                if (automatic) {
                    logger.debug("Auto-sampling produced 0 XP seed candidates; ignoring potential partial packet update")
                } else {
                    state = XpSeedState.Uncracked

                    logger.warn(
                        "Invalid enchantment seed information. Has the server got unknown mods, is there a desync, or is the client bugged?"
                    )
                }
            }

            1 -> {
                val crackedSeed = matching.getInt(0)

                state = XpSeedState.Cracked(crackedSeed)

                onXpSeedCracked(crackedSeed)
            }

            else -> {
                state = XpSeedState.Cracking(matching.toIntArray())
            }
        }
    }

    private fun matchesTableState(
        applicableEnchantments: List<Holder<Enchantment>>,
        enchantmentIdMap: IdMap<Holder<Enchantment>>,
        random: RandomSource,
        xpSeed: Int,
        bookshelves: Int,
        itemToEnchant: ItemStack,
        actualCosts: IntArray,
        actualClues: IntArray,
        actualLevels: IntArray
    ): Boolean {
        random.setSeed(xpSeed.toLong())

        for (slot in 0 until EnchantmentSearch.SLOT_COUNT) {
            var cost = EnchantmentHelper.getEnchantmentCost(random, slot, bookshelves, itemToEnchant)

            if (cost < slot + 1) {
                cost = 0
            }

            if (cost != actualCosts[slot]) {
                return false
            }
        }

        for (slot in 0 until EnchantmentSearch.SLOT_COUNT) {
            if (actualCosts[slot] <= 0) continue

            val enchantments = EnchantmentSearch.getEnchantmentList(
                applicableEnchantments,
                random,
                xpSeed,
                itemToEnchant,
                slot,
                actualCosts[slot]
            )
            if (enchantments.isEmpty()) {
                if (actualClues[slot] != -1 || actualLevels[slot] != -1) {
                    return false
                }
            } else {
                val clue = enchantments[random.nextInt(enchantments.size)]
                if (enchantmentIdMap.getId(clue.enchantment()) != actualClues[slot]
                    || clue.level != actualLevels[slot]
                ) {
                    return false
                }
            }
        }

        return true
    }

    /**
     * 2-enchant player-seed cracking fallback: derives the 48-bit player LCG seed from
     * two consecutive cracked 32-bit XP seeds.
     */
    private fun onXpSeedCracked(xpSeed: Int) {
        when (val playerState = PlayerRng.state) {
            PlayerCrackState.EnchantmentCracking1 -> {
                PlayerRng.updateState(PlayerCrackState.HalfCracked(xpSeed))
            }

            is PlayerCrackState.EnchantmentCracking2 -> {
                val firstXpSeed = playerState.firstXpSeed

                val firstMax = firstXpSeed.toUInt().toLong() + 1L
                val firstMin = firstXpSeed.toUInt().toLong()
                val secondMax = xpSeed.toUInt().toLong() + 1L

                val firstCoefficient = (24667315L * firstMax + 18218081L * secondMax) shr 32
                val secondCoefficient = (-4824621L * firstMin + 7847617L * secondMax) shr 32

                var seed = (7847617L * firstCoefficient - 18218081L * secondCoefficient) and PlayerRng.MASK
                var valid = (seed ushr 16).toInt() == firstXpSeed
                seed = (seed * PlayerRng.MULTIPLIER + PlayerRng.ADDEND) and PlayerRng.MASK

                if ((seed ushr 16).toInt() != xpSeed) {
                    valid = false
                }

                if (valid) {
                    PlayerRng.setCracked(seed)
                } else {
                    PlayerRng.resetSilently()

                    logger.warn(
                        "Invalid player RNG information from consecutive XP seeds. Has the server got unknown mods, is there a desync, or has an operator used /give?"
                    )
                }
            }

            else -> Unit
        }
    }

    private fun onRngCall(event: RngCallEvent) {
        if (event.type != RngCallType.ENCHANTING) return

        when (val playerState = PlayerRng.state) {
            is PlayerCrackState.Cracked -> {
                val nextXpSeed = PlayerRng.peekNextInt(playerState.seed)

                state = XpSeedState.Cracked(nextXpSeed)
                event.maintained = true
            }

            is PlayerCrackState.HalfCracked -> {
                state = XpSeedState.Uncracked

                PlayerRng.updateState(PlayerCrackState.EnchantmentCracking2(playerState.firstXpSeed))

                event.maintainedEvenIfUnknown = true
            }

            PlayerCrackState.Uncracked,
            PlayerCrackState.EnchantmentCracking1,
            is PlayerCrackState.EnchantmentCracking2 -> {
                state = XpSeedState.Uncracked

                PlayerRng.updateState(PlayerCrackState.EnchantmentCracking1)

                event.maintainedEvenIfUnknown = true
            }

            PlayerCrackState.Cracking -> return
        }

        clearAutoSample()
    }
}
