package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.parallel.UniverseEnvironment;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.DimensionType;
import org.spongepowered.asm.mixin.Mixin;

/**
 * Linked: UniverseEnvironment. Both logical sides use the same sun/moon and vanilla moon mechanics.
 * 1.20.1 inherits these three default methods from LevelTimeAccess; Mixin 0.8.5 cannot inject interface
 * methods. Add concrete overrides to Level instead, with the exact vanilla expression as fallback.
 * SRG names deliberately stay literal (the build remaps calls, not newly introduced method names).
 * This does not replace DimensionType, world data, or LevelAccessor.dayTime's advancing local calendar.
 */
@Mixin(value = Level.class, remap = false)
public abstract class ParallelTimeAccessMixin {
    public float m_46942_(float partialTick) {
        Level level = (Level)(Object)this;
        return level.dimensionType().timeOfDay(UniverseEnvironment.solarTime(level, level.dayTime()));
    }
    public int m_46941_() {
        Level level = (Level)(Object)this;
        int phase = UniverseEnvironment.fixedMoonPhase(level);
        return phase >= 0 ? phase : level.dimensionType().moonPhase(level.dayTime());
    }
    public float m_46940_() {
        Level level = (Level)(Object)this;
        int phase = UniverseEnvironment.fixedMoonPhase(level);
        return DimensionType.MOON_BRIGHTNESS_PER_PHASE[phase >= 0 ? phase : level.dimensionType().moonPhase(level.dayTime())];
    }
}
