package io.github.catuhana.enchk.enchant

import io.github.catuhana.enchk.Enchk.Logger
import io.github.catuhana.enchk.async.EnchkActions
import io.github.catuhana.enchk.commands.enchk.enchant.EnchantmentFilters
import io.github.catuhana.enchk.commands.enchk.enchant.EnchantmentLevel
import io.github.catuhana.enchk.rng.*
import io.github.catuhana.enchk.util.Chat
import io.github.catuhana.enchk.util.keyOrThrow
import it.unimi.dsi.fastutil.ints.IntArrayList
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap
import kotlinx.coroutines.*
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.core.BlockPos
import net.minecraft.core.Holder
import net.minecraft.core.Registry
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.Registries
import net.minecraft.network.chat.Component
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket
import net.minecraft.sounds.SoundEvents
import net.minecraft.tags.EnchantmentTags
import net.minecraft.util.RandomSource
import net.minecraft.world.inventory.EnchantmentMenu
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.enchantment.Enchantment
import net.minecraft.world.item.enchantment.EnchantmentHelper
import net.minecraft.world.item.enchantment.EnchantmentInstance
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.EnchantingTableBlock
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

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

data class ManipulateResult(
    val itemThrows: Int,
    val bookshelves: Int,
    val slot: Int,
    val enchantments: List<EnchantmentInstance>
) {
    companion object {
        const val NO_DUMMY: Int = -1
    }
}

object EnchantmentCracker {
    private const val MAX_ITEM_THROWS = 64 * 512
    private const val MIN_BOOKSHELVES = 0
    private const val MAX_BOOKSHELVES = 15
    private const val SLOT_COUNT = 3
    private const val MIN_LEVEL = 1
    private const val MAX_LEVEL = 30
    private const val PROGRESS_BAR_WIDTH = 20
    private const val XP_SEED_MASK = 0xFFFF
    private const val SEARCH_CHUNK_SIZE = 64

    var xpSeedState: XpSeedState = XpSeedState.Uncracked
        private set

    var enchantingTablePos: BlockPos? = null
        private set

    var expectedBookshelves: Int? = null
        private set

    var expectedSlot: Int? = null
        private set

    private var waitingForDummyEnchant: CompletableDeferred<Unit>? = null
    private var unexpectedRngHandler: ((RngCallType) -> Unit)? = null
    private var isThrowingItems = false

    private var pendingAutoSampleMenu: EnchantmentMenu? = null
    private var autoSampleSettleTicks = 0
    private var lastSampledSignature: TableSignature? = null

    private data class TableSignature(
        val containerId: Int,
        val stack: ItemStack,
        val power: Int,
        val maskedSeed: Int,
        val costs: IntArray,
        val clues: IntArray,
        val levels: IntArray
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is TableSignature) return false

