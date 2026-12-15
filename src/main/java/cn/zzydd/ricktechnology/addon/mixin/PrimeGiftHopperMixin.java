package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.prime.PrimeInvitation;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Hoppers, including hopper carts, share this vanilla dropped-item collection boundary. */
@Mixin(value = HopperBlockEntity.class, remap = false)
abstract class PrimeGiftHopperMixin {
    @Inject(method = "m_59331_(Lnet/minecraft/world/Container;Lnet/minecraft/world/entity/item/ItemEntity;)Z",
        at = @At("HEAD"), cancellable = true)
    private static void rtaddon$protectedGift(Container hopper, ItemEntity item, CallbackInfoReturnable<Boolean> result) {
        if (PrimeInvitation.reservedGift(item)) result.setReturnValue(false);
    }
}
