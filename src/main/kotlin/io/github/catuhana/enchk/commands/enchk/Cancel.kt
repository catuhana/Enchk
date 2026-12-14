package io.github.catuhana.enchk.commands.enchk

import com.mojang.brigadier.builder.LiteralArgumentBuilder
import io.github.catuhana.enchk.async.EnchkActions
import io.github.catuhana.enchk.commands.Command
import io.github.catuhana.enchk.util.Chat
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import com.mojang.brigadier.Command as BrigadierCommand

object Cancel : Command("cancel") {
    override fun LiteralArgumentBuilder<FabricClientCommandSource>.configure() {
        executes {
            val cancelled = EnchkActions.cancel()
            if (cancelled != null) {
                Chat.sendFeedback(
                    Component.translatable("enchk.commands.subcommand.cancel.success", cancelled)
                        .withStyle(ChatFormatting.GRAY)
                )

                BrigadierCommand.SINGLE_SUCCESS
            } else {
                Chat.sendError("enchk.commands.subcommand.cancel.none")

                0
            }
        }
    }
}
