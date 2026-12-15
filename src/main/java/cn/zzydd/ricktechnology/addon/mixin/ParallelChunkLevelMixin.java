package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.parallel.ParallelChunkState;
import cn.zzydd.ricktechnology.addon.parallel.MirrorChunkPipeline;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.ProtoChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value=LevelChunk.class,remap=false)
public abstract class ParallelChunkLevelMixin {
    @Inject(method="<init>(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/chunk/ProtoChunk;Lnet/minecraft/world/level/chunk/LevelChunk$PostLoadProcessor;)V",at=@At("RETURN"),remap=false)
    private void rtaddon$copy(ServerLevel level,ProtoChunk proto,LevelChunk.PostLoadProcessor postLoad,CallbackInfo ci) {
        ParallelChunkState.copy(proto,(LevelChunk)(Object)this);
    }
    @Inject(method="m_62952_",at=@At("RETURN"),remap=false)
    private void rtaddon$initialize(CallbackInfo ci) {
        MirrorChunkPipeline.initialize((LevelChunk)(Object)this);
    }
}
