package io.github.catuhana.enchk.enchant

import io.github.catuhana.enchk.rng.PlayerCrackState
import io.github.catuhana.enchk.rng.PlayerRng
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.GuiPipeline
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.screens.recipebook.RecipeBookComponent
import net.minecraft.core.registries.Registries
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.util.CommonColors
import net.minecraft.world.inventory.EnchantmentMenu
import net.minecraft.world.level.Level

object EnchantmentOverlay {
    private const val PANEL_WIDTH: Int = RecipeBookComponent.IMAGE_WIDTH
    private const val PANEL_HEIGHT: Int = RecipeBookComponent.IMAGE_HEIGHT
    private const val PANEL_GAP: Int = 4
    private const val MIN_SCREEN_WIDTH: Int = 379
    private const val PANEL_PADDING: Int = 7
    private const val BOX_BORDER: Int = 3
    private const val BOX_INNER_PADDING: Int = 6
    private const val BOX_WIDTH: Int = PANEL_WIDTH - PANEL_PADDING * 2
    private const val ROW_WIDTH: Int = BOX_WIDTH - BOX_INNER_PADDING * 2
    const val TOGGLE_WIDTH: Int = 20
    const val TOGGLE_HEIGHT: Int = 18
    const val CHECK_BUTTON_WIDTH: Int = BOX_WIDTH
    const val CHECK_BUTTON_HEIGHT: Int = 18

    private val PANEL_SPRITE: Identifier = Identifier.withDefaultNamespace("recipe_book/overlay_recipe")
    private val BOX_SPRITE: Identifier = Identifier.withDefaultNamespace("container/inventory/effect_background")

    @JvmStatic
    var isPanelOpen: Boolean = false
        private set

