package io.github.catuhana.enchk.mixin.commands.enchant;

import com.llamalad7.mixinextras.sugar.Local;
import io.github.catuhana.enchk.enchant.EnchantmentCracker;
import io.github.catuhana.enchk.enchant.EnchantmentOverlay;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.ImageButton;
import net.minecraft.client.gui.components.ScrollableLayout;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.inventory.EnchantmentOptionButton;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.EnchantmentScreen;
import net.minecraft.client.gui.screens.recipebook.RecipeBookComponent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.EnchantmentMenu;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EnchantmentScreen.class)
public abstract class EnchantmentScreenMixin extends AbstractContainerScreen<EnchantmentMenu> {
    @Shadow
    @Final
    private EnchantmentOptionButton[] enchantmentOptions;

    @Unique
    private @Nullable ScrollableLayout enchk_optionsLayout;

    @Unique
    private @Nullable ImageButton enchk_toggleButton;

    @Unique
    private @Nullable Button enchk_checkCluesButton;

    public EnchantmentScreenMixin(EnchantmentMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
    }

    @Inject(method = "init", at = @At("TAIL"))
    private void onInit(CallbackInfo ci, @Local(name = "scrollableLayout") ScrollableLayout scrollableLayout) {
        this.enchk_optionsLayout = scrollableLayout;

        this.enchk_toggleButton = addRenderableWidget(new ImageButton(
                0,
                0,
                EnchantmentOverlay.TOGGLE_WIDTH,
                EnchantmentOverlay.TOGGLE_HEIGHT,
                RecipeBookComponent.RECIPE_BUTTON_SPRITES,
                _ -> {
                    EnchantmentOverlay.togglePanel();
                    this.enchk_updateLayout();
                },
                Component.translatable("enchk.panel.title")
        ));

        this.enchk_checkCluesButton = addRenderableWidget(Button.builder(
                Component.translatable("enchk.panel.checkClues"),
                _ -> EnchantmentCracker.addSeedInfoManual(Minecraft.getInstance().level, this.menu)
        ).size(EnchantmentOverlay.CHECK_BUTTON_WIDTH, EnchantmentOverlay.CHECK_BUTTON_HEIGHT).build());

        this.enchk_updateLayout();
    }

    @Inject(method = "extractBackground", at = @At("TAIL"))
    private void postExtractBackground(GuiGraphicsExtractor graphics, CallbackInfo ci) {
        if (this.enchk_checkCluesButton != null) {
            this.enchk_checkCluesButton.setVisible(EnchantmentOverlay.shouldShowCheckCluesButton(this.width));
        }
        EnchantmentOverlay.extract(graphics, this.menu, this.width, this.leftPos, this.topPos);
    }

    @Inject(method = "tickTooltipAndActiveState", at = @At("TAIL"))
    private void postTickTooltipAndActiveState(CallbackInfo ci) {
        for (int i = 0; i < this.enchantmentOptions.length; i++) {
            Tooltip predicted = EnchantmentOverlay.buildSlotTooltip(this.menu, i, this.minecraft.player);
            if (predicted != null) {
                this.enchantmentOptions[i].setTooltip(predicted);
            }
        }
    }

    @Override
    protected boolean hasClickedOutside(double mx, double my) {
        return super.hasClickedOutside(mx, my)
                && !EnchantmentOverlay.isPointInsidePanel(this.width, this.leftPos, this.topPos, mx, my);
    }

    @Unique
    private void enchk_updateLayout() {
        this.leftPos = EnchantmentOverlay.computeTableLeftPos(this.width, this.imageWidth);
        this.updateScreenPositions();

        if (this.enchk_optionsLayout != null) {
            this.enchk_optionsLayout.setX(this.leftPos + 60);
        }

        if (this.enchk_toggleButton != null) {
            this.enchk_toggleButton.setPosition(
                    EnchantmentOverlay.toggleButtonX(this.width, this.leftPos),
                    EnchantmentOverlay.toggleButtonY(this.topPos)
            );
            this.enchk_toggleButton.setTooltip(EnchantmentOverlay.toggleTooltip());
        }

        if (this.enchk_checkCluesButton != null) {
            this.enchk_checkCluesButton.setPosition(
                    EnchantmentOverlay.checkCluesButtonX(this.leftPos),
                    EnchantmentOverlay.checkCluesButtonY(this.topPos)
            );
            this.enchk_checkCluesButton.setVisible(EnchantmentOverlay.shouldShowCheckCluesButton(this.width));
        }
    }
}
