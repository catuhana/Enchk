package io.github.catuhana.enchk.enchant

import com.mojang.blaze3d.platform.cursor.CursorTypes
import io.github.catuhana.enchk.rng.PlayerCrackState
import io.github.catuhana.enchk.rng.PlayerRng
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.GuiPipeline
import net.minecraft.client.gui.components.AbstractScrollArea
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.narration.NarrationElementOutput
import net.minecraft.client.gui.screens.recipebook.RecipeBookComponent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.client.sounds.SoundManager
import net.minecraft.core.registries.Registries
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.util.CommonColors
import net.minecraft.util.FormattedCharSequence
import net.minecraft.world.inventory.EnchantmentMenu
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.Level

object EnchantmentOverlay {
    private const val PANEL_WIDTH: Int = RecipeBookComponent.IMAGE_WIDTH
    private const val PANEL_HEIGHT: Int = RecipeBookComponent.IMAGE_HEIGHT
    private const val PANEL_GAP: Int = 4
    private const val MIN_SCREEN_WIDTH: Int = 379
    private const val PANEL_PADDING: Int = 7
    private const val BOX_BORDER: Int = 3
    private const val BOX_INNER_PADDING: Int = 6
    private const val SCROLLBAR_INSET: Int = BOX_BORDER + 2
    private const val SCROLLBAR_GAP: Int = 2
    private const val SCROLLBAR_TRACK_COLOUR: Int = 0x33000000
    private const val HEADING_HEIGHT: Int = 11
    private const val LINE_HEIGHT: Int = 9
    private const val ROW_STEP: Int = 10
    private const val SECTION_GAP: Int = 2
    private const val ENCHANTMENT_INDENT: Int = 4
    private const val COPIED_FEEDBACK_MILLIS: Long = 1500L
    private const val BOX_WIDTH: Int = PANEL_WIDTH - PANEL_PADDING * 2
    private const val ROW_WIDTH: Int = BOX_WIDTH - BOX_INNER_PADDING * 2
    const val TOGGLE_WIDTH: Int = 20
    const val TOGGLE_HEIGHT: Int = 18
    const val CHECK_BUTTON_WIDTH: Int = BOX_WIDTH
    const val CHECK_BUTTON_HEIGHT: Int = 18

    private val HELP_LABEL: Component = Component.literal("[?]")
    private val PANEL_SPRITE: Identifier = Identifier.withDefaultNamespace("recipe_book/overlay_recipe")
    private val BOX_SPRITE: Identifier = Identifier.withDefaultNamespace("container/inventory/effect_background")
    private val SCROLLBAR_SETTINGS: AbstractScrollArea.ScrollbarSettings = AbstractScrollArea.ScrollbarSettings(
        Identifier.withDefaultNamespace("widget/scroller"),
        null,
        null,
        AbstractScrollArea.SCROLLBAR_WIDTH,
        16,
        LINE_HEIGHT,
        true
    )

    @JvmStatic
    var isPanelOpen: Boolean = false
        private set

    private var lastCopiedAtMillis: Long = 0L

    internal data class SlotSection(val header: Component, val enchantments: List<Component>)

