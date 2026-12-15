package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.parallel.WorldMountAdapter;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.WorldData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import java.io.UncheckedIOException;

/** Linked: WorldMountAdapter. Only installed parallel worlds receive seed/data overrides. */
@Mixin(value=ServerLevel.class,remap=false)
public abstract class ParallelLevelMixin {
    @Inject(method="m_7328_",at=@At("HEAD"),cancellable=true,remap=false)
    private void rtaddon$seed(CallbackInfoReturnable<Long> cir) {
        Long seed=WorldMountAdapter.seed((ServerLevel)(Object)this);
        if(seed!=null)cir.setReturnValue(seed);
    }
    @Inject(method="m_8624_",at=@At("HEAD"),cancellable=true,remap=false)
    private void rtaddon$flat(CallbackInfoReturnable<Boolean> cir) {
        WorldData data=WorldMountAdapter.data((ServerLevel)(Object)this);
        if(data!=null)cir.setReturnValue(data.isFlatWorld());
    }
    @Inject(method="m_8643_",at=@At("RETURN"),remap=false)
    private void rtaddon$saveData(CallbackInfo ci) {
        try{WorldMountAdapter.saveMetadata((ServerLevel)(Object)this);}
        catch(java.io.IOException error){throw new UncheckedIOException(error);}
    }
}
