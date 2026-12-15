package cn.zzydd.ricktechnology.addon.parallel.terrain;

import net.minecraft.core.BlockPos;

/** Implemented by the narrow ChunkAccess accessor: destroy pending NBT without constructing a
 * mod machine, attaching capabilities or executing onLoad merely to throw it away. */
public interface MacroChunkAccess {
    void rtaddon$discardPendingBlockEntity(BlockPos position);
}
