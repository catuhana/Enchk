package io.github.catuhana.enchk.commands.enchk.enchant

import com.mojang.brigadier.StringReader
import com.mojang.brigadier.context.CommandContext
import com.mojang.brigadier.suggestion.Suggestions
import com.mojang.brigadier.suggestion.SuggestionsBuilder
import io.github.catuhana.enchk.commands.ClientArgumentType
import io.github.catuhana.enchk.util.toStack
import net.minecraft.commands.arguments.item.ItemInput
import net.minecraft.commands.suggestions.SuggestionContext
import net.minecraft.world.item.ItemStack
import java.util.concurrent.CompletableFuture

object ExactEnchantmentsArgument : ClientArgumentType<EnchantmentFilters.Exact>() {
    override fun StringReader.parse(context: SuggestionContext): EnchantmentFilters.Exact =
        ExactEnchantmentsParser(this, EnchantingTable.of(context.holderLookups()), stack = null).parse()

    override fun <S> SuggestionsBuilder.suggest(
        context: CommandContext<S>,
        source: SuggestionContext
    ): CompletableFuture<Suggestions> =
        ExactEnchantmentsParser(
            StringReader(input).apply { cursor = start },
            EnchantingTable.of(source.holderLookups()),
            context.itemStackOrNull()
        ).suggestions(this)
}

object EnchantmentClausesArgument : ClientArgumentType<EnchantmentFilters.Clauses>() {
    override fun StringReader.parse(context: SuggestionContext): EnchantmentFilters.Clauses =
        EnchantmentClausesParser(this, EnchantingTable.of(context.holderLookups()), stack = null).parse()

    override fun <S> SuggestionsBuilder.suggest(
        context: CommandContext<S>,
        source: SuggestionContext
    ): CompletableFuture<Suggestions> =
        EnchantmentClausesParser(
            StringReader(input).apply { cursor = start },
            EnchantingTable.of(source.holderLookups()),
            context.itemStackOrNull()
        ).suggestions(this)
}

private fun CommandContext<*>.itemStackOrNull(): ItemStack? =
    runCatching { getArgument(ITEM_ARGUMENT, ItemInput::class.java).toStack() }.getOrNull()
