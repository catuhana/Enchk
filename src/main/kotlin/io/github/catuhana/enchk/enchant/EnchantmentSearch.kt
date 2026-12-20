package io.github.catuhana.enchk.enchant

import io.github.catuhana.enchk.commands.enchk.enchant.EnchantmentFilters
import io.github.catuhana.enchk.commands.enchk.enchant.EnchantmentLevel
import io.github.catuhana.enchk.rng.PlayerRng
import io.github.catuhana.enchk.util.keyOrThrow
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap
import kotlinx.coroutines.*
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.core.BlockPos
import net.minecraft.core.Holder
import net.minecraft.core.Registry
import net.minecraft.core.component.DataComponents
import net.minecraft.network.chat.Component
import net.minecraft.tags.EnchantmentTags
import net.minecraft.util.RandomSource
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.enchantment.Enchantment
import net.minecraft.world.item.enchantment.EnchantmentHelper
import net.minecraft.world.item.enchantment.EnchantmentInstance
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.EnchantingTableBlock
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class ManipulateResult(
    val itemThrows: Int,
    val bookshelves: Int,
    val slot: Int,
    val enchantments: List<EnchantmentInstance>
) {
    companion object {
        const val NO_DUMMY: Int = -1
    }
}

object EnchantmentSearch {
    const val SLOT_COUNT = 3

    private const val MAX_BOOKSHELVES = 15
    private const val MIN_BOOKSHELVES = 0
    private const val MIN_LEVEL = 1
    private const val MAX_LEVEL = 30
    private const val MAX_ITEM_THROWS = 64 * 512
    private const val SEARCH_CHUNK_SIZE = 64

    fun canApply(enchantment: Holder<Enchantment>, stack: ItemStack): Boolean =
        stack.`is`(Items.BOOK) || enchantment.value().isPrimaryItem(stack)

    fun applicableEnchantments(
        enchantmentRegistry: Registry<Enchantment>,
        stack: ItemStack
    ): List<Holder<Enchantment>> {
        val isBook = stack.`is`(Items.BOOK)
        val tag = enchantmentRegistry.getTagOrEmpty(EnchantmentTags.IN_ENCHANTING_TABLE)

        return tag.filter { isBook || it.value().isPrimaryItem(stack) }
    }

    fun maxModifiedLevel(stack: ItemStack): Int? {
        val enchantability = stack.get(DataComponents.ENCHANTABLE)?.value() ?: return null
        val basePowerMax = MAX_LEVEL + 1 + 2 * (enchantability / 4)

        return (basePowerMax + basePowerMax * 0.15f).roundToInt()
    }

    fun highestLevelAtPower(enchantment: Enchantment, power: Int): Int? =
        (enchantment.maxLevel downTo enchantment.minLevel).firstOrNull { level ->
            power in enchantment.getMinCost(level)..enchantment.getMaxCost(level)
        }

    fun bookshelvesMatch(actual: Int, expected: Int): Boolean =
        actual == expected || (actual > MAX_BOOKSHELVES && expected == MAX_BOOKSHELVES)

    fun countBookshelves(level: Level, tablePosition: BlockPos): Int {
        var count = 0

        for (offset in EnchantingTableBlock.BOOKSHELF_OFFSETS) {
            if (EnchantingTableBlock.isValidBookShelf(level, tablePosition, offset)) {
                count++
            }
        }

        return count
    }

    fun getEnchantmentList(
        applicableEnchantments: List<Holder<Enchantment>>,
        random: RandomSource,
        xpSeed: Int,
        stack: ItemStack,
        slot: Int,
        level: Int
    ): List<EnchantmentInstance> {
        random.setSeed((xpSeed + slot).toLong())
        val enchantments = EnchantmentHelper.selectEnchantment(
            random,
            stack,
            level,
            applicableEnchantments.stream()
        )

        if (stack.`is`(Items.BOOK) && enchantments.size > 1) {
            enchantments.removeAt(random.nextInt(enchantments.size))
        }

        return enchantments
    }

    fun sortIntoTooltipOrder(
        enchantmentRegistry: Registry<Enchantment>,
        enchantments: MutableList<EnchantmentInstance>
    ) {
        val tooltipOrder = enchantmentRegistry.getTagOrEmpty(EnchantmentTags.TOOLTIP_ORDER)
        val indexMap = Object2IntOpenHashMap<Holder<Enchantment>>()
        var index = 0

        for (enchantment in tooltipOrder) {
            indexMap.put(enchantment, index++)
        }

        enchantments.sortBy { indexMap.getInt(it.enchantment()) }
    }

    fun formatEnchantment(enchantmentInstance: EnchantmentInstance): Component {
        val base = Enchantment.getFullname(enchantmentInstance.enchantment(), enchantmentInstance.level)

        return if (enchantmentInstance.enchantment().`is`(EnchantmentTags.CURSE)) {
            base
        } else {
            base.copy().withStyle(ChatFormatting.WHITE)
        }
    }

