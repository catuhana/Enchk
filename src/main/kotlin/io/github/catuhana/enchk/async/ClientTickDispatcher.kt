package io.github.catuhana.enchk.async

import io.github.catuhana.enchk.Registrable
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.suspendCancellableCoroutine
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.minecraft.client.Minecraft
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.resume

internal object ClientTickDispatcher : CoroutineDispatcher(), Registrable {
    private val pending = ConcurrentLinkedQueue<Runnable>()
    private val nextTickWaiters = mutableListOf<CancellableContinuation<Unit>>()

    override fun register() {
        ClientTickEvents.END_CLIENT_TICK.register { drain() }
    }

    override fun dispatch(context: CoroutineContext, block: Runnable) {
        pending.add(block)
    }

    suspend fun awaitNextTick() = suspendCancellableCoroutine { continuation ->
        val minecraft = Minecraft.getInstance()

        val registerWaiter = {
            if (continuation.isActive) {
                nextTickWaiters.add(continuation)

                continuation.invokeOnCancellation {
                    if (minecraft.isSameThread) {
                        nextTickWaiters.remove(continuation)
                    } else {
                        minecraft.execute { nextTickWaiters.remove(continuation) }
                    }
                }
            }
        }

        if (minecraft.isSameThread) {
            registerWaiter()
        } else {
            minecraft.execute(registerWaiter)
        }
    }

    private fun drain() {
        if (nextTickWaiters.isNotEmpty()) {
            val waiters = nextTickWaiters.toList()
            nextTickWaiters.clear()
            for (continuation in waiters) {
                if (continuation.isActive) {
                    continuation.resume(Unit)
                }
            }
        }

        var remaining = pending.size
        while (remaining-- > 0) {
            pending.poll()?.run() ?: break
        }
    }
}
