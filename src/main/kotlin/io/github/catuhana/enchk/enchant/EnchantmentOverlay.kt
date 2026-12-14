package io.github.catuhana.enchk.enchant

import io.github.catuhana.enchk.rng.PlayerCrackState
import io.github.catuhana.enchk.rng.PlayerRng
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.registries.Registries
import net.minecraft.network.chat.CommonComponents
import net.minecraft.network.chat.Component
import net.minecraft.world.inventory.EnchantmentMenu

object EnchantmentOverlay {
    private const val PANEL_WIDTH: Int = 147
    private const val PANEL_HEIGHT: Int = 166
    private const val PANEL_GAP: Int = 4
    private const val MIN_SCREEN_WIDTH: Int = 379
    private const val BOX_WIDTH: Int = PANEL_WIDTH - 14
    private const val ROW_WIDTH: Int = BOX_WIDTH - 8
    const val TOGGLE_WIDTH: Int = 20
    const val TOGGLE_HEIGHT: Int = 18
    const val CHECK_BUTTON_WIDTH: Int = BOX_WIDTH
    const val CHECK_BUTTON_HEIGHT: Int = 18

    private const val PANEL_BG: Int = 0xFFC6C6C6.toInt()
    private const val PANEL_BORDER: Int = 0xFF000000.toInt()
    private const val PANEL_HIGHLIGHT: Int = 0xFFFFFFFF.toInt()
    private const val PANEL_SHADOW: Int = 0xFF555555.toInt()
    private const val PANEL_TITLE_COLOUR: Int = 0xFF404040.toInt()
    private const val RECESSED_BG: Int = 0xFF3B3B3B.toInt()
    private const val RECESSED_SHADOW: Int = 0xFF1E1E1E.toInt()
    private const val TEXT_WHITE: Int = 0xFFFFFFFF.toInt()

    @JvmStatic
    var isPanelOpen: Boolean = false
        private set

    @JvmStatic
    fun togglePanel(): Boolean {
        isPanelOpen = !isPanelOpen
        return isPanelOpen
    }

    @JvmStatic
    fun canShowPanel(screenWidth: Int): Boolean =
        isPanelOpen && screenWidth >= MIN_SCREEN_WIDTH

    @JvmStatic
    fun computeTableLeftPos(screenWidth: Int, imageWidth: Int): Int =
        if (canShowPanel(screenWidth)) {
            177 + (screenWidth - imageWidth - 200) / 2
        } else {
            (screenWidth - imageWidth) / 2
        }

    @JvmStatic
    fun panelLeft(tableLeftPos: Int): Int =
        tableLeftPos - PANEL_WIDTH - PANEL_GAP

    @JvmStatic
    fun toggleButtonX(screenWidth: Int, tableLeftPos: Int): Int =
        if (canShowPanel(screenWidth)) {
            panelLeft(tableLeftPos) - TOGGLE_WIDTH - 2
        } else {
            tableLeftPos - TOGGLE_WIDTH - 2
        }

    @JvmStatic
    fun toggleButtonY(tableTopPos: Int): Int = tableTopPos + 10

    @JvmStatic
    fun toggleTooltip(): Tooltip =
        Tooltip.create(
            Component.translatable(
                if (isPanelOpen) "enchk.panel.toggle.hide" else "enchk.panel.toggle.show"
            )
        )

    @JvmStatic
    fun checkCluesButtonX(tableLeftPos: Int): Int = panelLeft(tableLeftPos) + 7

    @JvmStatic
    fun checkCluesButtonY(tableTopPos: Int): Int = tableTopPos + PANEL_HEIGHT - CHECK_BUTTON_HEIGHT - 7

    @JvmStatic
    fun shouldShowCheckCluesButton(screenWidth: Int): Boolean =
        canShowPanel(screenWidth) && !EnchantmentCracker.isXpSeedCracked()

    @JvmStatic
    fun isPointInsidePanel(
        screenWidth: Int,
        tableLeftPos: Int,
        tableTopPos: Int,
        mouseX: Double,
        mouseY: Double
    ): Boolean {
        val toggleX = toggleButtonX(screenWidth, tableLeftPos)
        val toggleY = toggleButtonY(tableTopPos)
        if (mouseX >= toggleX && mouseX < toggleX + TOGGLE_WIDTH && mouseY >= toggleY && mouseY < toggleY + TOGGLE_HEIGHT) {
            return true
        }
        if (!canShowPanel(screenWidth)) return false
        val left = panelLeft(tableLeftPos)
        return mouseX >= left && mouseX < left + PANEL_WIDTH && mouseY >= tableTopPos && mouseY < tableTopPos + PANEL_HEIGHT
    }

