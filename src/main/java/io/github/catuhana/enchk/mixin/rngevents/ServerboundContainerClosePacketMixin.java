package io.github.catuhana.enchk.mixin.rngevents;

import io.github.catuhana.enchk.interfaces.IDroppableInventoryContainer;
import io.github.catuhana.enchk.rng.PlayerRng;
import io.github.catuhana.enchk.rng.SimulatedPlayerInventory;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.BeaconMenu;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerboundContainerClosePacket.class)
public abstract class ServerboundContainerClosePacketMixin {
    @Inject(method = "<init>(I)V", at = @At("RETURN"))
    private void onCreate(int containerId, CallbackInfo ci) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }

        AbstractContainerMenu menu = player.containerMenu;
        SimulatedPlayerInventory inventory = new SimulatedPlayerInventory(player.getInventory());

        ItemStack carried = menu.getCarried();
        if (!carried.isEmpty() && !inventory.placeItemBackInInventory(carried)) {
            PlayerRng.onDropItem();
        }

        if (menu instanceof IDroppableInventoryContainer droppable) {
            Container toDrop = droppable.enchk_getDroppableInventory();
            for (int slot = 0; slot < toDrop.getContainerSize(); slot++) {
                ItemStack stack = toDrop.getItem(slot);
                if (!stack.isEmpty() && !inventory.placeItemBackInInventory(stack)) {
                    PlayerRng.onDropItem();
                }
            }
        }

        if (menu instanceof BeaconMenu && menu.getSlot(0).hasItem()) {
            PlayerRng.onDropItem();
        }
    }
}
