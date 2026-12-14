package io.github.catuhana.enchk.mixin.rngevents.droppableinventory;

import io.github.catuhana.enchk.interfaces.IDroppableInventoryContainer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.MerchantContainer;
import net.minecraft.world.inventory.MerchantMenu;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(MerchantMenu.class)
public abstract class MerchantMenuMixin implements IDroppableInventoryContainer {
    @Shadow
    @Final
    private MerchantContainer tradeContainer;

    @Override
    public Container enchk_getDroppableInventory() {
        return new SimpleContainer(this.tradeContainer.getItem(0), this.tradeContainer.getItem(1));
    }
}
