package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.parallel.*;
import com.llamalad7.mixinextras.injector.wrapoperation.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.storage.ChunkStorage;
import net.minecraft.world.level.chunk.storage.IOWorker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import java.util.concurrent.CompletableFuture;

/** Observe successful physical writes before releasing a disk reservation; never delay or replace saves. */
@Mixin(value=ChunkStorage.class,remap=false)
public abstract class ParallelChunkSaveMixin {
    @WrapOperation(method="m_63502_",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/chunk/storage/IOWorker;m_63538_(Lnet/minecraft/world/level/ChunkPos;Lnet/minecraft/nbt/CompoundTag;)Ljava/util/concurrent/CompletableFuture;"),remap=false)
    private CompletableFuture<Void> rtaddon$written(IOWorker worker,ChunkPos pos,CompoundTag data,Operation<CompletableFuture<Void>> original) {
        if(!((Object)this instanceof ParallelChunkOwner owner)||!WorldMountAdapter.owns(owner.rtaddon$chunkLevel()))return original.call(worker,pos,data);
        var level=owner.rtaddon$chunkLevel();
        long token=UniverseRuntime.writeToken(level,pos);
        var result=original.call(worker,pos,data);
        boolean complete=data!=null&&ChunkStatus.byName(data.getString("Status"))==ChunkStatus.FULL;
        var marker=complete?MirrorChunkPipeline.savedMarker(level,pos):null;
        result.thenRun(()->MirrorChunkPipeline.saved(marker));
        if(data!=null) {
            var accounted=result.thenRunAsync(()->UniverseRuntime.chunkSaved(level,pos,complete,token),owner.rtaddon$chunkExecutor());
            UniverseRuntime.observeWrite(level,accounted);
        }
        return result;
    }
}