    @JvmStatic
    fun buildSlotTooltip(menu: EnchantmentMenu, slotIndex: Int, player: LocalPlayer?): Tooltip? {
        if (player == null || !EnchantmentCracker.isXpSeedCracked()) return null
        val cost = menu.costs[slotIndex]
        if (cost <= 0) return null

        val predicted = EnchantmentCracker.getEnchantmentsInTable(slotIndex, menu) ?: return null
        if (predicted.isEmpty()) return null

        val registry = player.registryAccess().lookupOrThrow(Registries.ENCHANTMENT)
        EnchantmentCracker.sortIntoTooltipOrder(registry, predicted)

        val lines = mutableListOf<Component>()
        lines.add(Component.translatable("enchk.panel.tooltip.guaranteed").withStyle(ChatFormatting.LIGHT_PURPLE))
        for (ench in predicted) {
            lines.add(EnchantmentCracker.formatEnchantment(ench))
        }

        if (!player.hasInfiniteMaterials()) {
            lines.add(CommonComponents.EMPTY)
            val lapisCost = slotIndex + 1
            if (player.experienceLevel < cost) {
                lines.add(
                    Component.translatable("container.enchant.level.requirement", cost)
                        .withStyle(ChatFormatting.RED)
                )
            } else {
                val lapisKey = if (lapisCost == 1) "container.enchant.lapis.one" else "container.enchant.lapis.many"
                val levelKey = if (lapisCost == 1) "container.enchant.level.one" else "container.enchant.level.many"
                lines.add(
                    Component.translatable(lapisKey, lapisCost)
                        .withStyle(if (menu.goldCount >= lapisCost) ChatFormatting.GRAY else ChatFormatting.RED)
                )
                lines.add(Component.translatable(levelKey, lapisCost).withStyle(ChatFormatting.GRAY))
            }
        }

        return Tooltip.create(CommonComponents.joinLines(lines))
    }

