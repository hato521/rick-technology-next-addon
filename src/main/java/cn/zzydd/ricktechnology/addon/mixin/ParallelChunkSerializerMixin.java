package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.citadel.CitadelAccess;
import cn.zzydd.ricktechnology.addon.parallel.ParallelChunkState;
import cn.zzydd.ricktechnology.addon.parallel.WorldMountAdapter;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.storage.ChunkSerializer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value=ChunkSerializer.class,remap=false)
public abstract class ParallelChunkSerializerMixin {
    @Inject(method="m_188230_",at=@At("RETURN"),remap=false)
    private static void rtaddon$read(ServerLevel level,PoiManager poi,ChunkPos pos,CompoundTag tag,
            CallbackInfoReturnable<ProtoChunk> cir) {
        if(WorldMountAdapter.owns(level) || CitadelAccess.isCitadel(level.dimension()))
            ParallelChunkState.read(cir.getReturnValue(),tag);
    }
    @Inject(method="m_63454_",at=@At("RETURN"),remap=false)
    private static void rtaddon$write(ServerLevel level,ChunkAccess chunk,CallbackInfoReturnable<CompoundTag> cir) {
        if(WorldMountAdapter.owns(level) || CitadelAccess.isCitadel(level.dimension()))
            cir.getReturnValue().put(ParallelChunkState.TAG,ParallelChunkState.state(chunk).copy());
    }
}
