package io.github.catuhana.enchk.mixin.rngevents;

import com.llamalad7.mixinextras.sugar.Local;
import io.github.catuhana.enchk.features.PlayerRandCracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentEffectComponents;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientLevel.class)
public abstract class ClientLevelMixin {
    @Inject(method = "removeEntity", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;onClientRemoval()V"))
    private void onRemoveEntity(int id, Entity.RemovalReason reason, CallbackInfo ci, @Local(name = "entity") Entity entity) {
        if (!(entity instanceof ExperienceOrb)) {
            return;
        }

        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }

        if (player.getBoundingBox().inflate(1.25, 0.75, 1.25).intersects(entity.getBoundingBox())) {
            PlayerRandCracker.onXpOrb();
            for (EquipmentSlot slot : EquipmentSlot.VALUES) {
                if (enchk_couldMendingRepair(player.getItemBySlot(slot))) {
                    PlayerRandCracker.resetCracker(PlayerRandCracker.RNGCallType.MENDING);
                    break;
                }
            }
        }
    }

    @Unique
    private static boolean enchk_couldMendingRepair(ItemStack stack) {
        return EnchantmentHelper.has(stack, EnchantmentEffectComponents.REPAIR_WITH_XP) && stack.isDamaged();
    }
}
