package io.github.catuhana.enchk.mixin.rngevents;

import io.github.catuhana.enchk.rng.PlayerRng;
import io.github.catuhana.enchk.rng.RngCallType;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.equipment.Equippable;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FluidIds;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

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
            PlayerRng.onDropItem();
        }
    }

    @Inject(method = "pushEntities", at = @At("HEAD"))
    private void onEntityCramming(CallbackInfo ci) {
        if (this.enchk_isThePlayer() && this.level().getEntities(this, this.getBoundingBox(), Entity::isPushable).size() >= 24) {
            PlayerRng.reset(RngCallType.ENTITY_CRAMMING);
        }
    }

    @Inject(method = "baseTick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;isAlive()Z", ordinal = 0))
    private void onUnderwater(CallbackInfo ci) {
        if (this.enchk_isThePlayer()
                && this.isAlive()
                && this.isEyeInFluid(FluidIds.WATER)
                && (this.getAttributeValue(Attributes.OXYGEN_BONUS) > 0.0 || this.getAirSupply() <= -20)) {
            PlayerRng.reset(RngCallType.SWIM);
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
                PlayerRng.onEquipItem();
            }
        }
    }

    @Inject(method = "updateFallFlying", at = @At("HEAD"))
    private void onUpdateFallFlying(CallbackInfo ci) {
        if (this.enchk_isThePlayer()) {
            PlayerRng.reset(RngCallType.FALL_FLYING);
        }
    }

    @Inject(method = "baseTick", at = @At("RETURN"))
    private void onBaseTickReturn(CallbackInfo ci) {
        if ((Object) this instanceof LocalPlayer player) {
            this.enchk_lastBlockPos = PlayerRng.onMovementTick(player, this.enchk_lastBlockPos);
        }
    }

    @Inject(method = "handleDamageEvent", at = @At("HEAD"))
    private void onHandleDamageEvent(CallbackInfo ci) {
        if (this.enchk_isThePlayer()) {
            PlayerRng.reset(RngCallType.PLAYER_HURT);
        }
    }

    @Unique
    private boolean enchk_isThePlayer() {
        return (Object) this instanceof LocalPlayer;
    }
}
