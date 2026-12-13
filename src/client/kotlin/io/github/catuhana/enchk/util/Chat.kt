package io.github.catuhana.enchk.util

import com.demonwav.mcdev.annotations.Translatable
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.ClickEvent
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.HoverEvent
import net.minecraft.network.chat.MutableComponent

object Chat {
    fun sendFeedback(message: Component) {
        Minecraft.getInstance().gui.hud.chat.addClientSystemMessage(message)
    }

    fun sendFeedback(@Translatable key: String, vararg args: Any) {
        sendFeedback(Component.translatable(key, *args))
    }

    fun sendError(message: Component) {
        sendFeedback(Component.empty().append(message).withStyle(ChatFormatting.RED))
    }

    fun sendError(@Translatable key: String, vararg args: Any) {
        sendError(Component.translatable(key, *args))
    }

    fun sendWarning(@Translatable key: String, vararg args: Any) {
        sendFeedback(Component.translatable(key, *args).withStyle(ChatFormatting.YELLOW))
    }

    fun sendHelp(@Translatable key: String, vararg args: Any) {
        sendFeedback(Component.translatable(key, *args).withStyle(ChatFormatting.AQUA))
    }

    fun setOverlay(message: Component, durationTicks: Int? = null) {
        val hud = Minecraft.getInstance().gui.hud
        hud.setOverlayMessage(message, false)
        if (durationTicks != null) {
            hud.overlayMessageTime = durationTicks
        }
    }

    fun commandButton(@Translatable key: String, command: String): MutableComponent =
        commandButton(Component.translatable(key), command)

    private fun commandButton(label: MutableComponent, command: String): MutableComponent =
        label.withStyle { style ->
            style
                .applyFormat(ChatFormatting.UNDERLINE)
                .withColor(ChatFormatting.GREEN)
                .withClickEvent(ClickEvent.RunCommand(command))
                .withHoverEvent(HoverEvent.ShowText(Component.literal(command)))
        }
}
