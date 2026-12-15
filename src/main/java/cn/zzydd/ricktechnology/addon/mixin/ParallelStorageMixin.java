package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.parallel.WorldMountAdapter;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelStorageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import java.nio.file.Path;

/** Uses only access objects owned by WorldMountAdapter; host and BTC paths are unchanged. */
@Mixin(value=LevelStorageSource.LevelStorageAccess.class,remap=false)
public abstract class ParallelStorageMixin {
    @Inject(method="m_197394_",at=@At("RETURN"),cancellable=true,remap=false)
    private void rtaddon$path(ResourceKey<Level> key,CallbackInfoReturnable<Path> cir) {
        cir.setReturnValue(WorldMountAdapter.dimensionPath((LevelStorageSource.LevelStorageAccess)(Object)this,key,cir.getReturnValue()));
    }
}
