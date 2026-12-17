package io.github.catuhana.enchk.commands.enchk.enchant

import com.mojang.brigadier.StringReader
import com.mojang.brigadier.exceptions.CommandSyntaxException
import com.mojang.brigadier.exceptions.Dynamic2CommandExceptionType
import com.mojang.brigadier.exceptions.DynamicCommandExceptionType
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType
import com.mojang.brigadier.suggestion.Suggestions
import com.mojang.brigadier.suggestion.SuggestionsBuilder
import io.github.catuhana.enchk.util.keyOrThrow
import io.github.catuhana.enchk.util.suggestResources
import io.github.catuhana.enchk.util.suggestStrings
import net.minecraft.commands.arguments.ResourceArgument
import net.minecraft.core.Holder
import net.minecraft.core.registries.Registries
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.resources.ResourceKey
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.enchantment.Enchantment
import java.util.concurrent.CompletableFuture

internal abstract class FilterParser<T : EnchantmentFilters>(
    protected val reader: StringReader,
    private val enchantingTable: EnchantingTable,
    protected val stack: ItemStack?
) {
    private var suggestStart = reader.cursor
    private var suggest: SuggestionsBuilder.() -> Unit = {}

    abstract fun parse(): T

    fun suggestions(builder: SuggestionsBuilder): CompletableFuture<Suggestions> {
        // Could use `runCatching` here, but it would ignore all errors.
        try {
            parse()
        } catch (_: CommandSyntaxException) {
        }

        return builder.createOffset(suggestStart).apply(suggest).buildFuture()
    }

    protected fun readEnchantment(): Holder<Enchantment> {
        val start = reader.cursor

        val identifier = Identifier.read(reader)
        val key = ResourceKey.create(Registries.ENCHANTMENT, identifier)
        val enchantment = enchantingTable.getEnchantment(key).orElseThrow {
            reader.cursor = start
            ResourceArgument.ERROR_UNKNOWN_RESOURCE.createWithContext(
                reader,
                identifier,
                Registries.ENCHANTMENT.identifier()
            )
        }

        if (!enchantingTable.isTableEnchantment(enchantment)) {
            reader.cursor = start
            throw NOT_IN_TABLE.createWithContext(reader, enchantment.keyOrThrow().identifier())
        }

        return enchantment
    }

    protected fun readLevel(enchantment: Holder<Enchantment>): Int {
        val start = reader.cursor

        val level = reader.readInt()
        val definition = enchantment.value()

        if (level !in definition.minLevel..definition.maxLevel) {
            reader.cursor = start

            throw BAD_LEVEL.createWithContext(reader, level)
        }

        return level
    }

    protected fun levelsFor(enchantment: Holder<Enchantment>): Set<Int> {
        val definition = enchantment.value()

        return if (stack != null)
            enchantingTable.obtainableLevels(enchantment, stack)
        else
            (definition.minLevel..definition.maxLevel).toSet()
    }

    protected fun space() {
        reader.expect(' ')
        reader.skipWhitespace()
    }

    protected fun hasNext(next: SuggestionsBuilder.() -> Unit): Boolean {
        if (!reader.canRead())
            return false

        space()
        expect(next)

        return reader.canRead()
    }

    protected fun expect(suggester: SuggestionsBuilder.() -> Unit) {
        suggestStart = reader.cursor
        suggest = suggester
    }

    protected fun SuggestionsBuilder.suggestEnchantments(predicate: (Holder.Reference<Enchantment>) -> Boolean) {
        val identifiers = enchantingTable.enchantments
            .asSequence()
            .filter { stack == null || enchantingTable.canApply(it, stack) }
            .filter(predicate)
            .map { it.key().identifier() }
            .asIterable()

        suggestResources(identifiers)
    }

    protected companion object {
        val BAD_LEVEL = DynamicCommandExceptionType { level ->
            Component.translatable("enchk.commands.subcommand.enchant.badLevel", level)
        }
        val CONFLICTING_CLAUSES = SimpleCommandExceptionType(
            Component.translatable("enchk.commands.subcommand.enchant.conflictingClauses")
        )
        val DUPLICATE_ENCHANTMENT = SimpleCommandExceptionType(
            Component.translatable("enchk.commands.subcommand.enchant.duplicateEnchantment")
        )
        val INCOMPATIBLE_ENCHANTMENTS = Dynamic2CommandExceptionType { enchantment, existing ->
            Component.translatable("enchk.commands.subcommand.enchant.incompatibleEnchantments", enchantment, existing)
        }
        val NOT_IN_TABLE = DynamicCommandExceptionType { enchantment ->
            Component.translatable("enchk.commands.subcommand.enchant.notInTable", enchantment)
        }
        val UNKNOWN_KEYWORD = DynamicCommandExceptionType { keyword ->
            Component.translatable("enchk.commands.subcommand.enchant.unknownKeyword", keyword)
        }
    }
}

