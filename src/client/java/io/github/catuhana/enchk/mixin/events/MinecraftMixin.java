package io.github.catuhana.enchk.mixin.events;

import io.github.catuhana.enchk.event.ClientConnectionEvents;
import io.github.catuhana.enchk.event.ClientLevelEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
    @Unique
    private boolean enchk_isLevelLoaded = false;

    @Inject(method = "updateLevelInEngines(Lnet/minecraft/client/multiplayer/ClientLevel;Z)V", at = @At("HEAD"))
    private void onUpdateLevelInEngines(@Nullable ClientLevel level, boolean stopSound, CallbackInfo ci) {
        if (this.enchk_isLevelLoaded) {
            ClientLevelEvents.UNLOAD_LEVEL.invoker().onUnloadLevel(level == null);
        }
        this.enchk_isLevelLoaded = level != null;
        if (this.enchk_isLevelLoaded) {
            ClientLevelEvents.LOAD_LEVEL.invoker().onLoadLevel(level);
        }
    }

    @Inject(method = "disconnect(Lnet/minecraft/client/gui/screens/Screen;Z)V", at = @At("RETURN"))
    private void onDisconnect(CallbackInfo ci) {
        ClientConnectionEvents.DISCONNECT.invoker().onDisconnect();
    }
}
