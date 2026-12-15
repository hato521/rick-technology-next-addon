package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.citadel.CitadelAccess;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.ItemLike;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = FallingBlockEntity.class, remap = false)
public abstract class CitadelFallingBlockMixin {
    @WrapOperation(method = "m_8119_", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/item/FallingBlockEntity;m_19998_(Lnet/minecraft/world/level/ItemLike;)Lnet/minecraft/world/entity/item/ItemEntity;"), remap = false)
    private ItemEntity rtaddon$cityFallingResource(FallingBlockEntity entity, ItemLike block, Operation<ItemEntity> original) {
        return CitadelAccess.isCitadel(entity.level().dimension()) ? null : original.call(entity, block);
    }
}