    class PredictionsArea : AbstractScrollArea(
        0,
        0,
        BOX_WIDTH - BOX_INNER_PADDING - SCROLLBAR_INSET,
        0,
        Component.translatable("enchk.panel.predicted"),
        SCROLLBAR_SETTINGS
    ) {
        private data class RenderedLine(val xOffset: Int, val yOffset: Int, val text: FormattedCharSequence)

        private var lines: List<RenderedLine> = emptyList()
        private var totalContentHeight: Int = 0
        private var lastItem: ItemStack = ItemStack.EMPTY

        internal fun update(
            x: Int,
            y: Int,
            width: Int,
            height: Int,
            tableStack: ItemStack,
            banner: Component?,
            sections: List<SlotSection>,
            font: Font
        ) {
            setPosition(x, y)
            setSize(width, height)

            if (!ItemStack.isSameItemSameComponents(lastItem, tableStack)) {
                lastItem = tableStack.copy()
                setScrollAmount(0.0)
            }

            var built = layoutLines(banner, sections, font, width)

            if (built.second > height) {
                val scrollableWrapWidth = (width - scrollbarWidth() - SCROLLBAR_GAP).coerceAtLeast(1)
                built = layoutLines(banner, sections, font, scrollableWrapWidth)
            }

            lines = built.first
            totalContentHeight = built.second
            refreshScrollAmount()
        }

        private fun layoutLines(
            banner: Component?,
            sections: List<SlotSection>,
            font: Font,
            wrapWidth: Int
        ): Pair<List<RenderedLine>, Int> {
            val result = mutableListOf<RenderedLine>()
            var yOffset = 0

            if (banner != null) {
                for (line in font.split(banner, wrapWidth)) {
                    result.add(RenderedLine(0, yOffset, line))
                    yOffset += LINE_HEIGHT
                }
                if (sections.isNotEmpty()) {
                    yOffset += SECTION_GAP
                }
            }

            for ((val header, val enchantments) in sections) {
                result.add(RenderedLine(0, yOffset, header.visualOrderText))
                yOffset += LINE_HEIGHT

                for (enchantmentLine in enchantments) {
                    for (wrapped in font.split(enchantmentLine, (wrapWidth - ENCHANTMENT_INDENT).coerceAtLeast(1))) {
                        result.add(RenderedLine(ENCHANTMENT_INDENT, yOffset, wrapped))
                        yOffset += LINE_HEIGHT
                    }
                }
                yOffset += SECTION_GAP
            }

            return result to yOffset
        }

        override fun contentHeight(): Int = totalContentHeight

        override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean =
            updateScrolling(event)

        override fun playDownSound(soundManager: SoundManager) = Unit

        override fun updateWidgetNarration(output: NarrationElementOutput) = Unit

        override fun extractWidgetRenderState(graphics: GuiGraphicsExtractor) {
            if (!isVisible) return

            val font = Minecraft.getInstance().font
            val scrollOffset = scrollAmount().toInt()
            val clipRight = if (scrollable()) scrollBarX() - SCROLLBAR_GAP else right

            graphics.enableScissor(x, y, clipRight, bottom)
            try {
                for ((val xOffset, val yOffset, val text) in lines) {
                    val drawY = y + yOffset - scrollOffset
                    if (drawY + font.lineHeight < y || drawY > bottom) continue

                    graphics.text(font, text, x + xOffset, drawY, CommonColors.WHITE, true)
                }
            } finally {
                graphics.disableScissor()
            }

            if (scrollable()) {
                graphics.fill(scrollBarX(), y, right, bottom, SCROLLBAR_TRACK_COLOUR)
            }

            extractScrollbar(graphics)
        }
    }

    @JvmStatic
    fun createPredictionsArea(): PredictionsArea = PredictionsArea()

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
    fun handleMouseClicked(
        event: MouseButtonEvent,
        screenWidth: Int,
        tableLeftPos: Int,
        tableTopPos: Int
    ): Boolean {
        if (!event.isLeftMouse || !canShowPanel(screenWidth)) return false

        val minecraft = Minecraft.getInstance()
        val panelX = panelLeft(tableLeftPos)
        if (!isPointOverHelp(minecraft.font, panelX, tableTopPos, event.x(), event.y())) return false

        val copyText = buildSeedClipboardText(XpSeedTracker.state, PlayerRng.state) ?: return false

        minecraft.keyboardHandler.clipboard = copyText
        lastCopiedAtMillis = System.currentTimeMillis()
        AbstractWidget.playButtonClickSound(minecraft.soundManager)

        return true
    }

