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
    private data class ActiveAction(val name: String, val job: Job)

    private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
        if (throwable !is CancellationException) {
            logger.error("Unhandled error in Enchk action", throwable)
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + ClientTickDispatcher + exceptionHandler)

    private var activeAction: ActiveAction? = null

    override fun register() {
        ClientPlayConnectionEvents.DISCONNECT.register { _, _ -> cancelSilently() }
        ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register { _, _ -> cancelSilently() }
    }

    fun launch(name: String, block: suspend CoroutineScope.() -> Unit): Boolean {
        val current = activeAction
        if (current != null && current.job.isActive) {
            Chat.sendFeedback(
                Component.translatable("enchk.commands.busy", current.name)
                    .withStyle(ChatFormatting.RED)
                    .append(" ")
                    .append(Chat.cancelButton())
            )

            return false
        }

        val job = scope.launch(block = block)
        val action = ActiveAction(name, job)
        activeAction = action

        job.invokeOnCompletion {
            if (activeAction === action) {
                activeAction = null
            }
        }

        return true
    }

    fun cancel(): String? {
        val current = activeAction
        if (current == null || !current.job.isActive) {
            return null
        }

        activeAction = null
        current.job.cancel()

        return current.name
    }

    private fun cancelSilently() {
        cancel()
    }
}
