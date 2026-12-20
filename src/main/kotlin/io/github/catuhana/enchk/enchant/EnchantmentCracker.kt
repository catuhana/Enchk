package io.github.catuhana.enchk.enchant

import io.github.catuhana.enchk.async.EnchkActions
import io.github.catuhana.enchk.commands.enchk.enchant.EnchantmentFilters
import io.github.catuhana.enchk.rng.*
import io.github.catuhana.enchk.util.Chat
import kotlinx.coroutines.*
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.core.Registry
import net.minecraft.core.registries.Registries
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.MutableComponent
import net.minecraft.sounds.SoundEvents
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.enchantment.Enchantment
import kotlin.coroutines.resume
import kotlin.math.roundToInt

sealed interface ManipulationState {
    data object Idle : ManipulationState
    data object Syncing : ManipulationState
    data object Searching : ManipulationState
    data object Throwing : ManipulationState
    data object AwaitingDummy : ManipulationState
    data class Ready(val item: Item, val expectedXpSeed: Int, val result: ManipulateResult) : ManipulationState
}

internal object EnchantmentCracker {
    private const val PROGRESS_BAR_WIDTH = 20

    private data class PreparedSearch(
        val playerSeed: Long?,
        val crackedXpSeed: Int?,
        val preMatchedNoDummy: ManipulateResult?
    )

    private sealed interface SearchOutcome {
        data class Completed(val result: ManipulateResult?, val crackedXpSeed: Int?) : SearchOutcome
        data class UnexpectedRng(val callType: RngCallType) : SearchOutcome
    }

    private sealed interface DummyEnchantOutcome {
        data class Enchanted(val nextXpSeed: Int?) : DummyEnchantOutcome
        data class UnexpectedRng(val callType: RngCallType) : DummyEnchantOutcome
    }

    private sealed interface FinalEnchantOutcome {
        data object Matched : FinalEnchantOutcome
        data object Mismatched : FinalEnchantOutcome
        data object Desynced : FinalEnchantOutcome
    }

    private var activeRun: Any? = null

    var state: ManipulationState = ManipulationState.Idle
        private set

    fun simulate(
        stack: ItemStack,
        filters: EnchantmentFilters,
        enchantCommand: String? = null
    ): Boolean = EnchkActions.launch("simulate") {
        runSimulation(stack.copy(), filters, enchantCommand)
    }

    fun enchant(stack: ItemStack, filters: EnchantmentFilters, retryCommand: String? = null): Boolean =
        EnchkActions.launch("enchant") {
            runManipulation(stack.copy(), filters, retryCommand)
        }

    private suspend fun runSimulation(
        stack: ItemStack,
        filters: EnchantmentFilters,
        enchantCommand: String?
    ) {
        val player = Minecraft.getInstance().player ?: return
        val enchantmentRegistry = player.registryAccess().lookupOrThrow(Registries.ENCHANTMENT)

        withRunScope { runToken ->
            (val playerSeed, val crackedXpSeed, val preMatchedNoDummy) = prepareSearch(
                runToken,
                stack,
                filters,
                enchantmentRegistry
            ) ?: return@withRunScope

            val result = if (preMatchedNoDummy != null) {
                preMatchedNoDummy
            } else {
                sendStartingFeedback("enchk.commands.subcommand.simulate.starting")
                setRunState(runToken, ManipulationState.Searching)

                EnchantmentSearch.search(
                    stack,
                    filters,
                    playerSeed,
                    crackedXpSeed,
                    enchantmentRegistry
                )
            }

            if (result == null) {
                Chat.sendError("enchk.commands.subcommand.enchant.failed")

                return@withRunScope
            }

            reportResult(result, enchantmentRegistry, enchantCommand)
        }
    }

