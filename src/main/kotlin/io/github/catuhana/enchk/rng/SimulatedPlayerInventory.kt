package io.github.catuhana.enchk.rng

import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.item.ItemStack
import kotlin.math.min

class SimulatedPlayerInventory(inventory: Inventory) {
    private val items = Array(Inventory.INVENTORY_SIZE + 1) { index ->
        if (index < Inventory.INVENTORY_SIZE) {
            inventory.nonEquipmentItems[index].copy()
        } else {
            inventory.getItem(Inventory.SLOT_OFFHAND).copy()
        }
    }
    private val selectedSlot = inventory.selectedSlot

    fun placeItemBackInInventory(stack: ItemStack): Boolean {
        var remaining = stack.count

        while (remaining > 0) {
            val slot = findSlotWithSpace(stack).takeIf { it != -1 } ?: findFreeSlot()
            if (slot == -1) return false

            val current = items[slot]
            if (current.isEmpty) {
                val added = min(remaining, stack.maxStackSize)
                items[slot] = stack.copyWithCount(added)
                remaining -= added
            } else {
                val added = min(remaining, stack.maxStackSize - current.count)
                current.grow(added)
                remaining -= added
            }
        }

        return true
    }

    private fun findSlotWithSpace(stack: ItemStack): Int {
        if (hasSpaceFor(items[selectedSlot], stack))
            return selectedSlot

        if (hasSpaceFor(items[OFFHAND_INDEX], stack))
            return OFFHAND_INDEX

        for (slot in 0 until Inventory.INVENTORY_SIZE) {
            if (hasSpaceFor(items[slot], stack))
                return slot
        }

        return -1
    }

    private fun findFreeSlot(): Int {
        for (slot in 0 until Inventory.INVENTORY_SIZE) {
            if (items[slot].isEmpty) return slot
        }

        return -1
    }

    private companion object {
        const val OFFHAND_INDEX = Inventory.INVENTORY_SIZE

        fun hasSpaceFor(slotStack: ItemStack, incoming: ItemStack): Boolean =
            !slotStack.isEmpty
                    && ItemStack.isSameItemSameComponents(slotStack, incoming)
                    && slotStack.isStackable
                    && slotStack.count < slotStack.maxStackSize
    }
}
