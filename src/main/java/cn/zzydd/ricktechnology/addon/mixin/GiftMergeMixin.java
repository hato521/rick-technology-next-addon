package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.holiday.christmas.ChristmasPost;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Observe vanilla's completed two-drop merge. The survivor gets a new stack, old keeps the prior count. */
@Mixin(value = ItemEntity.class, remap = false)
abstract class GiftMergeMixin {
    // Vanilla Inventory.add can fill the last partial slot and still return false. Observe exactly
    // this call after Forge's cancellation and owner checks. Hopper transfers never reach it.
    @WrapOperation(method = "m_6123_", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/player/Inventory;m_36054_(Lnet/minecraft/world/item/ItemStack;)Z"),
            remap = false)
    private boolean rtaddon$receiveMail(Inventory inventory, ItemStack stack, Operation<Boolean> add) {
        return ChristmasPost.insert((ItemEntity)(Object)this, inventory, stack, add);
    }

    @Inject(method = "m_32017_", at = @At("RETURN"))
    private static void rtaddon$mergedMail(ItemEntity kept, ItemStack old, ItemEntity donor, ItemStack rest,
                                            CallbackInfo ci) {
        if (!kept.level().isClientSide && kept.getItem().getCount() > old.getCount())
            ChristmasPost.merged(kept, donor);
    }
}
