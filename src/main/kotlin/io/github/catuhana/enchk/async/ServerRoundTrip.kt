package io.github.catuhana.enchk.async

import io.github.catuhana.enchk.Enchk.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.minecraft.client.multiplayer.ClientPacketListener
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket

/**
 * Suspends until the server has processed all previously sent packets by issuing
 * a `REQUEST_STATS` packet and awaiting the matching `ClientboundAwardStatsPacket`.
 */
object ServerRoundTrip {
    private var nextSendId = 0L
    private var nextReceiveId = 0L
    private val pending = mutableMapOf<Long, CompletableDeferred<Unit>>()

    internal fun register() {
        ClientPlayConnectionEvents.INIT.register { _, _ -> reset() }
        ClientPlayConnectionEvents.DISCONNECT.register { _, _ -> reset() }
    }

    @JvmStatic
    @Synchronized
    fun onSendRequestStats() {
        nextSendId++
    }

    @JvmStatic
    @Synchronized
    fun onReceiveStats() {
        if (nextReceiveId == nextSendId) {
            Logger.warn("Received stats packet without a matching request")
            return
        }

        pending.remove(nextReceiveId)?.complete(Unit)
        nextReceiveId++
    }

    @Synchronized
    fun reset() {
        pending.values.forEach { it.cancel() }
        pending.clear()
        nextSendId = 0L
        nextReceiveId = 0L
    }

    suspend fun await(connection: ClientPacketListener) {
        if (!connection.connection.isConnected) {
            throw CancellationException("Disconnected from server")
        }

        val deferred = CompletableDeferred<Unit>()
        val requestId = synchronized(this) {
            val id = nextSendId
            pending[id] = deferred
            id
        }

        connection.send(ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.REQUEST_STATS))
        try {
            deferred.await()
        } finally {
            synchronized(this) {
                pending.remove(requestId)
            }
        }
    }
}