    @JvmStatic
    fun extract(
        graphics: GuiGraphicsExtractor,
        menu: EnchantmentMenu,
        screenWidth: Int,
        tableLeftPos: Int,
        tableTopPos: Int
    ) {
        if (!canShowPanel(screenWidth)) return

        val mc = Minecraft.getInstance()
        val level = mc.level ?: return
        val font = mc.font

        val panelX = panelLeft(tableLeftPos)

        drawVanillaPanel(graphics, panelX, tableTopPos)

        // Header row: vanilla dark-grey title + [?] seed hover badge
        val title = Component.translatable("enchk.panel.title")
        graphics.text(font, title, panelX + 8, tableTopPos + 6, PANEL_TITLE_COLOUR, false)

        val xpState = EnchantmentCracker.xpSeedState
        val helpLabel = Component.literal("[?]")
        val helpW = font.width(helpLabel)
        val helpX = panelX + PANEL_WIDTH - 8 - helpW
        val helpY = tableTopPos + 6
        val mouseX = graphics.mouseX()
        val mouseY = graphics.mouseY()
        val hoveringHelp = mouseX in helpX..(helpX + helpW) && mouseY in helpY..(helpY + font.lineHeight)
        graphics.text(
            font,
            helpLabel,
            helpX,
            helpY,
            if (hoveringHelp) 0xFF7A28A8.toInt() else PANEL_SHADOW,
            false
        )

        if (hoveringHelp) {
            val seedTip = when (xpState) {
                is XpSeedState.Cracked -> Component.translatable(
                    "enchk.panel.seed.cracked",
                    Component.literal("%08X".format(xpState.xpSeed)).withStyle(ChatFormatting.LIGHT_PURPLE)
                ).withStyle(ChatFormatting.GRAY)

                is XpSeedState.Cracking -> Component.translatable(
                    "enchk.panel.seed.narrowing",
                    Component.literal(xpState.candidates.size.toString()).withStyle(ChatFormatting.YELLOW)
                ).withStyle(ChatFormatting.GRAY)

                XpSeedState.Uncracked -> Component.translatable("enchk.panel.seed.uncracked")
                    .withStyle(ChatFormatting.GRAY)
            }
            graphics.setComponentTooltipForNextFrame(font, listOf(seedTip), mouseX, mouseY)
        }

        // Status recessed box
        val boxX = panelX + 7
        val statusY = tableTopPos + 17

        val tablePos = EnchantmentCracker.enchantingTablePos
        val expectedBookshelves = EnchantmentCracker.expectedBookshelves
        val actualBookshelves = tablePos?.let { EnchantmentCracker.getEnchantPower(level, it) }
        val bookshelfMismatchHint: Component? = if (actualBookshelves != null && expectedBookshelves != null) {
            val matches =
                actualBookshelves == expectedBookshelves || (actualBookshelves > 15 && expectedBookshelves == 15)
            when {
                matches -> null
                actualBookshelves < expectedBookshelves -> Component.translatable(
                    "enchk.panel.bookshelves.needMore",
                    expectedBookshelves - actualBookshelves
                ).withStyle(ChatFormatting.RED)

                else -> Component.translatable(
                    "enchk.panel.bookshelves.remove",
                    actualBookshelves - expectedBookshelves
                ).withStyle(ChatFormatting.RED)
            }
        } else {
            null
        }

        val statusRows = 2 + (if (actualBookshelves != null) 1 else 0) + (if (bookshelfMismatchHint != null) 1 else 0)
        val statusH = 6 + statusRows * 10
        drawRecessedBox(graphics, boxX, statusY, statusH)

        var rowY = statusY + 4
        drawStatusRow(
            graphics,
            font,
            boxX + 4,
            rowY,
            Component.translatable("enchk.panel.table").withStyle(ChatFormatting.GRAY),
            formatXpState(xpState)
        )
        rowY += 10

        drawStatusRow(
            graphics,
            font,
            boxX + 4,
            rowY,
            Component.translatable("enchk.panel.player").withStyle(ChatFormatting.GRAY),
            formatPlayerState(PlayerRng.state)
        )
        rowY += 10

        if (actualBookshelves != null) {
            val shelfValue = if (expectedBookshelves == null) {
                Component.literal(actualBookshelves.toString()).withStyle(ChatFormatting.WHITE)
            } else {
                val matches =
                    actualBookshelves == expectedBookshelves || (actualBookshelves > 15 && expectedBookshelves == 15)
                Component.literal("$actualBookshelves / $expectedBookshelves")
                    .withStyle(if (matches) ChatFormatting.GREEN else ChatFormatting.RED)
            }
            drawStatusRow(
                graphics,
                font,
                boxX + 4,
                rowY,
                Component.translatable("enchk.panel.bookshelves").withStyle(ChatFormatting.GRAY),
                shelfValue
            )
            rowY += 10
        }

        if (bookshelfMismatchHint != null) {
            graphics.text(font, bookshelfMismatchHint, boxX + 4, rowY, TEXT_WHITE, true)
        }

        // Predictions / Clues recessed box
        val predY = statusY + statusH + 4
        val bottomReserve = if (shouldShowCheckCluesButton(screenWidth)) CHECK_BUTTON_HEIGHT + 11 else 7
        val predH = (tableTopPos + PANEL_HEIGHT - bottomReserve) - predY
        if (predH < 20) return

        drawRecessedBox(graphics, boxX, predY, predH)

        graphics.enableScissor(boxX + 2, predY + 2, boxX + BOX_WIDTH - 2, predY + predH - 2)
        try {
            val innerX = boxX + 4
            var textY = predY + 4

            val heading = Component.translatable(
                if (xpState is XpSeedState.Cracked) "enchk.panel.predicted" else "enchk.panel.clues"
            ).withStyle(ChatFormatting.LIGHT_PURPLE)
            graphics.text(font, heading, innerX, textY, TEXT_WHITE, true)
            textY += 11

            val enchantmentRegistry = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT)
            val slotEntries = (0 until 3).mapNotNull { slot ->
                val list = EnchantmentCracker.getEnchantmentsInTable(slot, menu)
                if (list.isNullOrEmpty()) null else slot to list
            }

            if (slotEntries.isEmpty()) {
                val emptyLines = font.split(
                    Component.translatable("enchk.panel.empty").withStyle(ChatFormatting.GRAY),
                    ROW_WIDTH
                )
                for (line in emptyLines) {
                    graphics.text(font, line, innerX, textY, TEXT_WHITE, true)
                    textY += 10
                }
            } else {
                val targetSlot = EnchantmentCracker.expectedSlot
                for ([slot, list] in slotEntries) {
                    EnchantmentCracker.sortIntoTooltipOrder(enchantmentRegistry, list)
                    val isTarget = slot == targetSlot && xpState is XpSeedState.Cracked
                    val slotHeader = Component.translatable("enchk.panel.slot", slot + 1)
                        .let {
                            if (isTarget) {
                                it.append(" *").withStyle(ChatFormatting.GREEN, ChatFormatting.BOLD)
                            } else {
                                it.withStyle(ChatFormatting.GRAY)
                            }
                        }
                    graphics.text(font, slotHeader, innerX, textY, TEXT_WHITE, true)
                    textY += 9

                    for (ench in list) {
                        val enchLine = EnchantmentCracker.formatEnchantment(ench)
                        graphics.text(font, enchLine, innerX + 6, textY, TEXT_WHITE, true)
                        textY += 9
                    }
                    textY += 2
                }
            }
        } finally {
            graphics.disableScissor()
        }
    }

    private fun formatXpState(state: XpSeedState): Component = when (state) {
        is XpSeedState.Cracked -> Component.translatable(state.translationKey).withStyle(ChatFormatting.GREEN)
        is XpSeedState.Cracking -> Component.translatable(state.translationKey, state.candidates.size)
            .withStyle(ChatFormatting.YELLOW)

        XpSeedState.Uncracked -> Component.translatable(state.translationKey).withStyle(ChatFormatting.GRAY)
    }

    private fun formatPlayerState(state: PlayerCrackState): Component = when (state) {
        is PlayerCrackState.Cracked -> Component.translatable(state.translationKey).withStyle(ChatFormatting.GREEN)
        PlayerCrackState.Cracking -> Component.translatable(state.translationKey).withStyle(ChatFormatting.YELLOW)
        PlayerCrackState.EnchCracking1,
        is PlayerCrackState.HalfCracked,
        is PlayerCrackState.EnchCracking2 -> Component.translatable(state.translationKey)
            .withStyle(ChatFormatting.AQUA)

        PlayerCrackState.Uncracked -> Component.translatable(state.translationKey).withStyle(ChatFormatting.GRAY)
    }

    private fun drawStatusRow(
        graphics: GuiGraphicsExtractor,
        font: Font,
        x: Int,
        y: Int,
        label: Component,
        value: Component
    ) {
        graphics.text(font, label, x, y, TEXT_WHITE, true)
        val valueW = font.width(value)
        graphics.text(font, value, x + ROW_WIDTH - valueW, y, TEXT_WHITE, true)
    }

    private fun drawVanillaPanel(graphics: GuiGraphicsExtractor, x: Int, y: Int) {
        val w = PANEL_WIDTH
        val h = PANEL_HEIGHT
        // Main bevelled interior
        graphics.fill(x + 1, y + 1, x + w - 1, y + h - 1, PANEL_BG)

        // Top & left 2px white highlight
        graphics.fill(x + 2, y + 1, x + w - 2, y + 3, PANEL_HIGHLIGHT)
        graphics.fill(x + 1, y + 2, x + 3, y + h - 2, PANEL_HIGHLIGHT)

        // Bottom & right 2px dark shadow
        graphics.fill(x + 2, y + h - 3, x + w - 2, y + h - 1, PANEL_SHADOW)
        graphics.fill(x + w - 3, y + 2, x + w - 1, y + h - 2, PANEL_SHADOW)

        // Bevel transition corner pixels
        graphics.fill(x + w - 3, y + 1, x + w - 1, y + 3, PANEL_BG)
        graphics.fill(x + 1, y + h - 3, x + 3, y + h - 1, PANEL_BG)

        // Rounded 1px black outer border
        graphics.fill(x + 2, y, x + w - 2, y + 1, PANEL_BORDER)
        graphics.fill(x + 2, y + h - 1, x + w - 2, y + h, PANEL_BORDER)
        graphics.fill(x, y + 2, x + 1, y + h - 2, PANEL_BORDER)
        graphics.fill(x + w - 1, y + 2, x + w, y + h - 2, PANEL_BORDER)

        // Inner corner pixels of rounded border
        graphics.fill(x + 1, y + 1, x + 2, y + 2, PANEL_BORDER)
        graphics.fill(x + w - 2, y + 1, x + w - 1, y + 2, PANEL_BORDER)
        graphics.fill(x + 1, y + h - 2, x + 2, y + h - 1, PANEL_BORDER)
        graphics.fill(x + w - 2, y + h - 2, x + w - 1, y + h - 1, PANEL_BORDER)
    }

    private fun drawRecessedBox(graphics: GuiGraphicsExtractor, x: Int, y: Int, h: Int) {
        graphics.fill(x, y, x + BOX_WIDTH, y + h, RECESSED_BG)
        graphics.fill(x, y, x + BOX_WIDTH, y + 1, RECESSED_SHADOW)
        graphics.fill(x, y, x + 1, y + h, RECESSED_SHADOW)
        graphics.fill(x + 1, y + h - 1, x + BOX_WIDTH, y + h, PANEL_HIGHLIGHT)
        graphics.fill(x + BOX_WIDTH - 1, y + 1, x + BOX_WIDTH, y + h, PANEL_HIGHLIGHT)
    }
}
