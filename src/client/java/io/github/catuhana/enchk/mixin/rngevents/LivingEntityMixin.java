package io.github.catuhana.enchk.mixin.rngevents;

import io.github.catuhana.enchk.features.PlayerRandCracker;
import io.github.catuhana.enchk.util.CUtil;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.equipment.Equippable;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.FluidIds;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Objects;

@Mixin(LivingEntity.class)
public abstract class LivingEntityMixin extends Entity {
    @Unique
    private @Nullable BlockPos enchk_lastBlockPos;

    protected LivingEntityMixin(EntityType<?> entityType, Level level) {
        super(entityType, level);
    }

    @Shadow
    public abstract boolean isAlive();

    @Shadow
    public abstract double getAttributeValue(Holder<Attribute> attribute);

    @Inject(method = "drop", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;isClientSide()Z"))
    private void onDrop(CallbackInfoReturnable<ItemEntity> ci) {
        if (this.enchk_isThePlayer()) {
            PlayerRandCracker.onDropItem();
        }
    }

    @Inject(method = "pushEntities", at = @At("HEAD"))
    private void onEntityCramming(CallbackInfo ci) {
        if (this.enchk_isThePlayer() && this.level().getEntities(this, this.getBoundingBox(), Entity::isPushable).size() >= 24) {
            PlayerRandCracker.resetCracker(PlayerRandCracker.RNGCallType.ENTITY_CRAMMING);
        }
    }

    @Inject(method = "baseTick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;isAlive()Z", ordinal = 0))
    private void onUnderwater(CallbackInfo ci) {
        if (this.enchk_isThePlayer()
                && this.isAlive()
                && this.isEyeInFluid(FluidIds.WATER)
                && (this.getAttributeValue(Attributes.OXYGEN_BONUS) > 0.0 || this.getAirSupply() <= -20)) {
            PlayerRandCracker.resetCracker(PlayerRandCracker.RNGCallType.SWIM);
        }
    }

    @Inject(method = "onEquipItem", at = @At("HEAD"))
    private void onEquipItem(EquipmentSlot slot, ItemStack oldStack, ItemStack stack, CallbackInfo ci) {
        if (!this.enchk_isThePlayer()) {
            return;
        }
        boolean emptySlotClickWithEmpty = stack.isEmpty() && oldStack.isEmpty();
        if (!emptySlotClickWithEmpty && !ItemStack.isSameItemSameComponents(oldStack, stack) && !this.firstTick) {
            Equippable equippable = stack.get(DataComponents.EQUIPPABLE);
            if (equippable != null && slot == equippable.slot()) {
                PlayerRandCracker.onEquipItem();
            }
        }
    }

    @Inject(method = "updateFallFlying", at = @At("HEAD"))
    private void onUpdateFallFlying(CallbackInfo ci) {
        if (this.enchk_isThePlayer()) {
            PlayerRandCracker.resetCracker(PlayerRandCracker.RNGCallType.FALL_FLYING);
        }
    }

    @Inject(method = "baseTick", at = @At("RETURN"))
    private void onBaseTickReturn(CallbackInfo ci) {
        if (!this.enchk_isThePlayer()) {
            return;
        }

        LivingEntity self = (LivingEntity) (Object) this;
        if (CUtil.getEnchantmentLevel(Enchantments.SOUL_SPEED, self) > 0
                && this.level().getBlockState(this.getBlockPosBelowThatAffectsMyMovement()).is(BlockTags.SOUL_SPEED_BLOCKS)) {
            PlayerRandCracker.resetCracker(PlayerRandCracker.RNGCallType.SOUL_SPEED);
        }

        int frostWalkerLevel = CUtil.getEnchantmentLevel(Enchantments.FROST_WALKER, self);
        BlockPos currentPos = this.blockPosition();
        if (frostWalkerLevel > 0 && this.onGround() && !Objects.equals(currentPos, this.enchk_lastBlockPos)) {
            int radius = Math.min(16, 2 + frostWalkerLevel);
            for (BlockPos pos : BlockPos.betweenClosed(currentPos.offset(-radius, -1, -radius), currentPos.offset(radius, -1, radius))) {
                if (this.level().getBlockState(pos).is(Blocks.WATER)) {
                    PlayerRandCracker.resetCracker(PlayerRandCracker.RNGCallType.FROST_WALKER);
                    break;
                }
            }
        }
        this.enchk_lastBlockPos = currentPos;
    }

    @Inject(method = "handleDamageEvent", at = @At("HEAD"))
    private void onHandleDamageEvent(CallbackInfo ci) {
        if (this.enchk_isThePlayer()) {
            PlayerRandCracker.resetCracker(PlayerRandCracker.RNGCallType.PLAYER_HURT);
        }
    }

    @Unique
    private boolean enchk_isThePlayer() {
        return (Object) this instanceof LocalPlayer;
    }
}