    private suspend fun runManipulation(
        stack: ItemStack,
        filters: EnchantmentFilters,
        retryCommand: String?
    ) {
        val player = Minecraft.getInstance().player ?: return
        val enchantmentRegistry = player.registryAccess().lookupOrThrow(Registries.ENCHANTMENT)

        withRunScope { runToken ->
            val prepared = prepareSearch(runToken, stack, filters, enchantmentRegistry) ?: return@withRunScope

            var resolvedXpSeed = prepared.crackedXpSeed
            val result = if (prepared.preMatchedNoDummy != null) {
                prepared.preMatchedNoDummy
            } else {
                sendStartingFeedback("enchk.commands.subcommand.enchant.starting")
                setRunState(runToken, ManipulationState.Searching)

                when (val outcome = searchGuarded(stack, filters, enchantmentRegistry)) {
                    is SearchOutcome.Completed -> {
                        resolvedXpSeed = outcome.crackedXpSeed
                        outcome.result
                    }

                    is SearchOutcome.UnexpectedRng -> {
                        sendUnexpectedCallError(outcome.callType, retryCommand)

                        return@withRunScope
                    }
                }
            }

            if (result == null) {
                Chat.sendError("enchk.commands.subcommand.enchant.failed")

                return@withRunScope
            }

            reportResult(result, enchantmentRegistry, enchantCommand = null)

            val expectedXpSeed = if (result.itemThrows == ManipulateResult.NO_DUMMY) {
                resolvedXpSeed ?: return@withRunScope
            } else {
                if (result.itemThrows > 0) {
                    setRunState(runToken, ManipulationState.Throwing)

                    if (!throwRequiredItems(result.itemThrows, retryCommand)) {
                        return@withRunScope
                    }
                }

                setRunState(runToken, ManipulationState.AwaitingDummy)

                when (val outcome = awaitDummyEnchant()) {
                    is DummyEnchantOutcome.Enchanted -> outcome.nextXpSeed ?: return@withRunScope
                    is DummyEnchantOutcome.UnexpectedRng -> {
                        sendUnexpectedCallError(outcome.callType, retryCommand)

                        return@withRunScope
                    }
                }
            }

            setRunState(runToken, ManipulationState.Ready(stack.item, expectedXpSeed, result))
            reportReady(result)

            when (awaitFinalEnchant(stack.item, result.slot, result.bookshelves)) {
                FinalEnchantOutcome.Matched -> {
                    Chat.sendFeedback(
                        Component.translatable("enchk.enchant.insn.done")
                            .withStyle(ChatFormatting.GREEN)
                    )
                }

                FinalEnchantOutcome.Mismatched -> {
                    sendWithRetry(
                        Component.translatable("enchk.enchant.insn.wrongEnchant").withStyle(ChatFormatting.YELLOW),
                        retryCommand
                    )
                }

                FinalEnchantOutcome.Desynced -> sendUnexpectedCallError(RngCallType.DESYNC, retryCommand)
            }
        }
    }

    private suspend fun withRunScope(block: suspend (runToken: Any) -> Unit) {
        val runToken = Any()
        activeRun = runToken

        val cleanupHandle = currentCoroutineContext()[Job]?.invokeOnCompletion {
            if (activeRun === runToken) {
                activeRun = null
                state = ManipulationState.Idle
            }
        }

        try {
            block(runToken)
        } finally {
            cleanupHandle?.dispose()

            if (activeRun === runToken) {
                activeRun = null
                state = ManipulationState.Idle
            }
        }
    }

    private suspend fun prepareSearch(
        runToken: Any,
        stack: ItemStack,
        filters: EnchantmentFilters,
        enchantmentRegistry: Registry<Enchantment>
    ): PreparedSearch? {
        var playerSeed = PlayerRng.currentSeed
        var crackedXpSeed = XpSeedTracker.crackedXpSeed
        var preMatchedNoDummy: ManipulateResult? = null

        if (playerSeed == null) {
            if (crackedXpSeed != null) {
                setRunState(runToken, ManipulationState.Searching)
                val candidate = EnchantmentSearch.search(stack, filters, null, crackedXpSeed, enchantmentRegistry)
                if (XpSeedTracker.crackedXpSeed == crackedXpSeed) {
                    preMatchedNoDummy = candidate
                } else {
                    crackedXpSeed = XpSeedTracker.crackedXpSeed
                }
            }

            if (preMatchedNoDummy == null) {
                setRunState(runToken, ManipulationState.Syncing)
                playerSeed = SeedCracker.crackInline() ?: return null
                crackedXpSeed = XpSeedTracker.crackedXpSeed
            }
        }

        return PreparedSearch(playerSeed, crackedXpSeed, preMatchedNoDummy)
    }

    private fun setRunState(runToken: Any, newState: ManipulationState) {
        if (activeRun === runToken) {
            state = newState
        }
    }

    private suspend fun searchGuarded(
        stack: ItemStack,
        filters: EnchantmentFilters,
        enchantmentRegistry: Registry<Enchantment>
    ): SearchOutcome {
        while (true) {
            val playerSeed = PlayerRng.currentSeed
            val crackedXpSeed = XpSeedTracker.crackedXpSeed

            var unexpectedEvent: RngEvent? = null
            var result: ManipulateResult? = null

            coroutineScope {
                var searchJob: Job? = null
                val removeListener = PlayerRng.addListener { event ->
                    if (unexpectedEvent == null) {
                        unexpectedEvent = event
                        searchJob?.cancel()
                    }
                }

                try {
                    searchJob = launch {
                        result =
                            EnchantmentSearch.search(stack, filters, playerSeed, crackedXpSeed, enchantmentRegistry)
                    }

                    searchJob.join()
                } finally {
                    removeListener()
                }
            }

            when (val event = unexpectedEvent) {
                null -> return SearchOutcome.Completed(result, crackedXpSeed)

                is RngEvent.Maintained -> {
                    if (PlayerRng.currentSeed == null) {
                        return SearchOutcome.UnexpectedRng(event.type)
                    }
                }

                is RngEvent.Enchanted,
                is RngEvent.Reset -> return SearchOutcome.UnexpectedRng(event.type)
            }
        }
    }

