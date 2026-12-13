package io.github.catuhana.enchk.commands.enchk.enchant

import com.mojang.brigadier.StringReader
import com.mojang.brigadier.arguments.ArgumentType
import com.mojang.brigadier.context.CommandContext
import com.mojang.brigadier.exceptions.DynamicCommandExceptionType
import com.mojang.brigadier.suggestion.Suggestions
import com.mojang.brigadier.suggestion.SuggestionsBuilder
import io.github.catuhana.enchk.util.idMatches
import io.github.catuhana.enchk.util.toStack
import net.minecraft.commands.CommandBox
import net.minecraft.commands.arguments.item.ItemArgument
import net.minecraft.commands.arguments.item.ItemInput
import net.minecraft.commands.suggestions.SuggestionContext
import net.minecraft.network.chat.Component
import java.util.concurrent.CompletableFuture

class EnchantableItemArgument : ArgumentType<ItemInput> {
    private val vanilla = ItemArgument.item()

    override fun parse(reader: StringReader): ItemInput = parse(reader, CommandBox.grabParseContext())

    override fun <S> parse(reader: StringReader, source: S): ItemInput {
        val context =
            source as? SuggestionContext
                ?: throw UnsupportedOperationException("Unsupported command source: $source")

        val start = reader.cursor
        val item = ItemArgument.INSTANCE.parse(reader, context)
        val enchantingTable = EnchantingTable.of(context.holderLookups())

        if (!enchantingTable.isEnchantable(item.toStack())) {
            reader.cursor = start

            throw NOT_ENCHANTABLE.createWithContext(reader, item.item().unwrapKey().orElseThrow().identifier())
        }

        return item
    }

    override fun <S : Any> listSuggestions(
        context: CommandContext<S>,
        builder: SuggestionsBuilder
    ): CompletableFuture<Suggestions> {
        if ('[' in builder.remaining)
            return vanilla.listSuggestions(context, builder)

        val suggestionContext = context.source as? SuggestionContext ?: return builder.buildFuture()
        val enchantingTable = EnchantingTable.of(suggestionContext.holderLookups())

        for (holder in enchantingTable.enchantableItems) {
            val identifier = holder.key().identifier()

            if (idMatches(identifier, builder.remaining))
                builder.suggest(identifier.toString())
        }

        return builder.buildFuture()
    }

    private companion object {
        val NOT_ENCHANTABLE = DynamicCommandExceptionType { item ->
            Component.translatable(
                "commands.enchk.subcommand.enchant.isNotEnchantable",
                item
            )
        }
    }
}
