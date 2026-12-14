package io.github.catuhana.enchk.async

import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.suspendCancellableCoroutine
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.minecraft.client.Minecraft
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.resume

object ClientTickDispatcher : CoroutineDispatcher() {
    private val pending = ConcurrentLinkedQueue<Runnable>()
    private val nextTickWaiters = mutableListOf<CancellableContinuation<Unit>>()

    internal fun register() {
        ClientTickEvents.END_CLIENT_TICK.register { drain() }
    }

    override fun dispatch(context: CoroutineContext, block: Runnable) {
        pending.add(block)
    }

    suspend fun awaitNextTick() = suspendCancellableCoroutine { cont ->
        val minecraft = Minecraft.getInstance()

        val registerWaiter = {
            if (cont.isActive) {
                nextTickWaiters.add(cont)

                cont.invokeOnCancellation {
                    if (minecraft.isSameThread) {
                        nextTickWaiters.remove(cont)
                    } else {
                        minecraft.execute { nextTickWaiters.remove(cont) }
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
            for (cont in waiters) {
                if (cont.isActive) {
                    cont.resume(Unit)
                }
            }
        }

        var remaining = pending.size
        while (remaining-- > 0) {
            pending.poll()?.run() ?: break
        }
    }
}
