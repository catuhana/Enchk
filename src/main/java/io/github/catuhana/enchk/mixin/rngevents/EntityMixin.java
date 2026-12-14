package io.github.catuhana.enchk.mixin.rngevents;

import io.github.catuhana.enchk.rng.PlayerRng;
import io.github.catuhana.enchk.rng.RngCallType;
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
            PlayerRng.reset(RngCallType.ENTER_WATER);
        }
    }

    @Inject(method = "playSwimSound", at = @At("HEAD"))
    private void onPlaySwimSound(CallbackInfo ci) {
        if (this.enchk_isThePlayer()) {
            PlayerRng.reset(RngCallType.SWIM);
        }
    }

    @Inject(method = "playAmethystStepSound", at = @At("HEAD"))
    private void onPlayAmethystStepSound(CallbackInfo ci) {
        if (this.enchk_isThePlayer()) {
            PlayerRng.reset(RngCallType.AMETHYST_CHIME);
        }
    }

    @Inject(method = "spawnSprintParticle", at = @At("HEAD"))
    private void onSprinting(CallbackInfo ci) {
        if (this.enchk_isThePlayer()) {
            PlayerRng.reset(RngCallType.SPRINT);
        }
    }

    @Inject(method = "playEntityOnFireExtinguishedSound", at = @At("HEAD"))
    private void onFireExtinguished(CallbackInfo ci) {
        if (this.enchk_isThePlayer()) {
            PlayerRng.reset(RngCallType.FIRE_EXTINGUISH);
        }
    }

    @Unique
    private boolean enchk_isThePlayer() {
        return (Object) this instanceof LocalPlayer;
    }
}
