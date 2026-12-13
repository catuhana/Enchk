package io.github.catuhana.enchk.mixin.rngevents;

import io.github.catuhana.enchk.features.PlayerRandCracker;
import net.minecraft.client.Minecraft;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.Consumable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Consumable.class)
public abstract class ConsumableMixin {
    @Inject(method = "emitParticlesAndSounds", at = @At("HEAD"))
    private void onEmitParticlesAndSounds(RandomSource random, LivingEntity user, ItemStack itemStack, int particleCount, CallbackInfo ci) {
        if (user == Minecraft.getInstance().player) {
            PlayerRandCracker.onConsume(particleCount, user.getUseItemRemainingTicks(), (Consumable) (Object) this);
        }
    }
}
