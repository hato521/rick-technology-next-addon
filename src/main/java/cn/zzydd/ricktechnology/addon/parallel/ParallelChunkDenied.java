package cn.zzydd.ricktechnology.addon.parallel;

import net.minecraft.server.level.ChunkHolder;
import net.minecraft.world.level.ChunkPos;

/** A canceled/refused request is a loading result, NOT a broken world or an exceptional future.
 * Linked: MirrorChunkPipeline and ParallelChunkCacheMixin's required-read unwind. */
public record ParallelChunkDenied(ChunkPos position,String reason) implements ChunkHolder.ChunkLoadingFailure {
    @Override public String toString(){return "Parallel chunk refused: "+position+" ("+reason+")";}
}
