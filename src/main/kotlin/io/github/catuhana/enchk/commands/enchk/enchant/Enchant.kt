package io.github.catuhana.enchk.commands.enchk.enchant

import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.mojang.brigadier.context.CommandContext
import io.github.catuhana.enchk.commands.Command
import io.github.catuhana.enchk.enchant.EnchantmentCracker
import io.github.catuhana.enchk.util.keyOrThrow
import io.github.catuhana.enchk.util.toStack
import net.fabricmc.fabric.api.client.command.v2.ClientCommands
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource
import net.minecraft.commands.arguments.item.ItemInput
import com.mojang.brigadier.Command as BrigadierCommand

internal const val ITEM_ARGUMENT = "item"
internal const val ENCHANTMENTS_ARGUMENT = "enchantments"
internal const val FILTERS_ARGUMENT = "filters"

object Enchant : Command("enchant") {
    override fun LiteralArgumentBuilder<FabricClientCommandSource>.configure() {
        configureEnchantArguments(simulate = false)
    }
}

object Simulate : Command("simulate") {
    override fun LiteralArgumentBuilder<FabricClientCommandSource>.configure() {
        configureEnchantArguments(simulate = true)
    }
}

private fun LiteralArgumentBuilder<FabricClientCommandSource>.configureEnchantArguments(simulate: Boolean) {
    then(
        ClientCommands.argument(ITEM_ARGUMENT, EnchantableItemArgument)
            .then(
                ClientCommands.literal("exact")
                    .then(
                        ClientCommands.argument(ENCHANTMENTS_ARGUMENT, ExactEnchantmentsArgument)
                            .executes { executeEnchant(it, ENCHANTMENTS_ARGUMENT, simulate) }
                    )
            )
            .then(
                ClientCommands.argument(FILTERS_ARGUMENT, EnchantmentClausesArgument)
                    .executes { executeEnchant(it, FILTERS_ARGUMENT, simulate) }
            )
    )
}

private fun executeEnchant(
    context: CommandContext<FabricClientCommandSource>,
    filtersArgument: String,
    simulate: Boolean
): Int {
    val item = context.getArgument(ITEM_ARGUMENT, ItemInput::class.java)
    val filters = context.getArgument(filtersArgument, EnchantmentFilters::class.java)
    val enchantingTable = EnchantingTable.of(context.source.holderLookups())

    val stack = item.toStack()
    filters.validate(stack, item.item().keyOrThrow().identifier(), enchantingTable)

    val started = if (simulate) {
        EnchantmentCracker.simulate(stack, filters, toEnchantCommand(context))
    } else {
        EnchantmentCracker.enchant(stack, filters, toCommandString(context))
    }

    return if (started) {
        BrigadierCommand.SINGLE_SUCCESS
    } else {
        0
    }
}

private fun toCommandString(context: CommandContext<FabricClientCommandSource>): String {
    val input = context.input

    return if (input.startsWith('/')) input else "/$input"
}

private fun toEnchantCommand(context: CommandContext<FabricClientCommandSource>): String? {
    val simulateNode = context.nodes.firstOrNull { it.node.name == "simulate" } ?: return null

    val input = context.input
    val range = simulateNode.range

    val replaced = input.substring(0, range.start) + "enchant" + input.substring(range.end)

    return if (replaced.startsWith('/')) replaced else "/$replaced"
}
