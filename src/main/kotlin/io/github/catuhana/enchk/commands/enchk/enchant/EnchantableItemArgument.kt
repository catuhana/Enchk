package io.github.catuhana.enchk.commands.enchk.enchant

import com.mojang.brigadier.StringReader
import com.mojang.brigadier.context.CommandContext
import com.mojang.brigadier.exceptions.DynamicCommandExceptionType
import com.mojang.brigadier.suggestion.Suggestions
import com.mojang.brigadier.suggestion.SuggestionsBuilder
import io.github.catuhana.enchk.commands.ClientArgumentType
import io.github.catuhana.enchk.util.keyOrThrow
import io.github.catuhana.enchk.util.suggestResources
import io.github.catuhana.enchk.util.toStack
import net.minecraft.commands.arguments.item.ItemArgument
import net.minecraft.commands.arguments.item.ItemInput
import net.minecraft.commands.suggestions.SuggestionContext
import net.minecraft.network.chat.Component
import java.util.concurrent.CompletableFuture

object EnchantableItemArgument : ClientArgumentType<ItemInput>() {
    private val vanilla = ItemArgument.item()

    private val NOT_ENCHANTABLE = DynamicCommandExceptionType { item ->
        Component.translatable(
            "enchk.commands.subcommand.enchant.isNotEnchantable",
            item
        )
    }

    override fun StringReader.parse(context: SuggestionContext): ItemInput {
        val start = cursor
        val item = ItemArgument.INSTANCE.parse(this, context)

        val enchantingTable = EnchantingTable.of(context.holderLookups())

        if (!enchantingTable.isEnchantable(item.toStack())) {
            cursor = start

            throw NOT_ENCHANTABLE.createWithContext(this, item.item().keyOrThrow().identifier())
        }

        return item
    }

    override fun <S> SuggestionsBuilder.suggest(
        context: CommandContext<S>,
        source: SuggestionContext
    ): CompletableFuture<Suggestions> {
        if ('[' in remaining)
            return vanilla.listSuggestions(context, this)

        val enchantingTable = EnchantingTable.of(source.holderLookups())

        return suggestResources(enchantingTable.enchantableItems.map { it.key().identifier() })
    }
}
