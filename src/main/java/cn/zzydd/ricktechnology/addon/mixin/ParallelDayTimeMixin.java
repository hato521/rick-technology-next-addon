package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.parallel.UniverseEnvironment;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Linked: UniverseEnvironment. Project local solar time; underlying LevelData remains a progressing calendar. */
@Mixin(value = Level.class, remap = false)
public abstract class ParallelDayTimeMixin {
    @Inject(method = "m_46468_", at = @At("RETURN"), cancellable = true, remap = false)
    private void rtaddon$solarTime(CallbackInfoReturnable<Long> cir) {
        long original = cir.getReturnValue();
        long projected = UniverseEnvironment.solarTime((Level)(Object)this, original);
        if (projected != original) cir.setReturnValue(projected);
    }
}
