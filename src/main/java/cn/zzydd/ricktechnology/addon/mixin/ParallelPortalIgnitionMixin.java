package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.parallel.UniversePortals;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseFireBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 【主附属】仅补充自有平行主世界/下界的原生点火维度资格。
 * Linked: UniversePortals. Vanilla/Forge still check frame geometry, ignition, events and item cost.
 * No global key impersonation; native/parallel End and unrelated custom dimensions stay unchanged.
 */
@Mixin(value = BaseFireBlock.class, remap = false)
public abstract class ParallelPortalIgnitionMixin {
    @Inject(method = "m_49248_", at = @At("RETURN"), cancellable = true, remap = false, require = 1)
    private static void rtaddon$parallelPortalDimension(Level level, CallbackInfoReturnable<Boolean> cir) {
        if (!cir.getReturnValueZ() && UniversePortals.canIgnite(level)) cir.setReturnValue(true);
    }
}