            return containerId == other.containerId
                    && power == other.power
                    && maskedSeed == other.maskedSeed
                    && ItemStack.isSameItemSameComponents(stack, other.stack)
                    && costs.contentEquals(other.costs)
                    && clues.contentEquals(other.clues)
                    && levels.contentEquals(other.levels)
        }

        override fun hashCode(): Int {
            var result = containerId

            result = 31 * result + power
            result = 31 * result + maskedSeed
            result = 31 * result + stack.item.hashCode()
            result = 31 * result + costs.contentHashCode()
            result = 31 * result + clues.contentHashCode()
            result = 31 * result + levels.contentHashCode()

            return result
        }
    }

    internal fun registerEvents() {
        ClientPlayConnectionEvents.DISCONNECT.register { _, _ ->
            reset()
            enchantingTablePos = null
        }

        ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register { _, _ ->
            enchantingTablePos = null
            expectedBookshelves = null
            expectedSlot = null
            clearAutoSample()
        }

        ClientTickEvents.END_CLIENT_TICK.register { client ->
            tickAutoSample(client)
        }

        PlayerRng.addListener { onRngCall(it) }
    }

    fun reset() {
        xpSeedState = XpSeedState.Uncracked
        expectedBookshelves = null
        expectedSlot = null
        clearAutoSample()
    }

    @JvmStatic
    fun isXpSeedCracked(): Boolean = xpSeedState is XpSeedState.Cracked

    @JvmStatic
    fun onOpenEnchantingTable(pos: BlockPos) {
        enchantingTablePos = pos.immutable()
        clearAutoSample()
    }

    @JvmStatic
    fun onMenuDataUpdated(menu: EnchantmentMenu, isSeedSlot: Boolean) {
        if (isSeedSlot) {
            checkXpSeedState(menu)
        }

        if (xpSeedState !is XpSeedState.Cracked) {
            pendingAutoSampleMenu = menu
            autoSampleSettleTicks = 1
        }
    }

    @JvmStatic
    fun addSeedInfoManual(level: Level?, menu: EnchantmentMenu) {
        if (level == null) return

        addSeedInfo(level, menu, automatic = false)
    }

    private fun checkXpSeedState(menu: EnchantmentMenu) {
        val state = xpSeedState

        if (state is XpSeedState.Uncracked) return

        val expectedBits = menu.enchantmentSeed and XP_SEED_MASK
        val matches = when (state) {
            is XpSeedState.Cracked -> (state.xpSeed and XP_SEED_MASK) == expectedBits
            is XpSeedState.Cracking -> state.candidates.any { (it and XP_SEED_MASK) == expectedBits }
            XpSeedState.Uncracked -> true
        }

        if (!matches) {
            reset()
            PlayerRng.reset(RngCallType.DESYNC)
        }
    }

    private fun tickAutoSample(client: Minecraft) {
        val menu = pendingAutoSampleMenu ?: return

        if (autoSampleSettleTicks > 0) {
            autoSampleSettleTicks--

            return
        }

        pendingAutoSampleMenu = null

        val player = client.player ?: return
        val level = client.level ?: return

        if (player.containerMenu !== menu) return

        if (xpSeedState is XpSeedState.Cracked) return

        val tablePos = enchantingTablePos ?: return
        val stack = menu.getSlot(0).item

        if (stack.isEmpty || !stack.isEnchantable) return

        val power = getEnchantPower(level, tablePos)
        val signature = TableSignature(
            containerId = menu.containerId,
            stack = stack.copy(),
            power = power,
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
        pendingAutoSampleMenu = null
        autoSampleSettleTicks = 0
        lastSampledSignature = null
    }

    private fun addSeedInfo(level: Level, menu: EnchantmentMenu, automatic: Boolean) {
        if (xpSeedState is XpSeedState.Cracked) return

        val itemToEnchant = menu.getSlot(0).item
        if (itemToEnchant.isEmpty || !itemToEnchant.isEnchantable) return

        val tablePos = enchantingTablePos ?: return
        val power = getEnchantPower(level, tablePos)

        val candidates: IntArray = when (val state = xpSeedState) {
            is XpSeedState.Cracking -> state.candidates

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
        val applicableEnchantments = applicableEnchantments(enchantmentRegistry, itemToEnchant)
        val rand = RandomSource.createThreadLocalInstance()
        val matching = IntArrayList(min(candidates.size, 1024))

        for (xpSeed in candidates) {
            if (matchesTableState(
                    applicableEnchantments,
                    enchantmentIdMap,
                    rand,
                    xpSeed,
                    power,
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
                    Logger.debug("Auto-sampling produced 0 XP seed candidates; ignoring potential partial packet update")
                } else {
                    xpSeedState = XpSeedState.Uncracked

                    Logger.warn(
                        "Invalid enchantment seed information. Has the server got unknown mods, is there a desync, or is the client bugged?"
                    )
                }
            }

            1 -> {
                val crackedSeed = matching.getInt(0)

                xpSeedState = XpSeedState.Cracked(crackedSeed)

                onXpSeedCracked(crackedSeed)
            }

            else -> {
                xpSeedState = XpSeedState.Cracking(matching.toIntArray())
            }
        }
    }

    private fun matchesTableState(
        applicableEnchantments: List<Holder<Enchantment>>,
        enchantmentIdMap: net.minecraft.core.IdMap<Holder<Enchantment>>,
        rand: RandomSource,
        xpSeed: Int,
        power: Int,
        itemToEnchant: ItemStack,
        actualCosts: IntArray,
        actualClues: IntArray,
        actualLevels: IntArray
    ): Boolean {
        rand.setSeed(xpSeed.toLong())

        for (slot in 0 until SLOT_COUNT) {
            var cost = EnchantmentHelper.getEnchantmentCost(rand, slot, power, itemToEnchant)

            if (cost < slot + 1) {
                cost = 0
            }

            if (cost != actualCosts[slot]) {
                return false
            }
        }

        for (slot in 0 until SLOT_COUNT) {
            if (actualCosts[slot] <= 0) continue

            val enchantments = getEnchantmentList(
                applicableEnchantments,
                rand,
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
                val clue = enchantments[rand.nextInt(enchantments.size)]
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

                val max1 = firstXpSeed.toUInt().toLong() + 1L
                val min1 = firstXpSeed.toUInt().toLong()
                val max2 = xpSeed.toUInt().toLong() + 1L

                val a = (24667315L * max1 + 18218081L * max2) shr 32
                val b = (-4824621L * min1 + 7847617L * max2) shr 32

                var seed = (7847617L * a - 18218081L * b) and PlayerRng.MASK
                var valid = (seed ushr 16).toInt() == firstXpSeed
                seed = (seed * PlayerRng.MULTIPLIER + PlayerRng.ADDEND) and PlayerRng.MASK

                if ((seed ushr 16).toInt() != xpSeed) {
                    valid = false
                }

                if (valid) {
                    PlayerRng.setCracked(seed)
                } else {
                    PlayerRng.resetSilently()

                    Logger.warn(
                        "Invalid player RNG information from consecutive XP seeds. Has the server got unknown mods, is there a desync, or has an operator used /give?"
                    )
                }
            }

            else -> Unit
        }
    }

    private fun onRngCall(event: RngCallEvent) {
        if (event.type != RngCallType.ENCHANTING) {
            if (!isThrowingItems) {
                unexpectedRngHandler?.invoke(event.type)
            }

            return
        }

        when (val playerState = PlayerRng.state) {
            is PlayerCrackState.Cracked -> {
                val nextXpSeed = PlayerRng.peekNextInt(playerState.seed)

                xpSeedState = XpSeedState.Cracked(nextXpSeed)
                event.maintained = true
            }

            is PlayerCrackState.HalfCracked -> {
                xpSeedState = XpSeedState.Uncracked

                PlayerRng.updateState(PlayerCrackState.EnchantmentCracking2(playerState.firstXpSeed))

                event.maintainedEvenIfUnknown = true
            }

            PlayerCrackState.Uncracked,
            PlayerCrackState.EnchantmentCracking1,
            is PlayerCrackState.EnchantmentCracking2 -> {
                xpSeedState = XpSeedState.Uncracked

                PlayerRng.updateState(PlayerCrackState.EnchantmentCracking1)

                event.maintainedEvenIfUnknown = true
            }

            PlayerCrackState.Cracking -> return
        }

        clearAutoSample()
        expectedBookshelves = null
        expectedSlot = null
        waitingForDummyEnchant?.complete(Unit)
    }

    fun manipulate(
        stack: ItemStack,
        filters: EnchantmentFilters,
        simulate: Boolean,
        enchantCommand: String? = null
    ): Boolean {
        val knownPlayerSeed = PlayerRng.currentSeed
        val knownXpSeed = (xpSeedState as? XpSeedState.Cracked)?.xpSeed

        if (simulate && knownPlayerSeed == null && knownXpSeed == null) {
            Chat.sendFeedback(
                Component.translatable("enchk.commands.subcommand.enchant.uncracked")
                    .withStyle(ChatFormatting.RED)
                    .append(" ")
                    .append(Chat.syncButton())
            )

            return false
        }

        val actionName = if (simulate) "simulate" else "enchant"
        return EnchkActions.launch(actionName) {
            runManipulation(stack.copy(), filters, simulate, enchantCommand, knownPlayerSeed, knownXpSeed)
        }
    }

    private suspend fun runManipulation(
        stack: ItemStack,
        filters: EnchantmentFilters,
        simulate: Boolean,
        enchantCommand: String?,
        initialPlayerSeed: Long?,
        crackedXpSeed: Int?
    ) {
        val player = Minecraft.getInstance().player ?: return
        val enchantmentRegistry = player.registryAccess().lookupOrThrow(Registries.ENCHANTMENT)

        var playerSeed = initialPlayerSeed
        var preMatchedNoDummy: ManipulateResult? = null

        if (!simulate && playerSeed == null) {
            if (crackedXpSeed != null) {
                preMatchedNoDummy = search(stack, filters, null, crackedXpSeed, enchantmentRegistry)
            }

            if (preMatchedNoDummy == null) {
                playerSeed = SeedCracker.crackInline() ?: return
            }
        }

        if (preMatchedNoDummy == null) {
            val startKey = if (simulate) {
                "enchk.commands.subcommand.simulate.starting"
            } else {
                "enchk.commands.subcommand.enchant.starting"
            }
            Chat.sendFeedback(
                Component.translatable(startKey)
                    .withStyle(ChatFormatting.GRAY)
                    .append(" ")
                    .append(Chat.cancelButton())
            )
        }

        var unexpectedDuringRun: RngCallType? = null

        coroutineScope {
            var workJob: Job? = null

            if (!simulate) {
                unexpectedRngHandler = { callType ->
                    if (unexpectedDuringRun == null) {
                        unexpectedDuringRun = callType
                        workJob?.cancel()
                    }
                }
            }

            try {
                workJob = launch {
                    val result = preMatchedNoDummy
                        ?: search(stack, filters, playerSeed, crackedXpSeed, enchantmentRegistry)

                    if (result == null) {
                        Chat.sendError("enchk.commands.subcommand.enchant.failed")

                        if (PlayerRng.state !is PlayerCrackState.Cracked) {
                            Chat.sendFeedback(
                                Component.translatable("enchk.commands.subcommand.enchant.help.uncrackedPlayerSeed")
                                    .withStyle(ChatFormatting.GRAY)
                                    .append(" ")
                                    .append(Chat.syncButton())
                            )
                        }

                        return@launch
                    }

                    reportResult(result, enchantmentRegistry, enchantCommand)

                    if (simulate) return@launch

                    val throwsNeeded = result.itemThrows
                    if (throwsNeeded != ManipulateResult.NO_DUMMY) {
                        val currentPlayer = Minecraft.getInstance().player
                            ?: throw CancellationException("Disconnected")

                        if (throwsNeeded > 0) {
                            currentPlayer.snapTo(
                                currentPlayer.x,
                                currentPlayer.y,
                                currentPlayer.z,
                                currentPlayer.yRot,
                                90f
                            )
                            currentPlayer.connection.send(
                                ServerboundMovePlayerPacket.Rot(
                                    currentPlayer.yRot,
                                    90f,
                                    currentPlayer.onGround(),
                                    currentPlayer.horizontalCollision
                                )
                            )

                            isThrowingItems = true
                            val outcome = try {
                                ItemThrower.throwItems(
                                    count = throwsNeeded,
                                    waitForItems = true,
                                    onThrown = { current, total -> showThrowProgress(current, total) },
                                    onWaitingForItems = {
                                        Chat.setOverlay(
                                            Component.translatable("enchk.enchant.waitingForItems")
                                                .withStyle(ChatFormatting.YELLOW)
                                        )
                                    }
                                )
                            } finally {
                                isThrowingItems = false
                            }

                            when (outcome) {
                                ThrowOutcome.Success -> {
                                    Minecraft.getInstance().player?.playSound(
                                        SoundEvents.NOTE_BLOCK_PLING.value(),
                                        1.0f,
                                        2.0f
                                    )
                                }

                                is ThrowOutcome.UnexpectedRng -> {
                                    Chat.sendError(
                                        "enchk.commands.subcommand.enchant.unexpectedCall",
                                        outcome.callType.resetMessage
                                    )

                                    return@launch
                                }

                                is ThrowOutcome.Failed -> return@launch
                            }
                        }

                        val dummyDone = CompletableDeferred<Unit>()
                        waitingForDummyEnchant = dummyDone

                        try {
                            Chat.sendFeedback(
                                Component.translatable("enchk.enchant.insn.dummy")
                                    .withStyle(ChatFormatting.YELLOW)
                            )

                            dummyDone.await()
                        } finally {
                            if (waitingForDummyEnchant === dummyDone) {
                                waitingForDummyEnchant = null
                            }
                        }
                    }

                    if (xpSeedState is XpSeedState.Cracked) {
                        val bookshelvesText = Component.translatable(
                            "enchk.enchant.match.bookshelves",
                            result.bookshelves
                        ).withStyle(ChatFormatting.LIGHT_PURPLE, ChatFormatting.BOLD)
                        val slotText = Component.translatable(
                            "enchk.enchant.match.slot",
                            result.slot + 1
                        ).withStyle(ChatFormatting.LIGHT_PURPLE, ChatFormatting.BOLD)

                        Chat.sendFeedback(
                            Component.translatable("enchk.enchant.insn.ready")
                                .withStyle(ChatFormatting.GREEN, ChatFormatting.BOLD)
                                .append(" ")
                                .append(
                                    Component.translatable("enchk.enchant.insn.ready.detail", bookshelvesText, slotText)
                                        .withStyle(ChatFormatting.WHITE)
                                )
                        )

                        expectedBookshelves = result.bookshelves
                        expectedSlot = result.slot
                    }
                }

                workJob.join()
            } finally {
                unexpectedRngHandler = null
                isThrowingItems = false
                waitingForDummyEnchant = null
            }
        }

        unexpectedDuringRun?.let { callType ->
            Chat.sendError("enchk.commands.subcommand.enchant.unexpectedCall", callType.resetMessage)
        }
    }

    private suspend fun search(
        stack: ItemStack,
        filters: EnchantmentFilters,
        playerSeed: Long?,
        crackedXpSeed: Int?,
        enchantmentRegistry: Registry<Enchantment>
    ): ManipulateResult? = withContext(Dispatchers.Default) {
        val startThrow = if (crackedXpSeed != null) ManipulateResult.NO_DUMMY else 0
        val endThrow = if (playerSeed != null) MAX_ITEM_THROWS else 0

        if (startThrow >= endThrow) return@withContext null

        val applicableEnchantments = applicableEnchantments(enchantmentRegistry, stack)
        val allowedLevelsMask = computeAllowedLevelsMask(stack, filters, applicableEnchantments)

        if (allowedLevelsMask == 0) return@withContext null

        val reservedCores = if (Minecraft.getInstance().hasSingleplayerServer()) 2 else 1
        val workerCount = max(1, Runtime.getRuntime().availableProcessors() - reservedCores)

        val nextChunk = AtomicInteger(startThrow)
        val bestResult = AtomicReference<ManipulateResult?>(null)

        coroutineScope {
            repeat(workerCount) {
                launch {
                    val workerStack = stack.copy()
                    val rand = RandomSource.createThreadLocalInstance()
                    val enchantLevels = IntArray(SLOT_COUNT)
                    val seenLevels = IntArray(SLOT_COUNT)

                    while (true) {
                        ensureActive()

                        val chunkStart = nextChunk.getAndAdd(SEARCH_CHUNK_SIZE)
                        val currentBest = bestResult.get()

                        if (chunkStart >= endThrow || (currentBest != null && chunkStart >= currentBest.itemThrows)) {
                            break
                        }

                        val chunkEnd = min(chunkStart + SEARCH_CHUNK_SIZE, endThrow)

                        var currentPlayerSeed = if (playerSeed != null) {
                            PlayerRng.advanceSeed(playerSeed, max(chunkStart, 0) * 4L)
                        } else {
                            0L
                        }

                        for (times in chunkStart until chunkEnd) {
                            val bestNow = bestResult.get()
                            if (bestNow != null && times >= bestNow.itemThrows) break

                            ensureActive()

                            val xpSeed = if (times == ManipulateResult.NO_DUMMY) {
                                crackedXpSeed ?: continue
                            } else {
                                val nextXp = PlayerRng.peekNextInt(currentPlayerSeed)

                                currentPlayerSeed = PlayerRng.advanceSeed(currentPlayerSeed, 4L)

                                nextXp
                            }

                            val match = evaluateXpSeed(
                                times,
                                xpSeed,
                                workerStack,
                                filters,
                                applicableEnchantments,
                                allowedLevelsMask,
                                rand,
                                enchantLevels,
                                seenLevels
                            )
                            if (match != null) {
                                bestResult.updateAndGet { prev ->
                                    if (prev == null || match.itemThrows < prev.itemThrows) match else prev
                                }

                                break
                            }
                        }
                    }
                }
            }
        }

        bestResult.get()
    }

    private fun evaluateXpSeed(
        itemThrows: Int,
        xpSeed: Int,
        stack: ItemStack,
        filters: EnchantmentFilters,
        applicableEnchantments: List<Holder<Enchantment>>,
        allowedLevelsMask: Int,
        rand: RandomSource,
        enchantLevels: IntArray,
        seenLevels: IntArray
    ): ManipulateResult? {
        seenLevels.fill(0)

        for (bookshelves in MAX_BOOKSHELVES downTo MIN_BOOKSHELVES) {
            rand.setSeed(xpSeed.toLong())

            for (slot in 0 until SLOT_COUNT) {
                var level = EnchantmentHelper.getEnchantmentCost(rand, slot, bookshelves, stack)

                if (level < slot + 1) {
                    level = 0
                }

                enchantLevels[slot] = level
            }

            for (slot in 0 until SLOT_COUNT) {
                val level = enchantLevels[slot]

                if (level !in MIN_LEVEL..MAX_LEVEL) continue

                val levelBit = 1 shl level
                if ((allowedLevelsMask and levelBit) == 0) continue
                if ((seenLevels[slot] and levelBit) != 0) continue

                seenLevels[slot] = seenLevels[slot] or levelBit

                val enchantments = getEnchantmentList(applicableEnchantments, rand, xpSeed, stack, slot, level)
                if (filters.test(enchantments)) {
                    return ManipulateResult(itemThrows, bookshelves, slot, enchantments)
                }
            }
        }

        return null
    }

    private fun computeAllowedLevelsMask(
        stack: ItemStack,
        filters: EnchantmentFilters,
        applicableEnchantments: List<Holder<Enchantment>>
    ): Int {
        val enchantable = stack.get(DataComponents.ENCHANTABLE) ?: return 0
        val required = when (filters) {
            is EnchantmentFilters.Exact -> filters.wanted.entries.map { [holder, level] ->
                holder to EnchantmentLevel.Fixed(level)
            }

            is EnchantmentFilters.Clauses -> filters.enchantmentClauses
                .filter { !it.negated }
                .map { (val enchantment, val level) -> enchantment to level }
        }

        if (required.isEmpty()) {
            return (MIN_LEVEL..MAX_LEVEL).fold(0) { acc, level -> acc or (1 shl level) }
        }

        val applicableKeys = applicableEnchantments.mapTo(HashSet(applicableEnchantments.size)) { it.keyOrThrow() }
        if (required.any { [holder, _] -> holder.keyOrThrow() !in applicableKeys }) {
            return 0
        }

        val bonusHalf = enchantable.value() / 4
        var mask = 0

        for (level in MIN_LEVEL..MAX_LEVEL) {
            val pBaseMin = level + 1
            val pBaseMax = level + 1 + 2 * bonusHalf
            val pMin = max(1, (pBaseMin + pBaseMin * -0.15f).roundToInt())
            val pMax = max(1, (pBaseMax + pBaseMax * 0.15f).roundToInt())

            val possible = (pMin..pMax).any { power ->
                required.all { [holder, expectedLevel] ->
                    val enchantment = holder.value()
                    val producedLevel = (enchantment.maxLevel downTo enchantment.minLevel).firstOrNull { candidate ->
                        power in enchantment.getMinCost(candidate)..enchantment.getMaxCost(candidate)
                    } ?: return@all false

                    expectedLevel.matches(producedLevel)
                }
            }

            if (possible) {
                mask = mask or (1 shl level)
            }
        }

        return mask
    }

    private fun reportResult(
        result: ManipulateResult,
        enchantmentRegistry: Registry<Enchantment>,
        enchantCommand: String?
    ) {
        val separator = Component.literal(" | ").withStyle(ChatFormatting.DARK_GRAY)
        val message = Component.translatable("enchk.enchant.match.header")
            .withStyle(ChatFormatting.LIGHT_PURPLE, ChatFormatting.BOLD)
            .append(separator)

        if (result.itemThrows == ManipulateResult.NO_DUMMY) {
            message.append(
                Component.translatable("enchk.enchant.match.noDummy").withStyle(ChatFormatting.GREEN)
            )
        } else {
            val seconds = "%.1f".format(result.itemThrows / (20.0 * ItemThrower.throwsPerTick()))
            message.append(
                Component.translatable("enchk.enchant.match.throws", result.itemThrows)
                    .withStyle(ChatFormatting.WHITE)
            ).append(
                Component.translatable("enchk.enchant.match.throwsTime", seconds)
                    .withStyle(ChatFormatting.GRAY)
            )
        }

        message.append(separator)
            .append(
                Component.translatable("enchk.enchant.match.bookshelves", result.bookshelves)
                    .withStyle(ChatFormatting.WHITE)
            )
            .append(separator)
            .append(
                Component.translatable("enchk.enchant.match.slot", result.slot + 1)
                    .withStyle(ChatFormatting.WHITE)
            )

        val sortedEnchantments = ArrayList(result.enchantments)
        sortIntoTooltipOrder(enchantmentRegistry, sortedEnchantments)

        for (enchantment in sortedEnchantments) {
            message.append("\n")
                .append(Component.literal("  - ").withStyle(ChatFormatting.DARK_GRAY))
                .append(formatEnchantment(enchantment))
        }

        if (enchantCommand != null) {
            message.append("\n").append(Chat.enchantButton(enchantCommand))
        }

        Chat.sendFeedback(message)
    }

    internal fun formatEnchantment(enchantmentInstance: EnchantmentInstance): Component {
        val base = Enchantment.getFullname(enchantmentInstance.enchantment(), enchantmentInstance.level)
        return if (enchantmentInstance.enchantment().`is`(EnchantmentTags.CURSE)) {
            base
        } else {
            base.copy().withStyle(ChatFormatting.WHITE)
        }
    }

    private fun showThrowProgress(current: Int, total: Int) {
        val percent = (100.0 * current / total).roundToInt()
        val filled = (PROGRESS_BAR_WIDTH.toDouble() * current / total).roundToInt()
        val unfilled = PROGRESS_BAR_WIDTH - filled

        val bar = Component.translatable("enchk.enchant.throwing").withStyle(ChatFormatting.GRAY)
            .append(Component.literal("$current/$total ").withStyle(ChatFormatting.WHITE))
            .append(Component.literal("[").withStyle(ChatFormatting.DARK_GRAY))
            .append(Component.literal("|".repeat(filled)).withStyle(ChatFormatting.LIGHT_PURPLE))
            .append(Component.literal(".".repeat(unfilled)).withStyle(ChatFormatting.DARK_GRAY))
            .append(Component.literal("] ($percent%)").withStyle(ChatFormatting.GRAY))

        Chat.setOverlay(bar)
    }

    internal fun getEnchantPower(level: Level, tablePos: BlockPos): Int {
        var power = 0

        for (offset in EnchantingTableBlock.BOOKSHELF_OFFSETS) {
            if (EnchantingTableBlock.isValidBookShelf(level, tablePos, offset)) {
                power++
            }
        }

        return power
    }

    private fun applicableEnchantments(
        enchantmentRegistry: Registry<Enchantment>,
        stack: ItemStack
    ): List<Holder<Enchantment>> {
        val isBook = stack.`is`(Items.BOOK)
        val tag = enchantmentRegistry.getTagOrEmpty(EnchantmentTags.IN_ENCHANTING_TABLE)

        return tag.filter { isBook || it.value().isPrimaryItem(stack) }
    }

    private fun getEnchantmentList(
        applicableEnchantments: List<Holder<Enchantment>>,
        rand: RandomSource,
        xpSeed: Int,
        stack: ItemStack,
        slot: Int,
        level: Int
    ): List<EnchantmentInstance> {
        rand.setSeed((xpSeed + slot).toLong())
        val list = EnchantmentHelper.selectEnchantment(
            rand,
            stack,
            level,
            applicableEnchantments.stream()
        )

        if (stack.`is`(Items.BOOK) && list.size > 1) {
            list.removeAt(rand.nextInt(list.size))
        }

        return list
    }

    internal fun getEnchantmentsInTable(slot: Int, menu: EnchantmentMenu): MutableList<EnchantmentInstance>? {
        val player = Minecraft.getInstance().player ?: return null
        val enchantmentRegistry = player.registryAccess().lookupOrThrow(Registries.ENCHANTMENT)

        return when (val state = xpSeedState) {
            is XpSeedState.Cracked -> {
                val rand = RandomSource.createThreadLocalInstance()
                val stack = menu.getSlot(0).item
                val cost = menu.costs[slot]
                val applicable = applicableEnchantments(enchantmentRegistry, stack)

                ArrayList(getEnchantmentList(applicable, rand, state.xpSeed, stack, slot, cost))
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

    internal fun sortIntoTooltipOrder(
        enchantmentRegistry: Registry<Enchantment>,
        list: MutableList<EnchantmentInstance>
    ) {
        val tooltipOrder = enchantmentRegistry.getTagOrEmpty(EnchantmentTags.TOOLTIP_ORDER)
        val indexMap = Object2IntOpenHashMap<Holder<Enchantment>>()
        var index = 0

        for (enchantment in tooltipOrder) {
            indexMap.put(enchantment, index++)
        }

        list.sortBy { indexMap.getInt(it.enchantment()) }
    }
}
