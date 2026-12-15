package io.github.catuhana.enchk.rng

import io.github.catuhana.enchk.Enchk.Logger
import io.github.catuhana.enchk.async.ClientTickDispatcher
import io.github.catuhana.enchk.async.ServerRoundTrip
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import net.minecraft.client.Minecraft
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket
import net.minecraft.world.entity.EntityTypes

sealed interface ThrowOutcome {
    data object Success : ThrowOutcome
    data class Failed(val reason: PlayerRng.ThrowResult.Failure) : ThrowOutcome
    data class UnexpectedRng(val callType: RngCallType) : ThrowOutcome
}

object ItemThrower {
    private var activeSpawnHandler: ((ClientboundAddEntityPacket) -> Unit)? = null

    @JvmStatic
    fun onAddEntity(packet: ClientboundAddEntityPacket) {
        if (packet.type != EntityTypes.ITEM) return

        val handler = activeSpawnHandler ?: return
        val player = Minecraft.getInstance().player ?: return

        if (player.eyePosition.distanceToSqr(packet.x, packet.y, packet.z) > 1.0) return

        handler(packet)
    }

    suspend fun throwItems(
        count: Int,
        requireCrackedRng: Boolean = true,
        waitForItems: Boolean = false,
        onThrown: (sent: Int, total: Int) -> Unit = { _, _ -> },
        onWaitingForItems: () -> Unit = {},
        onItemSpawn: (ClientboundAddEntityPacket) -> Unit = {}
    ): ThrowOutcome {
        if (count <= 0) return ThrowOutcome.Success

        var sent = 0
        var confirmed = 0
        var isOwnThrow = false
        var unexpectedCall: RngCallType? = null
        var outcome: ThrowOutcome = ThrowOutcome.Success
        val reportedErrors = mutableSetOf<PlayerRng.ThrowResult.Failure>()

        coroutineScope {
            var workJob: Job? = null

            val removeRngListener = PlayerRng.addListener { event ->
                if (isOwnThrow && event.type == RngCallType.DROP_ITEM) {
                    if (requireCrackedRng) {
                        event.maintained = true
                    } else {
                        event.maintainedEvenIfUnknown = true
                    }

                    isOwnThrow = false
                } else if (unexpectedCall == null) {
                    unexpectedCall = event.type
                    workJob?.cancel()
                }
            }

            activeSpawnHandler = { packet ->
                confirmed++
                onItemSpawn(packet)
            }

            try {
                workJob = launch {
                    while (sent !in count..confirmed) {
                        val minecraft = Minecraft.getInstance()
                        val connection = minecraft.connection
                            ?: throw CancellationException("Disconnected from server")

                        if (minecraft.isPaused) {
                            ClientTickDispatcher.awaitNextTick()
                            continue
                        }

                        if (sent < count) {
                            isOwnThrow = true
                            val result = PlayerRng.throwItem()
                            isOwnThrow = false

                            if (unexpectedCall != null) {
                                return@launch
                            }

                            when (result) {
                                PlayerRng.ThrowResult.Success -> {
                                    onThrown(++sent, count)
                                }

                                PlayerRng.ThrowResult.Busy -> Unit

                                is PlayerRng.ThrowResult.NotEnoughItems -> {
                                    if (!waitForItems) {
                                        if (reportedErrors.add(result)) {
                                            result.sendError()
                                        }

                                        outcome = ThrowOutcome.Failed(result)

                                        return@launch
                                    }

                                    onWaitingForItems()
                                }

                                is PlayerRng.ThrowResult.Throttled -> {
                                    if (reportedErrors.add(result)) {
                                        result.sendError()
                                    }

                                    outcome = ThrowOutcome.Failed(result)

                                    return@launch
                                }
                            }
                        }

                        if (sent == count && confirmed < sent) {
                            ServerRoundTrip.await(connection)

                            if (confirmed < sent) {
                                val rejected = sent - confirmed

                                Logger.info("Server rejected {} item throw(s); rethrowing", rejected)

                                repeat(rejected) {
                                    PlayerRng.unthrowItem()
                                }

                                sent = confirmed
                            }
                        }

                        if (sent !in count..confirmed) {
                            ClientTickDispatcher.awaitNextTick()
                        }
                    }
                }

                workJob.join()
            } finally {
                activeSpawnHandler = null
                removeRngListener()
            }
        }

        return unexpectedCall?.let { ThrowOutcome.UnexpectedRng(it) } ?: outcome
    }
}
