package io.github.catuhana.enchk.util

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

    fun sendError(key: String, vararg args: Any) {
        sendFeedback(Component.translatable(key, *args).withStyle(ChatFormatting.RED))
    }

    fun sendWarning(key: String, vararg args: Any) {
        sendFeedback(Component.translatable(key, *args).withStyle(ChatFormatting.YELLOW))
    }

    fun sendHelp(key: String, vararg args: Any) {
        sendFeedback(Component.translatable(key, *args).withStyle(ChatFormatting.GRAY))
    }

    fun setOverlay(message: Component, durationTicks: Int? = null) {
        val hud = Minecraft.getInstance().gui.hud

        hud.setOverlayMessage(message, false)

        if (durationTicks != null) {
            hud.overlayMessageTime = durationTicks
        }
    }

    private fun actionButton(key: String, command: String, colour: ChatFormatting): MutableComponent {
        val hover = Component.translatable(
            "enchk.commands.button.hover",
            Component.literal(command).withStyle(ChatFormatting.WHITE)
        ).withStyle(ChatFormatting.GRAY)

        return Component.empty()
            .append(Component.literal("[").withStyle(ChatFormatting.DARK_GRAY))
            .append(Component.translatable(key).withStyle(colour))
            .append(Component.literal("]").withStyle(ChatFormatting.DARK_GRAY))
            .withStyle { style ->
                style
                    .withClickEvent(ClickEvent.RunCommand(command))
                    .withHoverEvent(HoverEvent.ShowText(hover))
            }
    }

    fun cancelButton(): MutableComponent =
        actionButton("enchk.commands.button.cancel", "/enchk cancel", ChatFormatting.RED)

    fun enchantButton(command: String): MutableComponent =
        actionButton("enchk.commands.button.enchant", command, ChatFormatting.GREEN)

    fun retryButton(command: String): MutableComponent =
        actionButton("enchk.commands.button.retry", command, ChatFormatting.YELLOW)

    fun withCopyHover(base: MutableComponent, tooltip: Component, copyText: String): MutableComponent {
        val fullTooltip = tooltip.copy()
            .append("\n")
            .append(Component.translatable("enchk.tooltip.clickToCopy").withStyle(ChatFormatting.DARK_GRAY))

        return base.withStyle { style ->
            style
                .withHoverEvent(HoverEvent.ShowText(fullTooltip))
                .withClickEvent(ClickEvent.CopyToClipboard(copyText))
        }
    }
}
