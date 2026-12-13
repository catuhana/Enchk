package io.github.catuhana.enchk.mixin.commands.enchant;

import io.github.catuhana.enchk.features.EnchantmentCracker;
import io.github.catuhana.enchk.features.PlayerRandCracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.inventory.EnchantmentMenu;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MultiPlayerGameMode.class)
public class MultiPlayerGameModeMixin {
    @Shadow
    @Final
    private Minecraft minecraft;

    @Inject(method = "useItemOn", at = @At("HEAD"))
    public void onRightClickBlock(LocalPlayer player, InteractionHand hand, BlockHitResult hitResult, CallbackInfoReturnable<InteractionResult> ci) {
        BlockPos pos = hitResult.getBlockPos();
        if (player.level().getBlockState(pos).getBlock() == Blocks.ENCHANTING_TABLE) {
            EnchantmentCracker.enchantingTablePos = pos;
        }
    }

    @Inject(method = "handleInventoryButtonClick", at = @At("HEAD"))
    private void onItemEnchanted(int containerId, int buttonId, CallbackInfo ci) {
        if (this.minecraft.player != null
                && this.minecraft.player.containerMenu instanceof EnchantmentMenu menu
                && menu.containerId == containerId) {
            PlayerRandCracker.onEnchantedItem();
        }
    }
}