internal class ExactEnchantmentsParser(
    reader: StringReader,
    enchantingTable: EnchantingTable,
    stack: ItemStack?
) : FilterParser<EnchantmentFilters.Exact>(reader, enchantingTable, stack) {
    override fun parse(): EnchantmentFilters.Exact {
        val wanted = LinkedHashMap<Holder<Enchantment>, Int>()

        do {
            expect { suggestEnchantments { wanted.canAdd(it) } }

            val start = reader.cursor

            val enchantment = readEnchantment()
            val key = enchantment.keyOrThrow()

            if (wanted.keys.any { it.keyOrThrow() == key }) {
                reader.cursor = start

                throw DUPLICATE_ENCHANTMENT.createWithContext(reader)
            }

            wanted.keys.firstOrNull { !Enchantment.areCompatible(it, enchantment) }?.let { existing ->
                reader.cursor = start

                throw INCOMPATIBLE_ENCHANTMENTS.createWithContext(
                    reader,
                    key.identifier(),
                    existing.keyOrThrow().identifier()
                )
            }

            space()
            expect { suggestStrings(levelsFor(enchantment).map(Int::toString)) }

            wanted[enchantment] = readLevel(enchantment)
        } while (hasNext { suggestEnchantments { wanted.canAdd(it) } })

        return EnchantmentFilters.Exact(wanted)
    }

    private fun Map<Holder<Enchantment>, Int>.canAdd(candidate: Holder.Reference<Enchantment>): Boolean =
        keys.none { it.keyOrThrow() == candidate.key() || !Enchantment.areCompatible(it, candidate) }
}

internal class EnchantmentClausesParser(
    reader: StringReader,
    enchantingTable: EnchantingTable,
    stack: ItemStack?
) : FilterParser<EnchantmentFilters.Clauses>(reader, enchantingTable, stack) {
    override fun parse(): EnchantmentFilters.Clauses {
        val clauses = mutableListOf<EnchantmentClause>()

        do {
            expect { suggestStrings(CLAUSE_KEYWORDS) }

            val negated = readKeyword() == WITHOUT

            space()
            expect { suggestEnchantments { clauses.canSuggest(it, negated) } }

            val enchantmentStart = reader.cursor

            val enchantment = readEnchantment()
            val key = enchantment.keyOrThrow()

            if (!negated) {
                if (clauses.any { !it.negated && it.key == key }) {
                    reader.cursor = enchantmentStart

                    throw DUPLICATE_ENCHANTMENT.createWithContext(reader)
                }

                clauses.firstOrNull { (val existingEnchantment = enchantment, val existingNegated = negated) ->
                    !existingNegated && !Enchantment.areCompatible(existingEnchantment, enchantment)
                }?.let { existing ->
                    reader.cursor = enchantmentStart

                    throw INCOMPATIBLE_ENCHANTMENTS.createWithContext(
                        reader,
                        key.identifier(),
                        existing.key.identifier()
                    )
                }
            }

            if (clauses.hasNoValidLevel(enchantment, negated)) {
                reader.cursor = enchantmentStart

                throw CONFLICTING_CLAUSES.createWithContext(reader)
            }

            space()
            expect { suggestStrings(clauses.allowedLevelOptions(enchantment, negated)) }

            val levelStart = reader.cursor
            val level = if (acceptWildcard())
                EnchantmentLevel.Wildcard
            else
                EnchantmentLevel.Fixed(readLevel(enchantment))

            val clause = EnchantmentClause(enchantment, level, negated)
            if (clauses.any { it.conflictsWith(clause) }) {
                reader.cursor = levelStart

                throw CONFLICTING_CLAUSES.createWithContext(reader)
            }

            clauses += clause
        } while (hasNext { suggestStrings(CLAUSE_KEYWORDS) })

        return EnchantmentFilters.Clauses(clauses)
    }

    private fun readKeyword(): String {
        val start = reader.cursor

        val keyword = reader.readUnquotedString()

        if (keyword !in CLAUSE_KEYWORDS) {
            reader.cursor = start

            throw UNKNOWN_KEYWORD.createWithContext(reader, keyword)
        }

        return keyword
    }

    private fun acceptWildcard(): Boolean =
        (reader.canRead() && reader.peek() == '*').also { if (it) reader.skip() }

    private fun List<EnchantmentClause>.canSuggest(
        candidate: Holder.Reference<Enchantment>,
        negated: Boolean
    ): Boolean {
        if (any { !it.negated && it.key != candidate.key() && !Enchantment.areCompatible(it.enchantment, candidate) })
            return false

        return allowedLevelOptions(candidate, negated).isNotEmpty()
    }

    private fun List<EnchantmentClause>.hasNoValidLevel(
        enchantment: Holder<Enchantment>,
        negated: Boolean
    ): Boolean {
        val wildcardClause = EnchantmentClause(enchantment, EnchantmentLevel.Wildcard, negated)
        if (none { it.conflictsWith(wildcardClause) })
            return false

        val definition = enchantment.value()
        return (definition.minLevel..definition.maxLevel).all { level ->
            val fixedClause = EnchantmentClause(enchantment, EnchantmentLevel.Fixed(level), negated)
            any { it.conflictsWith(fixedClause) }
        }
    }

    private fun List<EnchantmentClause>.allowedLevelOptions(
        enchantment: Holder<Enchantment>,
        negated: Boolean
    ): List<String> = buildList {
        for (level in levelsFor(enchantment)) {
            val candidate = EnchantmentClause(enchantment, EnchantmentLevel.Fixed(level), negated)
            if (this@allowedLevelOptions.none { it.conflictsWith(candidate) })
                add(level.toString())
        }

        val wildcard = EnchantmentClause(enchantment, EnchantmentLevel.Wildcard, negated)
        if (this@allowedLevelOptions.none { it.conflictsWith(wildcard) })
            add("*")
    }

    private companion object {
        const val WITH = "with"
        const val WITHOUT = "without"

        val CLAUSE_KEYWORDS = listOf(WITH, WITHOUT)
    }
}
