package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.parallel.UniverseBorders;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Linked: UniverseBorders. The native wall still collides with every non-exempt player/entity. */
@Mixin(value=WorldBorder.class, remap=false)
public abstract class ParallelBorderCollisionMixin {
    @Inject(method="m_187566_", at=@At("HEAD"), cancellable=true, remap=false)
    private void rtaddon$personalWall(Entity entity, AABB box, CallbackInfoReturnable<Boolean> result) {
        if (entity.level().getWorldBorder() == (Object)this && UniverseBorders.exempt(entity)) result.setReturnValue(false);
    }
}
