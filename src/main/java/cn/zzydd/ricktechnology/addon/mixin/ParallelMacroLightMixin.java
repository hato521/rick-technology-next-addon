package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.parallel.terrain.MacroSectionLight;
import java.util.BitSet;
import java.util.concurrent.CompletableFuture;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ThreadedLevelLightEngine;
import net.minecraft.util.thread.ProcessorMailbox;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LightChunkGetter;
import net.minecraft.world.level.lighting.LevelLightEngine;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** Here the addon changes only its unpublished macro chunks' native lighting submission.
 * Linked: MacroSectionEdit. No native chunks are found or loaded by this bridge.
 * Uses the normal light mailbox and engine; it is not a second lighting implementation. */
@Mixin(value = ThreadedLevelLightEngine.class, remap = false)
public abstract class ParallelMacroLightMixin extends LevelLightEngine implements MacroSectionLight {
    @Shadow(remap = false) @Final private ProcessorMailbox<Runnable> f_9297_;
    protected ParallelMacroLightMixin(LightChunkGetter chunks, boolean block, boolean sky) {
        super(chunks, block, sky);
    }
    @Override public CompletableFuture<Void> rtaddon$macroLight(ChunkPos chunk, int minY, BitSet changed) {
        var result = new CompletableFuture<Void>();
        // Caller invokes this only after native initializeLight's POST_UPDATE barrier.
        // Always tell the mailbox: a completed future's continuation may run on the caller.
        f_9297_.tell(() -> {
            try {
                // initializeLight only registers sections/enables light. A bulk cut can expose
                // whole air sections beyond the edited cells, so seed native sky/block sources
                // as lightChunk(false) does, WITHOUT releasing that stage's native light ticket.
                super.propagateLightSources(chunk);
                var pos = new BlockPos.MutableBlockPos();
                for (int bit = changed.nextSetBit(0); bit >= 0; bit = changed.nextSetBit(bit + 1)) {
                    pos.set(chunk.getMinBlockX() + (bit & 15), minY + (bit >>> 8),
                        chunk.getMinBlockZ() + ((bit >>> 4) & 15));
                    super.checkBlock(pos);
                }
                super.runLightUpdates();
                result.complete(null);
            } catch (Throwable failure) { result.completeExceptionally(failure); }
        });
        return result;
    }
}
