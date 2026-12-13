package io.github.catuhana.enchk.mixin;

import com.mojang.brigadier.StringReader;
import io.github.catuhana.enchk.event.MoreClientEntityEvents;
import io.github.catuhana.enchk.features.PlayerRandCracker;
import io.github.catuhana.enchk.interfaces.IClientPacketListener;
import io.github.catuhana.enchk.util.RoundTripFence;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerMixin implements IClientPacketListener {
    @Unique
    private final RoundTripFence enchk_roundTripFence = new RoundTripFence((ClientPacketListener) (Object) this);

    @Override
    public RoundTripFence enchk_getRoundTripFence() {
        return this.enchk_roundTripFence;
    }

    @Inject(method = "handleAddEntity", at = @At("TAIL"))
    private void onHandleAddEntity(ClientboundAddEntityPacket packet, CallbackInfo ci) {
        MoreClientEntityEvents.POST_ADD.invoker().onAddEntity(packet);
    }

    @Inject(method = "sendCommand", at = @At("HEAD"))
    private void onSendCommand(String command, CallbackInfo ci) {
        StringReader reader = new StringReader(command);
        String commandName = reader.canRead() ? reader.readUnquotedString() : "";
        if ("give".equals(commandName)) {
            PlayerRandCracker.resetCracker(PlayerRandCracker.RNGCallType.GIVE);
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
        this.enchk_roundTripFence.onReceiveStats();
    }
}
