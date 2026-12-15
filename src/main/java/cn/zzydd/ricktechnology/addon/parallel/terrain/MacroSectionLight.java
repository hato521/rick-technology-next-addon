package cn.zzydd.ricktechnology.addon.parallel.terrain;

import java.util.BitSet;
import java.util.concurrent.CompletableFuture;
import net.minecraft.world.level.ChunkPos;

/** Narrow native lighting-mailbox bridge, implemented by ParallelMacroLightMixin.
 * A compact bitset, not tens of thousands of queued per-BlockPos Runnable objects, crosses the
 * native lighting boundary. The pipeline must await the returned future before publication. */
public interface MacroSectionLight {
    CompletableFuture<Void> rtaddon$macroLight(ChunkPos chunk, int minY, BitSet changed);
}
