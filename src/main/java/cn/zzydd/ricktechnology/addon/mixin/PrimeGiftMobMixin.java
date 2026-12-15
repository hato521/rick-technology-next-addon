package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.prime.PrimeInvitation;
import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Vanilla mobs consult hasPickUpDelay; playerTouch checks its native timer independently. */
@Mixin(value = ItemEntity.class, remap = false)
abstract class PrimeGiftMobMixin {
    @Inject(method = "m_32063_()Z", at = @At("HEAD"), cancellable = true)
    private void rtaddon$protectedGift(CallbackInfoReturnable<Boolean> result) {
        if (PrimeInvitation.reservedGift((ItemEntity)(Object)this)) result.setReturnValue(true);
    }
}
