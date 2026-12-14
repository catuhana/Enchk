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

/**
 * [CoroutineDispatcher] that executes continuations on the Minecraft client thread
 * at the end of each client tick.
 */
object ClientTickDispatcher : CoroutineDispatcher() {
    private val pending = ConcurrentLinkedQueue<Runnable>()
    private val nextTickWaiters = mutableListOf<CancellableContinuation<Unit>>()

    internal fun register() {
        ClientTickEvents.END_CLIENT_TICK.register { drain() }
    }

    override fun dispatch(context: CoroutineContext, block: Runnable) {
        pending.add(block)
    }

    /**
     * Suspends the current coroutine until the next client tick finishes.
     */
    suspend fun awaitNextTick() = suspendCancellableCoroutine { cont ->
        val registerWaiter = {
            if (cont.isActive) {
                nextTickWaiters.add(cont)
                cont.invokeOnCancellation {
                    val mc = Minecraft.getInstance()
                    if (mc.isSameThread) {
                        nextTickWaiters.remove(cont)
                    } else {
                        mc.execute { nextTickWaiters.remove(cont) }
                    }
                }
            }
        }

        val mc = Minecraft.getInstance()
        if (mc.isSameThread) {
            registerWaiter()
        } else {
            mc.execute(registerWaiter)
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