    @JvmStatic
    fun extract(
        graphics: GuiGraphicsExtractor,
        menu: EnchantmentMenu,
        screenWidth: Int,
        tableLeftPos: Int,
        tableTopPos: Int,
        predictionsArea: PredictionsArea?
    ) {
        if (!canShowPanel(screenWidth)) {
            predictionsArea?.isVisible = false

            return
        }

        val minecraft = Minecraft.getInstance()
        val level = minecraft.level ?: run {
            predictionsArea?.isVisible = false

            return
        }
        val font = minecraft.font

        val panelX = panelLeft(tableLeftPos)
        val xpState = XpSeedTracker.state
        val manipulationState = EnchantmentCracker.state
        val readyTarget = when (manipulationState) {
            is ManipulationState.Ready ->
                if (xpState is XpSeedState.Cracked && xpState.xpSeed == manipulationState.expectedXpSeed) {
                    manipulationState
                } else {
                    null
                }

            else -> null
        }
        val actualBookshelves = XpSeedTracker.enchantingTablePosition?.let {
            EnchantmentSearch.countBookshelves(level, it)
        }

        graphics.blitSprite(GuiPipeline.TEXTURED, PANEL_SPRITE, panelX, tableTopPos, PANEL_WIDTH, PANEL_HEIGHT)

        extractHeader(graphics, font, panelX, tableTopPos, xpState)

        val boxX = panelX + PANEL_PADDING
        val statusY = tableTopPos + 18
        val statusHeight = extractStatusCard(
            graphics,
            font,
            boxX,
            statusY,
            xpState,
            manipulationState,
            readyTarget,
            actualBookshelves
        )

        val predictionsY = statusY + statusHeight + 4
        val bottomReserve = if (shouldShowCheckCluesButton(screenWidth)) CHECK_BUTTON_HEIGHT + 11 else PANEL_PADDING
        val predictionsHeight = (tableTopPos + PANEL_HEIGHT - bottomReserve) - predictionsY

        if (predictionsHeight >= 20) {
            graphics.blitSprite(GuiPipeline.TEXTURED, BOX_SPRITE, boxX, predictionsY, BOX_WIDTH, predictionsHeight)

            val heading = Component.translatable(
                if (xpState is XpSeedState.Cracked) "enchk.panel.predicted" else "enchk.panel.clues"
            ).withStyle(ChatFormatting.LIGHT_PURPLE)
            graphics.text(
                font,
                heading,
                boxX + BOX_INNER_PADDING,
                predictionsY + BOX_INNER_PADDING,
                CommonColors.WHITE,
                true
            )

            val contentTop = predictionsY + BOX_INNER_PADDING + HEADING_HEIGHT
            val contentHeight = (predictionsY + predictionsHeight - SCROLLBAR_INSET) - contentTop

            if (predictionsArea != null && contentHeight > 0) {
                updatePredictionsArea(
                    predictionsArea,
                    font,
                    level,
                    menu,
                    boxX + BOX_INNER_PADDING,
                    contentTop,
                    BOX_WIDTH - BOX_INNER_PADDING - SCROLLBAR_INSET,
                    contentHeight,
                    readyTarget,
                    actualBookshelves
                )
                predictionsArea.isVisible = true
            } else {
                predictionsArea?.isVisible = false
            }
        } else {
            predictionsArea?.isVisible = false
        }
    }

    private fun helpX(font: Font, panelX: Int): Int =
        panelX + PANEL_WIDTH - 8 - font.width(HELP_LABEL) + 1

    private fun helpY(tableTopPos: Int): Int = tableTopPos + 6

    private fun isPointOverHelp(font: Font, panelX: Int, tableTopPos: Int, mouseX: Double, mouseY: Double): Boolean {
        val x = helpX(font, panelX)
        val y = helpY(tableTopPos)

        return mouseX >= x && mouseX < x + font.width(HELP_LABEL) && mouseY >= y && mouseY < y + font.lineHeight
    }