    private suspend fun throwRequiredItems(throwsNeeded: Int, retryCommand: String?): Boolean {
        val outcome = ItemThrower.throwItems(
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

        return when (outcome) {
            ThrowOutcome.Success -> {
                Minecraft.getInstance().player?.playSound(
                    SoundEvents.NOTE_BLOCK_PLING.value(),
                    1.0f,
                    2.0f
                )

                true
            }

            is ThrowOutcome.UnexpectedRng -> {
                sendUnexpectedCallError(outcome.callType, retryCommand)

                false
            }

            is ThrowOutcome.Failed -> false
        }
    }

    private suspend fun awaitDummyEnchant(): DummyEnchantOutcome {
        Chat.sendFeedback(
            Component.translatable("enchk.enchant.insn.dummy")
                .withStyle(ChatFormatting.YELLOW)
                .append(" ")
                .append(Chat.cancelButton())
        )

        return suspendCancellableCoroutine { continuation ->
            lateinit var removeListener: () -> Unit
            removeListener = PlayerRng.addListener { event ->
                removeListener()

                if (continuation.isActive) {
                    val outcome = when (event) {
                        is RngEvent.Enchanted -> DummyEnchantOutcome.Enchanted(event.nextXpSeed)
                        is RngEvent.Maintained,
                        is RngEvent.Reset -> DummyEnchantOutcome.UnexpectedRng(event.type)
                    }

                    continuation.resume(outcome)
                }
            }

            continuation.invokeOnCancellation { removeListener() }
        }
    }

    private suspend fun awaitFinalEnchant(
        expectedItem: Item,
        expectedSlot: Int,
        expectedBookshelves: Int
    ): FinalEnchantOutcome =
        suspendCancellableCoroutine { continuation ->
            lateinit var removeListener: () -> Unit
            removeListener = PlayerRng.addListener { event ->
                val outcome = when (event) {
                    is RngEvent.Enchanted -> {
                        val actualBookshelves = Minecraft.getInstance().level?.let { level ->
                            XpSeedTracker.enchantingTablePosition?.let { EnchantmentSearch.countBookshelves(level, it) }
                        }
                        val bookshelvesOk = actualBookshelves == null ||
                                EnchantmentSearch.bookshelvesMatch(actualBookshelves, expectedBookshelves)

                        if (event.item == expectedItem && event.slot == expectedSlot && bookshelvesOk) {
                            FinalEnchantOutcome.Matched
                        } else {
                            FinalEnchantOutcome.Mismatched
                        }
                    }

                    is RngEvent.Reset -> if (event.type == RngCallType.DESYNC) FinalEnchantOutcome.Desynced else null
                    is RngEvent.Maintained -> null
                } ?: return@addListener

                removeListener()

                if (continuation.isActive) {
                    continuation.resume(outcome)
                }
            }

            continuation.invokeOnCancellation { removeListener() }
        }

    private fun sendStartingFeedback(translationKey: String) {
        Chat.sendFeedback(
            Component.translatable(translationKey)
                .withStyle(ChatFormatting.GRAY)
                .append(" ")
                .append(Chat.cancelButton())
        )
    }

    private fun sendUnexpectedCallError(callType: RngCallType, retryCommand: String?) {
        sendWithRetry(
            Component.translatable("enchk.commands.subcommand.enchant.unexpectedCall", callType.resetMessage)
                .withStyle(ChatFormatting.RED),
            retryCommand
        )
    }

    private fun sendWithRetry(message: MutableComponent, retryCommand: String?) {
        if (retryCommand != null) {
            message.append(" ").append(Chat.retryButton(retryCommand))
        }

        Chat.sendFeedback(message)
    }

    private fun reportReady(result: ManipulateResult) {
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
                .append(" ")
                .append(Chat.cancelButton())
        )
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

        when (result.itemThrows) {
            ManipulateResult.NO_DUMMY -> {
                message.append(
                    Component.translatable("enchk.enchant.match.noDummy").withStyle(ChatFormatting.GREEN)
                )
            }

            0 -> {
                message.append(
                    Component.translatable("enchk.enchant.match.dummyOnly").withStyle(ChatFormatting.YELLOW)
                )
            }

            else -> {
                val seconds = "%.1f".format(result.itemThrows / (20.0 * ItemThrower.throwsPerTick()))
                message.append(
                    Component.translatable("enchk.enchant.match.throws", result.itemThrows)
                        .withStyle(ChatFormatting.WHITE)
                ).append(
                    Component.translatable("enchk.enchant.match.throwsTime", seconds)
                        .withStyle(ChatFormatting.GRAY)
                )
            }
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
        EnchantmentSearch.sortIntoTooltipOrder(enchantmentRegistry, sortedEnchantments)

        for (enchantment in sortedEnchantments) {
            message.append("\n")
                .append(Component.literal("  - ").withStyle(ChatFormatting.DARK_GRAY))
                .append(EnchantmentSearch.formatEnchantment(enchantment))
        }

        if (enchantCommand != null) {
            message.append("\n").append(Chat.enchantButton(enchantCommand))
        }

        Chat.sendFeedback(message)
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
}
