package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.upgrade.CarriedContainers;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.ItemStackHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

/** Linked: CarriedContainers. Observe only handlers bound while a carried root serializes.
 * This is an inventory-change notification, not a machine capability query or an inventory scan. */
@Mixin(value=ItemStackHandler.class,remap=false)
public abstract class CarriedHandlerMixin {
    @Inject(method="serializeNBT()Lnet/minecraft/nbt/CompoundTag;",at=@At("RETURN"),remap=false)
    private void rtaddon$bind(CallbackInfoReturnable<CompoundTag> ci) {
        CarriedContainers.serializedHandler((ItemStackHandler)(Object)this);
    }
    @Inject(method="setStackInSlot",at=@At("RETURN"),remap=false)
    private void rtaddon$set(int slot,ItemStack stack,CallbackInfo ci) {
        CarriedContainers.handlerChanged((ItemStackHandler)(Object)this);
    }
    @Inject(method="insertItem",at=@At("RETURN"),remap=false)
    private void rtaddon$insert(int slot,ItemStack stack,boolean simulate,CallbackInfoReturnable<ItemStack> ci) {
        if(!simulate&&ci.getReturnValue().getCount()<stack.getCount())
            CarriedContainers.handlerChanged((ItemStackHandler)(Object)this);
    }
    @Inject(method="extractItem",at=@At("RETURN"),remap=false)
    private void rtaddon$extract(int slot,int amount,boolean simulate,CallbackInfoReturnable<ItemStack> ci) {
        if(!simulate&&!ci.getReturnValue().isEmpty())
            CarriedContainers.handlerChanged((ItemStackHandler)(Object)this);
    }
    @Inject(method="deserializeNBT(Lnet/minecraft/nbt/CompoundTag;)V",at=@At("RETURN"),remap=false)
    private void rtaddon$load(CompoundTag data,CallbackInfo ci) {
        CarriedContainers.handlerChanged((ItemStackHandler)(Object)this);
    }
}
