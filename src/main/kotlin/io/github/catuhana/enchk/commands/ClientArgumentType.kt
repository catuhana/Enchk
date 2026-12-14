package io.github.catuhana.enchk.commands

import com.mojang.brigadier.StringReader
import com.mojang.brigadier.arguments.ArgumentType
import com.mojang.brigadier.context.CommandContext
import com.mojang.brigadier.suggestion.Suggestions
import com.mojang.brigadier.suggestion.SuggestionsBuilder
import net.minecraft.commands.CommandBox
import net.minecraft.commands.suggestions.SuggestionContext
import java.util.concurrent.CompletableFuture

abstract class ClientArgumentType<T> : ArgumentType<T> {
    protected abstract fun StringReader.parse(context: SuggestionContext): T

    protected open fun <S> SuggestionsBuilder.suggest(
        context: CommandContext<S>,
        source: SuggestionContext
    ): CompletableFuture<Suggestions> = buildFuture()

    final override fun parse(reader: StringReader): T =
        parse(reader, CommandBox.grabParseContext())

    final override fun <S> parse(reader: StringReader, source: S): T {
        val context = source as? SuggestionContext
            ?: throw UnsupportedOperationException("Unsupported command source: $source")

        return reader.parse(context)
    }

    final override fun <S> listSuggestions(
        context: CommandContext<S>,
        builder: SuggestionsBuilder
    ): CompletableFuture<Suggestions> {
        val source = context.source as? SuggestionContext ?: return builder.buildFuture()

        return builder.suggest(context, source)
    }
}
