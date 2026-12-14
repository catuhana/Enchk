package io.github.catuhana.enchk.mixin.rngevents.droppableinventory;

import io.github.catuhana.enchk.interfaces.IDroppableInventoryContainer;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.CartographyTableMenu;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(CartographyTableMenu.class)
public abstract class CartographyTableMenuMixin implements IDroppableInventoryContainer {
    @Shadow
    @Final
    public Container container;

    @Override
    public Container enchk_getDroppableInventory() {
        return this.container;
    }
}
