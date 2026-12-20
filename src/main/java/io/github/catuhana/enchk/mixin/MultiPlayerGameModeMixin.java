package io.github.catuhana.enchk.mixin;

import io.github.catuhana.enchk.enchant.XpSeedTracker;
import io.github.catuhana.enchk.rng.PlayerRng;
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
public abstract class MultiPlayerGameModeMixin {
    @Shadow
    @Final
    private Minecraft minecraft;

    @Inject(method = "useItemOn", at = @At("HEAD"))
    private void onRightClickBlock(LocalPlayer player, InteractionHand hand, BlockHitResult blockHit, CallbackInfoReturnable<InteractionResult> ci) {
        BlockPos position = blockHit.getBlockPos();
        if (this.minecraft.level != null && this.minecraft.level.getBlockState(position).is(Blocks.ENCHANTING_TABLE)) {
            XpSeedTracker.onOpenEnchantingTable(position);
        }
    }

    @Inject(method = "handleInventoryButtonClick", at = @At("HEAD"))
    private void onItemEnchanted(int containerId, int buttonId, CallbackInfo ci) {
        if (this.minecraft.player != null
                && this.minecraft.player.containerMenu instanceof EnchantmentMenu menu
                && menu.containerId == containerId
                && buttonId >= 0
                && buttonId < 3) {
            PlayerRng.onEnchantedItem(menu.getSlot(0).getItem().getItem(), buttonId);
        }
    }

    @Inject(method = "dropItem", at = @At("HEAD"))
    private void onDrop(CallbackInfo ci) {
        PlayerRng.onDropItem();
    }
}
