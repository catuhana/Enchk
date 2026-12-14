package io.github.catuhana.enchk.commands.enchk

import com.mojang.brigadier.builder.LiteralArgumentBuilder
import io.github.catuhana.enchk.commands.Command
import io.github.catuhana.enchk.rng.SeedCracker
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource
import com.mojang.brigadier.Command as BrigadierCommand

object Crack : Command("crack") {
    override fun LiteralArgumentBuilder<FabricClientCommandSource>.configure() {
        executes {
            if (SeedCracker.start()) BrigadierCommand.SINGLE_SUCCESS else 0
        }
    }
}
