package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.parallel.ParallelWorldContext;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.WorldData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 【主附属】构造平行世界时提供独立数据，保留BTC构造器Redirect。 */
@Mixin(value=MinecraftServer.class,remap=false)
public abstract class ParallelServerDataMixin {
    @Inject(method="m_129910_",at=@At("HEAD"),cancellable=true,remap=false)
    private void rtaddon$constructionData(CallbackInfoReturnable<WorldData> cir) {
        WorldData data=ParallelWorldContext.current((MinecraftServer)(Object)this);
        if(data!=null)cir.setReturnValue(data);
    }
}
