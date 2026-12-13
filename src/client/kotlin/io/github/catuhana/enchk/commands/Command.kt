package io.github.catuhana.enchk.commands

import com.mojang.brigadier.builder.LiteralArgumentBuilder
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback
import net.fabricmc.fabric.api.client.command.v2.ClientCommands
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource

abstract class Command(private val name: String) {
    protected open val subcommands: List<Command> = emptyList()

    protected open fun LiteralArgumentBuilder<FabricClientCommandSource>.configure() {
    }

    internal fun node(): LiteralArgumentBuilder<FabricClientCommandSource> =
        ClientCommands.literal(name).apply {
            configure()

            subcommands.forEach { then(it.node()) }
        }
}

fun registerCommands(vararg commands: Command) =
    ClientCommandRegistrationCallback.EVENT.register { dispatcher, _ ->
        commands.forEach { dispatcher.register(it.node()) }
    }
