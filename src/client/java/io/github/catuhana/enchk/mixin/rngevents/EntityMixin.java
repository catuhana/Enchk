package io.github.catuhana.enchk.mixin.rngevents;

import io.github.catuhana.enchk.features.PlayerRandCracker;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Entity.class)
public abstract class EntityMixin {
    @Inject(method = "doWaterSplashEffect", at = @At("HEAD"))
    private void onDoWaterSplashEffect(CallbackInfo ci) {
        if (this.enchk_isThePlayer()) {
            PlayerRandCracker.resetCracker(PlayerRandCracker.RNGCallType.ENTER_WATER);
        }
    }

    @Inject(method = "playSwimSound", at = @At("HEAD"))
    private void onPlaySwimSound(CallbackInfo ci) {
        if (this.enchk_isThePlayer()) {
            PlayerRandCracker.resetCracker(PlayerRandCracker.RNGCallType.SWIM);
        }
    }

    @Inject(method = "playAmethystStepSound", at = @At("HEAD"))
    private void onPlayAmethystStepSound(CallbackInfo ci) {
        if (this.enchk_isThePlayer()) {
            PlayerRandCracker.resetCracker(PlayerRandCracker.RNGCallType.AMETHYST_CHIME);
        }
    }

    @Inject(method = "spawnSprintParticle", at = @At("HEAD"))
    private void onSprinting(CallbackInfo ci) {
        if (this.enchk_isThePlayer()) {
            PlayerRandCracker.resetCracker(PlayerRandCracker.RNGCallType.SPRINT);
        }
    }

    @Inject(method = "playEntityOnFireExtinguishedSound", at = @At("HEAD"))
    private void onFireExtinguished(CallbackInfo ci) {
        if (this.enchk_isThePlayer()) {
            PlayerRandCracker.resetCracker(PlayerRandCracker.RNGCallType.FIRE_EXTINGUISH);
        }
    }

    @Unique
    private boolean enchk_isThePlayer() {
        return (Object) this instanceof LocalPlayer;
    }
}
