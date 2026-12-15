package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.parallel.terrain.MacroChunkAccess;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** Linked: MacroSectionEdit. Only an explicitly destructive unpublished-target write uses this. */
@Mixin(value = ChunkAccess.class, remap = false)
public abstract class ParallelMacroChunkMixin implements MacroChunkAccess {
    @Shadow(remap = false) @Final protected Map<BlockPos, CompoundTag> f_187609_;
    @Override public void rtaddon$discardPendingBlockEntity(BlockPos position) { f_187609_.remove(position); }
}
