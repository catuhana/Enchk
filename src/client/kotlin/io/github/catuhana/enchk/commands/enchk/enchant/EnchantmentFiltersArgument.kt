package io.github.catuhana.enchk.commands.enchk.enchant

import com.mojang.brigadier.StringReader
import com.mojang.brigadier.arguments.ArgumentType
import com.mojang.brigadier.context.CommandContext
import com.mojang.brigadier.suggestion.Suggestions
import com.mojang.brigadier.suggestion.SuggestionsBuilder
import io.github.catuhana.enchk.util.toStack
import net.minecraft.commands.CommandBox
import net.minecraft.commands.arguments.item.ItemInput
import net.minecraft.commands.suggestions.SuggestionContext
import java.util.concurrent.CompletableFuture

object EnchantmentFiltersArgument : ArgumentType<EnchantmentFilters> {
    override fun parse(reader: StringReader): EnchantmentFilters =
        parse(reader, CommandBox.grabParseContext())

    override fun <S> parse(reader: StringReader, source: S): EnchantmentFilters {
        val context = source as? SuggestionContext
            ?: throw UnsupportedOperationException("Unsupported command source: $source")

        return EnchantmentFiltersParser(
            reader,
            EnchantingTable.of(context.holderLookups()),
            stack = null
        ).parse()
    }

    override fun <S> listSuggestions(
        context: CommandContext<S>,
        builder: SuggestionsBuilder
    ): CompletableFuture<Suggestions> {
        val suggestionContext = context.source as? SuggestionContext ?: return builder.buildFuture()
        val reader = StringReader(builder.input).apply { cursor = builder.start }
        val stack = runCatching {
            context.getArgument(ITEM_ARG, ItemInput::class.java).toStack()
        }.getOrNull()

        return EnchantmentFiltersParser(
            reader,
            EnchantingTable.of(suggestionContext.holderLookups()),
            stack
        ).suggestions(builder)
    }
}
