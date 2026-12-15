package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.parallel.*;
import com.mojang.datafixers.util.Either;
import com.llamalad7.mixinextras.injector.wrapoperation.*;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;
import java.util.function.Function;

/** Linked: ParallelRecovery. Replace only a recorded addon failure at vanilla's required read. */
@Mixin(value=ServerChunkCache.class,remap=false)
public abstract class ParallelChunkCacheMixin implements ParallelChunkOwner.Tickets {
    @Shadow @Final private ServerLevel f_8329_;
    @Shadow abstract boolean m_8489_();
    public void rtaddon$flushTickets(){m_8489_();}
    /** Server idle-time chunk tasks run outside ServerLevel.tick. Unwind only this addon's
     * typed failure for THIS owned level; unrelated exceptions retain their native behavior. */
    @WrapMethod(method="m_8466_",remap=false)
    private boolean rtaddon$pollTask(Operation<Boolean> original) {
        try{return original.call();}
        catch(RuntimeException failure) {
            if(!ParallelRecovery.handles(f_8329_,failure))throw failure;
            return false;
        }
    }
    @WrapOperation(method="m_7587_",at=@At(value="INVOKE",target="Lcom/mojang/datafixers/util/Either;map(Ljava/util/function/Function;Ljava/util/function/Function;)Ljava/lang/Object;"),remap=false)
    private Object rtaddon$requiredRead(Either<?,?> value,Function<?,?> left,Function<?,?> right,
            Operation<Object> original,int x,int z,net.minecraft.world.level.chunk.ChunkStatus status,boolean required) {
        if(required&&value.right().isPresent()) {
            if(value.right().get() instanceof ParallelChunkDenied denied)
                throw ParallelChunkUnavailable.rejected(f_8329_,denied.position(),denied.reason());
            var failure=ParallelRecovery.failure(f_8329_);
            if(failure!=null)throw failure;
        }
        return original.call(value,left,right);
    }
}
