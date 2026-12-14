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

internal const val ITEM_ARG = "item"
internal const val ENCHANTMENTS_ARG = "enchantments"
internal const val FILTERS_ARG = "filters"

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
        ClientCommands.argument(ITEM_ARG, EnchantableItemArgument)
            .then(
                ClientCommands.literal("exact")
                    .then(
                        ClientCommands.argument(ENCHANTMENTS_ARG, ExactEnchantmentsArgument)
                            .executes { executeEnchant(it, ENCHANTMENTS_ARG, simulate) }
                    )
            )
            .then(
                ClientCommands.argument(FILTERS_ARG, EnchantmentClausesArgument)
                    .executes { executeEnchant(it, FILTERS_ARG, simulate) }
            )
    )
}

private fun executeEnchant(
    context: CommandContext<FabricClientCommandSource>,
    filtersArg: String,
    simulate: Boolean
): Int {
    val item = context.getArgument(ITEM_ARG, ItemInput::class.java)
    val filters = context.getArgument(filtersArg, EnchantmentFilters::class.java)
    val enchantingTable = EnchantingTable.of(context.source.holderLookups())

    val stack = item.toStack()
    filters.validate(stack, item.item().keyOrThrow().identifier(), enchantingTable)

    val enchantCommand = if (simulate) toEnchantCommand(context) else null
    return if (EnchantmentCracker.manipulate(stack, filters, simulate, enchantCommand)) {
        BrigadierCommand.SINGLE_SUCCESS
    } else {
        0
    }
}

private fun toEnchantCommand(context: CommandContext<FabricClientCommandSource>): String? {
    val simulateNode = context.nodes.firstOrNull { it.node.name == "simulate" } ?: return null

    val input = context.input
    val range = simulateNode.range

    val replaced = input.substring(0, range.start) + "enchant" + input.substring(range.end)

    return if (replaced.startsWith('/')) replaced else "/$replaced"
}
