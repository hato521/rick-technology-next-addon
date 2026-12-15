package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.parallel.end.ParallelEndAccess;
import net.minecraft.world.level.chunk.storage.EntityStorage;
import net.minecraft.world.level.chunk.storage.IOWorker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Linked: ParallelEndSource. Reuse vanilla's ordered IOWorker rather than race a second region-file reader. */
@Mixin(value = EntityStorage.class, remap = false)
public interface ParallelEndEntityStorageMixin extends ParallelEndAccess.Storage {
    @Accessor(value = "f_156539_", remap = false)
    IOWorker rtaddon$endWorker();
}