    @JvmStatic
    fun togglePanel() {
        isPanelOpen = !isPanelOpen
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
    fun checkCluesButtonX(tableLeftPos: Int): Int = panelLeft(tableLeftPos) + PANEL_PADDING

    @JvmStatic
    fun checkCluesButtonY(tableTopPos: Int): Int = tableTopPos + PANEL_HEIGHT - CHECK_BUTTON_HEIGHT - PANEL_PADDING

    @JvmStatic
    fun shouldShowCheckCluesButton(screenWidth: Int): Boolean =
        canShowPanel(screenWidth) && !XpSeedTracker.isXpSeedCracked()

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
    fun extract(
        graphics: GuiGraphicsExtractor,
        menu: EnchantmentMenu,
        screenWidth: Int,
        tableLeftPos: Int,
        tableTopPos: Int
    ) {
        if (!canShowPanel(screenWidth)) return

        val minecraft = Minecraft.getInstance()
        val level = minecraft.level ?: return
        val font = minecraft.font

        val panelX = panelLeft(tableLeftPos)
        val xpState = XpSeedTracker.state

        graphics.blitSprite(GuiPipeline.TEXTURED, PANEL_SPRITE, panelX, tableTopPos, PANEL_WIDTH, PANEL_HEIGHT)

        extractHeader(graphics, font, panelX, tableTopPos, xpState)

        val boxX = panelX + PANEL_PADDING
        val statusY = tableTopPos + 18
        val statusHeight = extractStatusCard(graphics, font, level, boxX, statusY, xpState)

        val predictionsY = statusY + statusHeight + 4
        val bottomReserve = if (shouldShowCheckCluesButton(screenWidth)) CHECK_BUTTON_HEIGHT + 11 else PANEL_PADDING
        val predictionsHeight = (tableTopPos + PANEL_HEIGHT - bottomReserve) - predictionsY

        if (predictionsHeight >= 20) {
            extractPredictionsCard(graphics, font, level, menu, boxX, predictionsY, predictionsHeight, xpState)
        }
    }

    private fun extractHeader(
        graphics: GuiGraphicsExtractor,
        font: Font,
        panelX: Int,
        tableTopPos: Int,
        xpState: XpSeedState
    ) {
        val title = Component.translatable("enchk.panel.title")
        graphics.text(font, title, panelX + 8, tableTopPos + 6, CommonColors.DARK_GRAY, false)

        val helpLabel = Component.literal("[?]")
        val helpWidth = font.width(helpLabel)
        val helpX = panelX + PANEL_WIDTH - 8 - helpWidth + 1
        val helpY = tableTopPos + 6
        val mouseX = graphics.mouseX()
        val mouseY = graphics.mouseY()
        val hoveringHelp = mouseX in helpX..(helpX + helpWidth) && mouseY in helpY..(helpY + font.lineHeight)

        graphics.text(
            font,
            helpLabel,
            helpX,
            helpY,
            if (hoveringHelp) CommonColors.BLACK else CommonColors.DARK_GRAY,
            false
        )

        if (!hoveringHelp) return

        val playerState = PlayerRng.state
        val xpSeedTooltip = when (xpState) {
            is XpSeedState.Cracked -> Component.translatable(
                "enchk.panel.seed.xp.cracked",
                Component.literal("%08X".format(xpState.xpSeed)).withStyle(ChatFormatting.LIGHT_PURPLE)
            ).withStyle(ChatFormatting.GRAY)

            is XpSeedState.Cracking -> Component.translatable(
                "enchk.panel.seed.xp.narrowing",
                Component.literal(xpState.candidates.size.toString()).withStyle(ChatFormatting.YELLOW)
            ).withStyle(ChatFormatting.GRAY)

            XpSeedState.Uncracked -> Component.translatable(
                if (playerState is PlayerCrackState.Cracked) {
                    "enchk.panel.seed.xp.uncrackedWithPlayer"
                } else {
                    "enchk.panel.seed.xp.uncracked"
                }
            ).withStyle(ChatFormatting.GRAY)
        }

        val playerSeedTooltip = when (playerState) {
            is PlayerCrackState.Cracked -> Component.translatable(
                "enchk.panel.seed.player.cracked",
                Component.literal("%012X".format(playerState.seed)).withStyle(ChatFormatting.LIGHT_PURPLE)
            ).withStyle(ChatFormatting.GRAY)

            else -> Component.translatable("enchk.panel.seed.player.uncracked")
                .withStyle(ChatFormatting.GRAY)
        }

        graphics.setComponentTooltipForNextFrame(font, listOf(xpSeedTooltip, playerSeedTooltip), mouseX, mouseY)
    }

    private fun extractStatusCard(
        graphics: GuiGraphicsExtractor,
        font: Font,
        level: Level,
        boxX: Int,
        statusY: Int,
        xpState: XpSeedState
    ): Int {
        val tablePosition = XpSeedTracker.enchantingTablePosition
        val expectedBookshelves = EnchantmentCracker.target?.bookshelves
        val actualBookshelves = tablePosition?.let { EnchantmentSearch.countBookshelves(level, it) }
        val bookshelfMismatchHint = buildBookshelfMismatchHint(actualBookshelves, expectedBookshelves)

        val statusRows = 2 + (if (actualBookshelves != null) 1 else 0) + (if (bookshelfMismatchHint != null) 1 else 0)
        val statusHeight = BOX_INNER_PADDING * 2 + statusRows * 10 - 2
        graphics.blitSprite(GuiPipeline.TEXTURED, BOX_SPRITE, boxX, statusY, BOX_WIDTH, statusHeight)

        val statusInnerX = boxX + BOX_INNER_PADDING
        var rowY = statusY + BOX_INNER_PADDING

        drawStatusRow(
            graphics,
            font,
            statusInnerX,
            rowY,
            Component.translatable("enchk.panel.table").withStyle(ChatFormatting.GRAY),
            formatXpState(xpState)
        )
        rowY += 10

        drawStatusRow(
            graphics,
            font,
            statusInnerX,
            rowY,
            Component.translatable("enchk.panel.player").withStyle(ChatFormatting.GRAY),
            formatPlayerState(PlayerRng.state)
        )
        rowY += 10

        if (actualBookshelves != null) {
            val shelfValue = if (expectedBookshelves == null) {
                Component.literal(actualBookshelves.toString()).withStyle(ChatFormatting.WHITE)
            } else {
                val matches = bookshelvesMatch(actualBookshelves, expectedBookshelves)
                Component.literal("$actualBookshelves / $expectedBookshelves")
                    .withStyle(if (matches) ChatFormatting.GREEN else ChatFormatting.RED)
            }

            drawStatusRow(
                graphics,
                font,
                statusInnerX,
                rowY,
                Component.translatable("enchk.panel.bookshelves").withStyle(ChatFormatting.GRAY),
                shelfValue
            )
            rowY += 10
        }

        if (bookshelfMismatchHint != null) {
            graphics.text(font, bookshelfMismatchHint, statusInnerX, rowY, CommonColors.WHITE, true)
        }

        return statusHeight
    }

    private fun extractPredictionsCard(
        graphics: GuiGraphicsExtractor,
        font: Font,
        level: Level,
        menu: EnchantmentMenu,
        boxX: Int,
        predictionsY: Int,
        predictionsHeight: Int,
        xpState: XpSeedState
    ) {
        graphics.blitSprite(GuiPipeline.TEXTURED, BOX_SPRITE, boxX, predictionsY, BOX_WIDTH, predictionsHeight)

        graphics.enableScissor(
            boxX + BOX_BORDER,
            predictionsY + BOX_BORDER,
            boxX + BOX_WIDTH - BOX_BORDER,
            predictionsY + predictionsHeight - BOX_BORDER
        )
        try {
            val innerX = boxX + BOX_INNER_PADDING
            var textY = predictionsY + BOX_INNER_PADDING

            val heading = Component.translatable(
                if (xpState is XpSeedState.Cracked) "enchk.panel.predicted" else "enchk.panel.clues"
            ).withStyle(ChatFormatting.LIGHT_PURPLE)
            graphics.text(font, heading, innerX, textY, CommonColors.WHITE, true)
            textY += 11

            val enchantmentRegistry = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT)
            val slotEntries = (0 until EnchantmentSearch.SLOT_COUNT).mapNotNull { slot ->
                val enchantments = XpSeedTracker.getEnchantmentsInTable(slot, menu)
                if (enchantments.isNullOrEmpty()) null else slot to enchantments
            }

            if (slotEntries.isEmpty()) {
                val emptyLines = font.split(
                    Component.translatable("enchk.panel.empty").withStyle(ChatFormatting.GRAY),
                    ROW_WIDTH
                )
                for (line in emptyLines) {
                    graphics.text(font, line, innerX, textY, CommonColors.WHITE, true)
                    textY += 10
                }
            } else {
                val targetSlot = EnchantmentCracker.target?.slot
                for ([slot, enchantments] in slotEntries) {
                    EnchantmentSearch.sortIntoTooltipOrder(enchantmentRegistry, enchantments)
                    val isTarget = slot == targetSlot && xpState is XpSeedState.Cracked
                    val slotHeader = Component.translatable("enchk.panel.slot", slot + 1)
                        .let {
                            if (isTarget) {
                                it.append(" *").withStyle(ChatFormatting.GREEN, ChatFormatting.BOLD)
                            } else {
                                it.withStyle(ChatFormatting.GRAY)
                            }
                        }

                    graphics.text(font, slotHeader, innerX, textY, CommonColors.WHITE, true)
                    textY += 9

                    for (enchantment in enchantments) {
                        val enchantmentLine = EnchantmentSearch.formatEnchantment(enchantment)
                        graphics.text(font, enchantmentLine, innerX + 6, textY, CommonColors.WHITE, true)
                        textY += 9
                    }
                    textY += 2
                }
            }
        } finally {
            graphics.disableScissor()
        }
    }

    private fun bookshelvesMatch(actual: Int, expected: Int): Boolean =
        actual == expected || (actual > EnchantmentSearch.MAX_BOOKSHELVES && expected == EnchantmentSearch.MAX_BOOKSHELVES)

    private fun buildBookshelfMismatchHint(actual: Int?, expected: Int?): Component? {
        if (actual == null || expected == null || bookshelvesMatch(actual, expected)) return null

        return if (actual < expected) {
            Component.translatable("enchk.panel.bookshelves.needMore", expected - actual)
                .withStyle(ChatFormatting.RED)
        } else {
            Component.translatable("enchk.panel.bookshelves.remove", actual - expected)
                .withStyle(ChatFormatting.RED)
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
        PlayerCrackState.EnchantmentCracking1,
        is PlayerCrackState.HalfCracked,
        is PlayerCrackState.EnchantmentCracking2 -> Component.translatable(state.translationKey)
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
        graphics.text(font, label, x, y, CommonColors.WHITE, true)
        val valueWidth = font.width(value)
        graphics.text(font, value, x + ROW_WIDTH - valueWidth + 1, y, CommonColors.WHITE, true)
    }
}