    suspend fun search(
        stack: ItemStack,
        filters: EnchantmentFilters,
        playerSeed: Long?,
        crackedXpSeed: Int?,
        enchantmentRegistry: Registry<Enchantment>
    ): ManipulateResult? = withContext(Dispatchers.Default) {
        val startThrow = if (crackedXpSeed != null) ManipulateResult.NO_DUMMY else 0
        val endThrow = if (playerSeed != null) MAX_ITEM_THROWS else 0

        if (startThrow >= endThrow) return@withContext null

        val applicableEnchantments = applicableEnchantments(enchantmentRegistry, stack)
        val allowedLevelsMask = computeAllowedLevelsMask(stack, filters, applicableEnchantments)

        if (allowedLevelsMask == 0) return@withContext null

        val reservedCores = if (Minecraft.getInstance().hasSingleplayerServer()) 2 else 1
        val workerCount = max(1, Runtime.getRuntime().availableProcessors() - reservedCores)

        val nextChunk = AtomicInteger(startThrow)
        val bestResult = AtomicReference<ManipulateResult?>(null)

        coroutineScope {
            repeat(workerCount) {
                launch {
                    val workerStack = stack.copy()
                    val random = RandomSource.createThreadLocalInstance()
                    val enchantLevels = IntArray(SLOT_COUNT)
                    val seenLevels = IntArray(SLOT_COUNT)

                    while (true) {
                        ensureActive()

                        val chunkStart = nextChunk.getAndAdd(SEARCH_CHUNK_SIZE)
                        val currentBest = bestResult.get()

                        if (chunkStart >= endThrow || (currentBest != null && chunkStart >= currentBest.itemThrows)) {
                            break
                        }

                        val chunkEnd = min(chunkStart + SEARCH_CHUNK_SIZE, endThrow)

                        var currentPlayerSeed = if (playerSeed != null) {
                            PlayerRng.advanceSeed(playerSeed, max(chunkStart, 0) * 4L)
                        } else {
                            0L
                        }

                        for (throwCount in chunkStart until chunkEnd) {
                            val bestNow = bestResult.get()
                            if (bestNow != null && throwCount >= bestNow.itemThrows) break

                            ensureActive()

                            val xpSeed = if (throwCount == ManipulateResult.NO_DUMMY) {
                                crackedXpSeed ?: continue
                            } else {
                                val nextXpSeed = PlayerRng.peekNextInt(currentPlayerSeed)

                                currentPlayerSeed = PlayerRng.advanceSeed(currentPlayerSeed, 4L)

                                nextXpSeed
                            }

                            val match = evaluateXpSeed(
                                throwCount,
                                xpSeed,
                                workerStack,
                                filters,
                                applicableEnchantments,
                                allowedLevelsMask,
                                random,
                                enchantLevels,
                                seenLevels
                            )
                            if (match != null) {
                                bestResult.updateAndGet { previous ->
                                    if (previous == null || match.itemThrows < previous.itemThrows) match else previous
                                }

                                break
                            }
                        }
                    }
                }
            }
        }

        bestResult.get()
    }

    private fun evaluateXpSeed(
        itemThrows: Int,
        xpSeed: Int,
        stack: ItemStack,
        filters: EnchantmentFilters,
        applicableEnchantments: List<Holder<Enchantment>>,
        allowedLevelsMask: Int,
        random: RandomSource,
        enchantLevels: IntArray,
        seenLevels: IntArray
    ): ManipulateResult? {
        seenLevels.fill(0)

        for (bookshelves in MAX_BOOKSHELVES downTo MIN_BOOKSHELVES) {
            random.setSeed(xpSeed.toLong())

            for (slot in 0 until SLOT_COUNT) {
                var level = EnchantmentHelper.getEnchantmentCost(random, slot, bookshelves, stack)

                if (level < slot + 1) {
                    level = 0
                }

                enchantLevels[slot] = level
            }

            for (slot in 0 until SLOT_COUNT) {
                val level = enchantLevels[slot]

                if (level !in MIN_LEVEL..MAX_LEVEL) continue

                val levelBit = 1 shl level
                if ((allowedLevelsMask and levelBit) == 0) continue
                if ((seenLevels[slot] and levelBit) != 0) continue

                seenLevels[slot] = seenLevels[slot] or levelBit

                val enchantments = getEnchantmentList(applicableEnchantments, random, xpSeed, stack, slot, level)
                if (filters.test(enchantments)) {
                    return ManipulateResult(itemThrows, bookshelves, slot, enchantments)
                }
            }
        }

        return null
    }

    private fun computeAllowedLevelsMask(
        stack: ItemStack,
        filters: EnchantmentFilters,
        applicableEnchantments: List<Holder<Enchantment>>
    ): Int {
        val enchantable = stack.get(DataComponents.ENCHANTABLE) ?: return 0
        val required = when (filters) {
            is EnchantmentFilters.Exact -> filters.wanted.entries.map { [holder, level] ->
                holder to EnchantmentLevel.Fixed(level)
            }

            is EnchantmentFilters.Clauses -> filters.enchantmentClauses
                .filter { !it.negated }
                .map { (val enchantment, val level) -> enchantment to level }
        }

        if (required.isEmpty()) {
            return (MIN_LEVEL..MAX_LEVEL).fold(0) { mask, level -> mask or (1 shl level) }
        }

        val applicableKeys = applicableEnchantments.mapTo(HashSet(applicableEnchantments.size)) { it.keyOrThrow() }
        if (required.any { [holder, _] -> holder.keyOrThrow() !in applicableKeys }) {
            return 0
        }

        val bonusHalf = enchantable.value() / 4
        var mask = 0

        for (level in MIN_LEVEL..MAX_LEVEL) {
            val basePowerMin = level + 1
            val basePowerMax = level + 1 + 2 * bonusHalf
            val minPower = max(1, (basePowerMin + basePowerMin * -0.15f).roundToInt())
            val maxPower = max(1, (basePowerMax + basePowerMax * 0.15f).roundToInt())

            val possible = (minPower..maxPower).any { power ->
                required.all { [holder, expectedLevel] ->
                    val producedLevel = highestLevelAtPower(holder.value(), power) ?: return@all false

                    expectedLevel.matches(producedLevel)
                }
            }

            if (possible) {
                mask = mask or (1 shl level)
            }
        }

        return mask
    }
}
