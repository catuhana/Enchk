package io.github.catuhana.enchk.enchant

import io.github.catuhana.enchk.rng.PlayerRng
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.core.registries.Registries
import net.minecraft.network.chat.Component
import net.minecraft.util.CommonColors
import net.minecraft.world.inventory.EnchantmentMenu
import net.minecraft.world.item.enchantment.Enchantment

object EnchantmentOverlay {
    @JvmStatic
    fun extract(graphics: GuiGraphicsExtractor, menu: EnchantmentMenu) {
        val mc = Minecraft.getInstance()
        val level = mc.level ?: return

        val xpState = EnchantmentCracker.xpSeedState
        val playerState = PlayerRng.state

        val lines = buildList {
            add(Component.translatable("enchk.enchant.state", Component.translatable(xpState.translationKey)))
            add(Component.translatable("enchk.rng.state", Component.translatable(playerState.translationKey)))
            add(Component.empty())

            when (xpState) {
                is XpSeedState.Cracked -> {
                    add(Component.translatable("enchk.enchant.xpSeed.one", "%08X".format(xpState.xpSeed)))
                }

                is XpSeedState.Cracking -> {
                    add(Component.translatable("enchk.enchant.xpSeed.many", xpState.candidates.size))
                }

                XpSeedState.Uncracked -> Unit
            }

            add(Component.empty())

            val tablePos = EnchantmentCracker.enchantingTablePos
            if (tablePos != null) {
                val actualBookshelves = EnchantmentCracker.getEnchantPower(level, tablePos)
                val expected = EnchantmentCracker.expectedBookshelves
                if (expected == null) {
                    add(Component.translatable("enchk.enchant.bookshelfCount", actualBookshelves))
                } else {
                    val matches = actualBookshelves == expected || (actualBookshelves > 15 && expected == 15)
                    add(Component.translatable("enchk.enchant.bookshelfCount.expected", expected))
                    add(
                        Component.translatable(
                            "enchk.enchant.bookshelfCount.actual",
                            Component.literal(actualBookshelves.toString())
                                .withStyle(if (matches) ChatFormatting.GREEN else ChatFormatting.RED)
                        )
                    )
                    if (!matches) {
                        add(
                            Component.translatable("enchk.enchant.bookshelfCount.incorrect")
                                .withStyle(ChatFormatting.RED)
                        )
                    }
                }
                add(Component.empty())
            }

            add(
                Component.translatable(
                    if (xpState is XpSeedState.Cracked) "enchk.enchant.enchantments" else "enchk.enchant.clues"
                )
            )

            val enchantmentRegistry = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT)
            for (slot in 0 until 3) {
                add(Component.translatable("enchk.enchant.slot", slot + 1))
                val enchs = EnchantmentCracker.getEnchantmentsInTable(slot, menu) ?: continue
                EnchantmentCracker.sortIntoTooltipOrder(enchantmentRegistry, enchs)
                for (ench in enchs) {
                    add(Component.literal("   ").append(Enchantment.getFullname(ench.enchantment(), ench.level)))
                }
            }
        }

        val font = mc.font
        var y = 0
        for (line in lines) {
            graphics.text(font, line, 0, y, CommonColors.WHITE, false)
            y += font.lineHeight
        }
    }
}
