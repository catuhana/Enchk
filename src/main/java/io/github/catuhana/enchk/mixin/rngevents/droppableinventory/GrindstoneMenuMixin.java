package io.github.catuhana.enchk.mixin.rngevents.droppableinventory;

import io.github.catuhana.enchk.interfaces.IDroppableInventoryContainer;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.GrindstoneMenu;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(GrindstoneMenu.class)
public abstract class GrindstoneMenuMixin implements IDroppableInventoryContainer {
    @Shadow
    @Final
    private Container repairSlots;

    @Override
    public Container enchk_getDroppableInventory() {
        return this.repairSlots;
    }
}
