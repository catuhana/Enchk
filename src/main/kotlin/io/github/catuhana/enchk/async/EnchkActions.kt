package io.github.catuhana.enchk.async

import io.github.catuhana.enchk.Enchk.logger
import io.github.catuhana.enchk.Registrable
import io.github.catuhana.enchk.util.Chat
import kotlinx.coroutines.*
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component

internal object EnchkActions : Registrable {
    private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
        if (throwable !is CancellationException) {
            logger.error("Unhandled error in Enchk action", throwable)
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + ClientTickDispatcher + exceptionHandler)

    private var activeJob: Job? = null
    private var activeName: String? = null

    override fun register() {
        ClientPlayConnectionEvents.DISCONNECT.register { _, _ -> cancelSilently() }
        ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register { _, _ -> cancelSilently() }
    }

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
