package cn.zzydd.ricktechnology.addon.parallel;

import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkStatus;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Separate disposable probe JAR ONLY. Fail before a blocking call instead of hanging the test server. */
@Mixin(value = Level.class, remap = false)
public abstract class ParallelEndProbeReadMixin {
    @Inject(method = "m_6522_", at = @At("HEAD"), remap = false, require = 1)
    private void probe$rejectBlockingRead(int x, int z, ChunkStatus status, boolean create,
                                        CallbackInfoReturnable<ChunkAccess> cir) {
        ParallelEndTickRuntimeProbe.observe((Level)(Object)this, x, z);
    }
}
