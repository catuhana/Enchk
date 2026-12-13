package io.github.catuhana.enchk.mixin.commands.enchant;

import io.github.catuhana.enchk.features.EnchantmentCracker;
import io.github.catuhana.enchk.interfaces.IDroppableInventoryContainer;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.inventory.EnchantmentMenu;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(EnchantmentMenu.class)
public abstract class EnchantmentMenuMixin extends AbstractContainerMenuMixin implements IDroppableInventoryContainer {
    @Shadow
    @Final
    private DataSlot enchantmentSeed;

    @Shadow
    @Final
    private Container enchantSlots;

    @Override
    protected void enchk_onEnchantmentSetData(DataSlot slot) {
        if (slot == this.enchantmentSeed) {
            EnchantmentCracker.checkXpSeedState((EnchantmentMenu) (Object) this);
        }
    }

    @Override
    public Container enchk_getDroppableInventory() {
        return this.enchantSlots;
    }
}