    private fun buildSeedClipboardText(xpState: XpSeedState, playerState: PlayerCrackState): String? {
        val xpHex = when (xpState) {
            is XpSeedState.Cracked -> "%08X".format(xpState.xpSeed)
            else -> null
        }
        val playerHex = when (playerState) {
            is PlayerCrackState.Cracked -> "%012X".format(playerState.seed)
            else -> null
        }

        return when {
            xpHex != null && playerHex != null -> "XP seed: $xpHex\nPlayer seed: $playerHex"
            xpHex != null -> xpHex
            playerHex != null -> playerHex
            else -> null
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

        val helpX = helpX(font, panelX)
        val helpY = helpY(tableTopPos)
        val mouseX = graphics.mouseX()
        val mouseY = graphics.mouseY()
        val hoveringHelp = isPointOverHelp(font, panelX, tableTopPos, mouseX.toDouble(), mouseY.toDouble())

        graphics.text(
            font,
            HELP_LABEL,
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

        val tooltipLines = mutableListOf<Component>(xpSeedTooltip, playerSeedTooltip)

        if (buildSeedClipboardText(xpState, playerState) != null) {
            graphics.requestCursor(CursorTypes.POINTING_HAND)

            val recentlyCopied = System.currentTimeMillis() - lastCopiedAtMillis < COPIED_FEEDBACK_MILLIS
            tooltipLines.add(
                if (recentlyCopied) {
                    Component.translatable("enchk.tooltip.copied").withStyle(ChatFormatting.GREEN)
                } else {
                    Component.translatable("enchk.tooltip.clickToCopy").withStyle(ChatFormatting.DARK_GRAY)
                }
            )
        }

        graphics.setComponentTooltipForNextFrame(font, tooltipLines, mouseX, mouseY)
    }

    private fun extractStatusCard(
        graphics: GuiGraphicsExtractor,
        font: Font,
        boxX: Int,
        statusY: Int,
        xpState: XpSeedState,
        manipulationState: ManipulationState,
        readyTarget: ManipulationState.Ready?,
        actualBookshelves: Int?
    ): Int {
        val expectedBookshelves = readyTarget?.result?.bookshelves
        val bookshelfMismatchHint = buildBookshelfMismatchHint(actualBookshelves, expectedBookshelves)
        val stageHintLines = formatManipulationStage(manipulationState)?.let { font.split(it, ROW_WIDTH) }.orEmpty()

        val statusRows = 2 +
                (if (actualBookshelves != null) 1 else 0) +
                (if (bookshelfMismatchHint != null) 1 else 0) +
                stageHintLines.size
        val statusHeight = BOX_INNER_PADDING * 2 + statusRows * ROW_STEP - 2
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
        rowY += ROW_STEP

        drawStatusRow(
            graphics,
            font,
            statusInnerX,
            rowY,
            Component.translatable("enchk.panel.player").withStyle(ChatFormatting.GRAY),
            formatPlayerState(PlayerRng.state)
        )
        rowY += ROW_STEP

        if (actualBookshelves != null) {
            val shelfValue = if (expectedBookshelves == null) {
                Component.literal(actualBookshelves.toString()).withStyle(ChatFormatting.WHITE)
            } else {
                val matches = EnchantmentSearch.bookshelvesMatch(actualBookshelves, expectedBookshelves)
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
            rowY += ROW_STEP
        }

        if (bookshelfMismatchHint != null) {
            graphics.text(font, bookshelfMismatchHint, statusInnerX, rowY, CommonColors.WHITE, true)
            rowY += ROW_STEP
        }

        for (line in stageHintLines) {
            graphics.text(font, line, statusInnerX, rowY, CommonColors.WHITE, true)
            rowY += ROW_STEP
        }

        return statusHeight
    }

    private fun updatePredictionsArea(
        predictionsArea: PredictionsArea,
        font: Font,
        level: Level,
        menu: EnchantmentMenu,
        areaX: Int,
        areaY: Int,
        areaWidth: Int,
        areaHeight: Int,
        readyTarget: ManipulationState.Ready?,
        actualBookshelves: Int?
    ) {
        val enchantmentRegistry = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT)
        val slotEntries = (0 until EnchantmentSearch.SLOT_COUNT).mapNotNull { slot ->
            val enchantments = XpSeedTracker.getEnchantmentsInTable(slot, menu)
            if (enchantments.isNullOrEmpty()) null else slot to enchantments
        }

        val tableStack = menu.getSlot(0).item
        val banner: Component?
        val sections: List<SlotSection>

        if (slotEntries.isEmpty()) {
            if (readyTarget != null) {
                banner = Component.translatable("enchk.panel.empty.target", formatItemName(readyTarget.item))
                    .withStyle(ChatFormatting.GRAY)

                val targetEnchantments = ArrayList(readyTarget.result.enchantments)
                EnchantmentSearch.sortIntoTooltipOrder(enchantmentRegistry, targetEnchantments)

                sections = listOf(
                    SlotSection(
                        header = formatSlotHeader(readyTarget.result.slot, isTarget = true),
                        enchantments = targetEnchantments.map { EnchantmentSearch.formatEnchantment(it) }
                    )
                )
            } else {
                banner = Component.translatable("enchk.panel.empty").withStyle(ChatFormatting.GRAY)
                sections = emptyList()
            }
        } else {
            val itemMatches = readyTarget != null && tableStack.`is`(readyTarget.item)
            banner = if (readyTarget != null && !itemMatches) {
                Component.translatable("enchk.panel.expectedItem", formatItemName(readyTarget.item))
                    .withStyle(ChatFormatting.YELLOW)
            } else {
                null
            }

            val bookshelvesReady = readyTarget != null &&
                    (actualBookshelves == null || EnchantmentSearch.bookshelvesMatch(
                        actualBookshelves,
                        readyTarget.result.bookshelves
                    ))

            sections = slotEntries.map { [slot, enchantments] ->
                EnchantmentSearch.sortIntoTooltipOrder(enchantmentRegistry, enchantments)
                val isTarget = readyTarget != null && itemMatches && bookshelvesReady && slot == readyTarget.result.slot

                SlotSection(
                    header = formatSlotHeader(slot, isTarget),
                    enchantments = enchantments.map { EnchantmentSearch.formatEnchantment(it) }
                )
            }
        }

        predictionsArea.update(
            x = areaX,
            y = areaY,
            width = areaWidth,
            height = areaHeight,
            tableStack = tableStack,
            banner = banner,
            sections = sections,
            font = font
        )
    }

    private fun formatItemName(item: Item): Component =
        item.defaultInstance.itemName.copy().withStyle(ChatFormatting.WHITE)

    private fun formatSlotHeader(slot: Int, isTarget: Boolean): Component =
        Component.translatable("enchk.panel.slot", slot + 1).let {
            if (isTarget) {
                it.append(" *").withStyle(ChatFormatting.GREEN, ChatFormatting.BOLD)
            } else {
                it.withStyle(ChatFormatting.GRAY)
            }
        }

    private fun buildBookshelfMismatchHint(actual: Int?, expected: Int?): Component? {
        if (actual == null || expected == null || EnchantmentSearch.bookshelvesMatch(actual, expected)) return null

        return if (actual < expected) {
            Component.translatable("enchk.panel.bookshelves.needMore", expected - actual)
                .withStyle(ChatFormatting.RED)
        } else {
            Component.translatable("enchk.panel.bookshelves.remove", actual - expected)
                .withStyle(ChatFormatting.RED)
        }
    }

    private fun formatManipulationStage(state: ManipulationState): Component? = when (state) {
        ManipulationState.Syncing -> Component.translatable("enchk.panel.state.syncing")
            .withStyle(ChatFormatting.YELLOW)

        ManipulationState.Searching -> Component.translatable("enchk.panel.state.searching")
            .withStyle(ChatFormatting.YELLOW)

        ManipulationState.Throwing -> Component.translatable("enchk.panel.state.throwing")
            .withStyle(ChatFormatting.YELLOW)

        ManipulationState.AwaitingDummy -> Component.translatable("enchk.panel.state.awaitingDummy")
            .withStyle(ChatFormatting.YELLOW)

        ManipulationState.Idle,
        is ManipulationState.Ready -> null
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
