package io.github.catuhana.enchk.util

import com.mojang.brigadier.suggestion.Suggestions
import com.mojang.brigadier.suggestion.SuggestionsBuilder
import net.minecraft.commands.arguments.item.ItemInput
import net.minecraft.commands.suggestions.SuggestionContext
import net.minecraft.core.Holder
import net.minecraft.resources.Identifier
import net.minecraft.resources.ResourceKey
import net.minecraft.world.item.ItemStack
import java.util.concurrent.CompletableFuture

internal fun <T : Any> Holder<T>.keyOrThrow(): ResourceKey<T> = unwrapKey().orElseThrow()

internal fun ItemInput.toStack(): ItemStack = ItemStack(item(), 1, components())

internal fun SuggestionsBuilder.suggestResources(identifiers: Iterable<Identifier>): CompletableFuture<Suggestions> =
    SuggestionContext.suggestResource(identifiers, this)

internal fun SuggestionsBuilder.suggestStrings(options: Iterable<String>): CompletableFuture<Suggestions> =
    SuggestionContext.suggest(options, this)
