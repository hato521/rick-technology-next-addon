package cn.zzydd.ricktechnology.addon.parallel;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ImposterProtoChunk;

/** Implemented by the narrow ChunkAccess Mixin; serialized in the same NBT as its block changes. */
public interface ParallelChunkState {
    String TAG="rick_technology_addon:parallel";
    CompoundTag rtaddon$parallelState();
    void rtaddon$parallelState(CompoundTag state);
    /** Immutable source provenance, safely readable by native generation workers. */
    default boolean rtaddon$mirroredTerrain(){return rtaddon$parallelState().getBoolean("mirrored");}
    static ParallelChunkState access(ChunkAccess chunk) {
        if(chunk instanceof ImposterProtoChunk imposter)chunk=imposter.getWrapped();
        return (ParallelChunkState)chunk;
    }
    static CompoundTag state(ChunkAccess chunk){return access(chunk).rtaddon$parallelState();}
    static void read(ChunkAccess chunk,CompoundTag encoded){access(chunk).rtaddon$parallelState(encoded.getCompound(TAG).copy());}
    static void copy(ChunkAccess from,ChunkAccess to){access(to).rtaddon$parallelState(state(from).copy());}
}
