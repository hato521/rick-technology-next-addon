package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.parallel.UniverseEnvironment;
import cn.zzydd.ricktechnology.addon.citadel.map.CitadelDimension;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Linked: UniverseEnvironment. Leave gameTime/schedulers/lightning sampling and weather packet interpolation native. */
@Mixin(value = ServerLevel.class, remap = false)
public abstract class ParallelEnvironmentMixin {
    @Inject(method = "m_184096_", at = @At("HEAD"), cancellable = true, remap = false)
    private void rtaddon$citadelClearWeather(CallbackInfo callback) {
        var level = (ServerLevel)(Object)this;
        if (!CitadelDimension.KEY.equals(level.dimension())) return;
        CitadelDimension.clearWeather(level);
        callback.cancel();
    }
    @ModifyArg(method = "m_8809_", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/level/ServerLevel;m_8615_(J)V"), index = 0, remap = false)
    private long rtaddon$longDay(long next) {
        return UniverseEnvironment.nextDayTime((ServerLevel)(Object)this, next);
    }
    @Inject(method = "m_184096_", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/level/ServerLevel;m_6042_()Lnet/minecraft/world/level/dimension/DimensionType;"),
        remap = false)
    private void rtaddon$weather(CallbackInfo ci) {
        UniverseEnvironment.weather((ServerLevel)(Object)this);
    }
    @Inject(method = "m_184097_", at = @At("HEAD"), cancellable = true, remap = false)
    private void rtaddon$keepWeatherAfterSleep(CallbackInfo ci) {
        if (UniverseEnvironment.fixedWeather((ServerLevel)(Object)this)) ci.cancel();
    }
}
