package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.parallel.UniverseEnvironment;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Linked: UniverseEnvironment.acceptClient. Slow local interpolation between authoritative vanilla time packets. */
@Mixin(value = ClientLevel.class, remap = false)
public abstract class ParallelClientTimeMixin {
    @ModifyArg(method = "m_104826_", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/multiplayer/ClientLevel;m_104746_(J)V"), index = 0, remap = false)
    private long rtaddon$longDay(long next) {
        return UniverseEnvironment.nextDayTime((ClientLevel)(Object)this, next);
    }
}
