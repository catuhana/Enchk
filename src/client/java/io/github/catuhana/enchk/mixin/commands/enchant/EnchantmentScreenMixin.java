package io.github.catuhana.enchk.mixin.commands.enchant;

import io.github.catuhana.enchk.enchant.EnchantmentCracker;
import io.github.catuhana.enchk.enchant.EnchantmentOverlay;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.EnchantmentScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.EnchantmentMenu;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EnchantmentScreen.class)
public abstract class EnchantmentScreenMixin extends AbstractContainerScreen<EnchantmentMenu> {
    @Unique
    private @Nullable Button enchk_addInfoButton;

    public EnchantmentScreenMixin(EnchantmentMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
    }

    @Inject(method = "extractBackground", at = @At("TAIL"))
    private void postExtractBackground(GuiGraphicsExtractor graphics, CallbackInfo ci) {
        if (this.enchk_addInfoButton != null) {
            this.enchk_addInfoButton.setVisible(!EnchantmentCracker.isXpSeedCracked());
        }
        EnchantmentOverlay.extract(graphics, this.menu);
    }

    @Inject(method = "init", at = @At("TAIL"))
    private void onInit(CallbackInfo ci) {
        this.enchk_addInfoButton = addRenderableWidget(Button.builder(
                Component.translatable("enchk.enchant.addInfo"),
                _ -> EnchantmentCracker.addSeedInfoManual(Minecraft.getInstance().level, this.menu)
        ).pos(this.width - 150, 0).build());
        this.enchk_addInfoButton.setVisible(!EnchantmentCracker.isXpSeedCracked());
    }
}
