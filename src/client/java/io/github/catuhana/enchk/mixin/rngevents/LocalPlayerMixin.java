package io.github.catuhana.enchk.mixin.rngevents;

import com.mojang.authlib.GameProfile;
import io.github.catuhana.enchk.features.PlayerRandCracker;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LocalPlayer.class)
public abstract class LocalPlayerMixin extends AbstractClientPlayer {
    protected LocalPlayerMixin(ClientLevel level, GameProfile profile) {
        super(level, profile);
    }

    @Inject(method = "aiStep", at = @At("HEAD"))
    private void onTick(CallbackInfo ci) {
        if (this.getShoulderParrotLeft().isPresent() || this.getShoulderParrotRight().isPresent()) {
            PlayerRandCracker.resetCracker(PlayerRandCracker.RNGCallType.SHOULDER_PARROT);
        }
    }
}
