package io.github.catuhana.enchk.commands.enchk

import com.mojang.brigadier.builder.LiteralArgumentBuilder
import io.github.catuhana.enchk.async.EnchkActions
import io.github.catuhana.enchk.commands.Command
import io.github.catuhana.enchk.enchant.EnchantmentCracker
import io.github.catuhana.enchk.rng.PlayerRng
import io.github.catuhana.enchk.util.Chat
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import com.mojang.brigadier.Command as BrigadierCommand

object Reset : Command("reset") {
    override fun LiteralArgumentBuilder<FabricClientCommandSource>.configure() {
        executes {
            EnchkActions.cancel()
            PlayerRng.resetSilently()
            EnchantmentCracker.reset()

            Chat.sendFeedback(
                Component.translatable("enchk.commands.subcommand.reset.success")
                    .withStyle(ChatFormatting.GRAY)
            )

            BrigadierCommand.SINGLE_SUCCESS
        }
    }
}
