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

    private fun sendError(message: Component) {
        sendFeedback(Component.empty().append(message).withStyle(ChatFormatting.RED))
    }

    fun sendError(@Translatable key: String, vararg args: Any) {
        sendError(Component.translatable(key, *args))
    }

    fun sendWarning(@Translatable key: String, vararg args: Any) {
        sendFeedback(Component.translatable(key, *args).withStyle(ChatFormatting.YELLOW))
    }

    private fun sendHelp(message: Component) {
        sendFeedback(Component.empty().append(message).withStyle(ChatFormatting.GRAY))
    }

    fun sendHelp(@Translatable key: String, vararg args: Any) {
        sendHelp(Component.translatable(key, *args))
    }

    fun setOverlay(message: Component, durationTicks: Int? = null) {
        val hud = Minecraft.getInstance().gui.hud

        hud.setOverlayMessage(message, false)

        if (durationTicks != null) {
            hud.overlayMessageTime = durationTicks
        }
    }

    private fun actionButton(@Translatable key: String, command: String, colour: ChatFormatting): MutableComponent {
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

    fun syncButton(@Translatable key: String = "enchk.commands.button.sync"): MutableComponent =
        actionButton(key, "/enchk sync", ChatFormatting.LIGHT_PURPLE)

    fun enchantButton(command: String): MutableComponent =
        actionButton("enchk.commands.button.enchant", command, ChatFormatting.GREEN)

    fun withHover(base: MutableComponent, tooltip: Component): MutableComponent =
        base.withStyle { it.withHoverEvent(HoverEvent.ShowText(tooltip)) }
}
