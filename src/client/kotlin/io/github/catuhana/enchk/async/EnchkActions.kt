package io.github.catuhana.enchk.async

import io.github.catuhana.enchk.Enchk.Logger
import io.github.catuhana.enchk.util.Chat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component

/**
 * Single-slot coroutine runner for multi-tick client workflows (e.g. seed cracking
 * and enchantment manipulation). Only one action may run at a time.
 */
object EnchkActions {
    private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
        if (throwable !is CancellationException) {
            Logger.error("Unhandled error in Enchk action", throwable)
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + ClientTickDispatcher + exceptionHandler)

    private var activeJob: Job? = null
    private var activeName: String? = null

    internal fun register() {
        ClientPlayConnectionEvents.DISCONNECT.register { _, _ -> cancelSilently() }
        ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register { _, _ -> cancelSilently() }
    }

    /**
     * Launches a new named action if none is currently running.
     * If another action is active, reports an error with a clickable `[Cancel]` prompt and returns `false`.
     */
    fun launch(name: String, block: suspend CoroutineScope.() -> Unit): Boolean {
        val current = activeJob
        if (current != null && current.isActive) {
            val runningName = activeName ?: "action"
            Chat.sendFeedback(
                Component.translatable("enchk.commands.busy", runningName)
                    .withStyle(ChatFormatting.RED)
                    .append(" ")
                    .append(Chat.cancelButton())
            )
            return false
        }

        activeName = name
        val job = scope.launch(block = block)
        activeJob = job
        job.invokeOnCompletion {
            if (activeJob === job) {
                activeJob = null
                activeName = null
            }
        }
        return true
    }

    /**
     * Cancels the active action, returning its name if one was running or `null` otherwise.
     */
    fun cancel(): String? {
        val job = activeJob
        if (job == null || !job.isActive) {
            return null
        }
        val name = activeName
        activeJob = null
        activeName = null
        job.cancel()
        return name
    }

    private fun cancelSilently() {
        cancel()
    }
}
