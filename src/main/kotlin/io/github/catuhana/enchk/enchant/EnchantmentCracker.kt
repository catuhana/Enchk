package io.github.catuhana.enchk.enchant

import io.github.catuhana.enchk.Registrable
import io.github.catuhana.enchk.async.EnchkActions
import io.github.catuhana.enchk.commands.enchk.enchant.EnchantmentFilters
import io.github.catuhana.enchk.rng.ItemThrower
import io.github.catuhana.enchk.rng.PlayerCrackState
import io.github.catuhana.enchk.rng.PlayerRng
import io.github.catuhana.enchk.rng.RngCallEvent
import io.github.catuhana.enchk.rng.RngCallType
import io.github.catuhana.enchk.rng.SeedCracker
import io.github.catuhana.enchk.rng.ThrowOutcome
import io.github.catuhana.enchk.util.Chat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.core.Registry
import net.minecraft.core.registries.Registries
import net.minecraft.network.chat.Component
import net.minecraft.sounds.SoundEvents
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.enchantment.Enchantment
import kotlin.math.roundToInt

internal object EnchantmentCracker : Registrable {
    private const val PROGRESS_BAR_WIDTH = 20

    var expectedBookshelves: Int? = null
        private set

    var expectedSlot: Int? = null
        private set

    private var waitingForDummyEnchant: CompletableDeferred<Unit>? = null
    private var unexpectedRngHandler: ((RngCallType) -> Unit)? = null
    private var isThrowingItems = false

    override fun register() {
        ClientPlayConnectionEvents.DISCONNECT.register { _, _ ->
            clearTargets()
        }

        ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register { _, _ ->
            clearTargets()
        }

        PlayerRng.addListener { onRngCall(it) }
    }

    fun reset() {
        XpSeedTracker.reset()
        clearTargets()
    }

    internal fun clearTargets() {
        expectedBookshelves = null
        expectedSlot = null
    }

    fun manipulate(
        stack: ItemStack,
        filters: EnchantmentFilters,
        simulate: Boolean,
        enchantCommand: String? = null
    ): Boolean {
        val knownPlayerSeed = PlayerRng.currentSeed
        val knownXpSeed = XpSeedTracker.crackedXpSeed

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

    private fun onRngCall(event: RngCallEvent) {
        if (event.type != RngCallType.ENCHANTING) {
            if (!isThrowingItems) {
                unexpectedRngHandler?.invoke(event.type)
            }

            return
        }

        if (PlayerRng.state == PlayerCrackState.Cracking) return

        clearTargets()
        waitingForDummyEnchant?.complete(Unit)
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
                preMatchedNoDummy = EnchantmentSearch.search(stack, filters, null, crackedXpSeed, enchantmentRegistry)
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
                        ?: EnchantmentSearch.search(stack, filters, playerSeed, crackedXpSeed, enchantmentRegistry)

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
                        if (throwsNeeded > 0 && !throwRequiredItems(throwsNeeded)) {
                            return@launch
                        }

                        awaitDummyEnchant()
                    }

                    if (XpSeedTracker.isXpSeedCracked()) {
                        reportReady(result)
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

    private suspend fun throwRequiredItems(throwsNeeded: Int): Boolean {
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
                Chat.sendError(
                    "enchk.commands.subcommand.enchant.unexpectedCall",
                    outcome.callType.resetMessage
                )

                false
            }

            is ThrowOutcome.Failed -> false
        }
    }

    private suspend fun awaitDummyEnchant() {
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
        )

        expectedBookshelves = result.bookshelves
        expectedSlot = result.slot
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
