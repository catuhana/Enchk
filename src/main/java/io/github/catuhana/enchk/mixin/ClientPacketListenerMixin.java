package io.github.catuhana.enchk.mixin;

import com.mojang.brigadier.StringReader;
import io.github.catuhana.enchk.async.ServerRoundTrip;
import io.github.catuhana.enchk.rng.ItemThrower;
import io.github.catuhana.enchk.rng.PlayerRng;
import io.github.catuhana.enchk.rng.RngCallType;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerMixin {
    @Inject(method = "handleAddEntity", at = @At("TAIL"))
    private void onHandleAddEntity(ClientboundAddEntityPacket packet, CallbackInfo ci) {
        ItemThrower.onAddEntity(packet);
    }

    @Inject(method = "sendCommand", at = @At("HEAD"))
    private void onSendCommand(String command, CallbackInfo ci) {
        StringReader reader = new StringReader(command);
        String commandName = reader.canRead() ? reader.readUnquotedString() : "";

        if ("give".equals(commandName)) {
            PlayerRng.reset(RngCallType.GIVE);
        }
    }

    @Inject(
            method = "handleAwardStats",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/network/PacketProcessor;)V",
                    shift = At.Shift.AFTER
            )
    )
    private void onAwardStats(CallbackInfo ci) {
        ServerRoundTrip.onReceiveStats();
    }
}
