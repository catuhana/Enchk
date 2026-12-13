package io.github.catuhana.enchk.mixin.events;

import io.github.catuhana.enchk.async.ServerRoundTrip;
import io.netty.channel.ChannelFutureListener;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketListener;
import net.minecraft.network.protocol.BundlePacket;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.Consumer;

@Mixin(Connection.class)
public abstract class ConnectionMixin {
    @Shadow
    private volatile @Nullable PacketListener packetListener;

    @Shadow
    @Final
    private PacketFlow receiving;

    @Unique
    private static void enchk_unpackBundle(Packet<?> packet, Consumer<Packet<?>> action) {
        if (packet instanceof BundlePacket<?> bundle) {
            bundle.subPackets().forEach(subPacket -> enchk_unpackBundle(subPacket, action));
        } else {
            action.accept(packet);
        }
    }

    @Inject(method = "sendPacket", at = @At("HEAD"))
    private void onSendPacket(Packet<?> packet, @Nullable ChannelFutureListener listener, boolean flush, CallbackInfo ci) {
        if (this.receiving == PacketFlow.CLIENTBOUND && this.packetListener instanceof ClientPacketListener) {
            enchk_unpackBundle(packet, subPacket -> {
                if (subPacket instanceof ServerboundClientCommandPacket clientCommandPacket
                        && clientCommandPacket.getAction() == ServerboundClientCommandPacket.Action.REQUEST_STATS) {
                    ServerRoundTrip.onSendRequestStats();
                }
            });
        }
    }
}
