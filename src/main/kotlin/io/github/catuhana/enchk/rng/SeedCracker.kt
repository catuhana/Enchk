package io.github.catuhana.enchk.rng

import io.github.catuhana.enchk.async.EnchkActions
import io.github.catuhana.enchk.util.Chat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.Component
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket
import kotlin.math.sqrt

object SeedCracker {
    private const val NUM_THROWS = 10
    private const val MAX_ATTEMPTS = 5

    // Computed by brute-forcing all 48-bit seeds for item-drop horizontal velocity quantisation error.
    private const val MAX_ERROR = 0.00883889f

    fun start(): Boolean = EnchkActions.launch("sync") {
        crackInline()
    }

    /**
     * Cracks the 48-bit player RNG seed within the caller's active action coroutine,
     * returning the cracked seed or `null` if syncing failed or was interrupted.
     */
    suspend fun crackInline(): Long? {
        ServerBrand.warnIfModded()
        Chat.sendFeedback(
            Component.translatable("enchk.commands.subcommand.sync.starting")
                .withStyle(ChatFormatting.GRAY)
                .append(" ")
                .append(Chat.cancelButton())
        )

        try {
            for (attempt in 1..MAX_ATTEMPTS) {
                Chat.setOverlay(
                    Component.translatable("enchk.commands.subcommand.sync.attempt", attempt, MAX_ATTEMPTS)
                        .withStyle(ChatFormatting.LIGHT_PURPLE),
                    durationTicks = 100
                )

                val player = Minecraft.getInstance().player ?: return null
                player.snapTo(player.position(), player.yRot, 90f)
                player.connection.send(
                    ServerboundMovePlayerPacket.Rot(player.yRot, 90f, player.onGround(), player.horizontalCollision)
                )

                PlayerRng.beginCracking()

                val nextFloats = FloatArray(NUM_THROWS)
                var collected = 0

                val outcome = ItemThrower.throwItems(
                    count = NUM_THROWS,
                    requireCrackedRng = false,
                    onItemSpawn = { packet ->
                        if (collected < NUM_THROWS) {
                            val movement = packet.movement
                            nextFloats[collected++] =
                                sqrt(movement.x * movement.x + movement.z * movement.z).toFloat() * 50f
                        }
                    }
                )

                when (outcome) {
                    is ThrowOutcome.Failed -> {
                        PlayerRng.resetSilently()
                        return null
                    }

                    is ThrowOutcome.UnexpectedRng -> {
                        Chat.sendError(
                            "enchk.commands.subcommand.sync.unexpectedCall",
                            outcome.callType.resetMessage
                        )
                        return null
                    }

                    ThrowOutcome.Success -> Unit
                }

                val seeds = withContext(Dispatchers.Default) {
                    SeedLatticeSolver.findSeeds(nextFloats, MAX_ERROR)
                }

                // Abort cleanly if an unexpected RNG call occurred while solving off-thread.
                if (PlayerRng.state !is PlayerCrackState.Cracking) {
                    return null
                }

                if (seeds.size == 1) {
                    val seed = seeds[0]

                    PlayerRng.setCracked(seed)

                    val seedHover = Component.translatable(
                        "enchk.commands.subcommand.sync.success.seed",
                        Component.literal("%012X".format(seed)).withStyle(ChatFormatting.LIGHT_PURPLE)
                    ).withStyle(ChatFormatting.GRAY)

                    Chat.sendFeedback(
                        Chat.withHover(
                            Component.translatable("enchk.commands.subcommand.sync.success")
                                .withStyle(ChatFormatting.GREEN)
                                .append(" ")
                                .append(
                                    Component.translatable("enchk.commands.subcommand.sync.success.detail")
                                        .withStyle(ChatFormatting.GRAY)
                                ),
                            seedHover
                        )
                    )

                    return seed
                }
            }

            PlayerRng.resetSilently()
            Chat.sendError("enchk.commands.subcommand.sync.failed")
            Chat.sendHelp("enchk.commands.subcommand.sync.failed.help")

            return null
        } finally {
            if (PlayerRng.state is PlayerCrackState.Cracking) {
                PlayerRng.resetSilently()
            }
        }
    }
}
