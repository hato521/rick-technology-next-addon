package cn.zzydd.ricktechnology.addon.portal;

import cn.zzydd.mcmod.rick_technology.portal.PortalExitSpace;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

/** HeightCorrection owns this view for one server-thread call. No chunk survives the result. */
final class HeightTerrain extends LoadedBlockView implements PortalExitSpace.LocalShapes {
    private final ServerLevel level;
    private final int minimum, height;
    // A five-wide window can straddle four chunks. Verify the keys even for a modded
    // shape that consults a more distant neighbor with the same low bits.
    private final LevelChunk[] chunks = new LevelChunk[4];
    private final long[] keys = new long[4];

    HeightTerrain(ServerLevel level) {
        super(65536, false);
        this.level = level;
        minimum = level.getMinBuildHeight();
        height = level.getHeight();
    }

    private LevelChunk chunk(int x, int z) {
        if (missing) return null;
        int slot = (x & 1) | ((z & 1) << 1);
        long key = ((long)x << 32) | (z & 0xffffffffL);
        LevelChunk current = chunks[slot];
        if (current == null || keys[slot] != key) {
            current = level.getChunkSource().getChunkNow(x, z);
            chunks[slot] = current;
            keys[slot] = key;
        }
        return current;
    }

    @Override public boolean shapesStayInCells(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        // This is a conservative veto, never a substitute for reading the actual landing cells.
        // Native palettes may retain an unused large shape or return "maybe" unconditionally.
        // In either case use the normal grid. Dynamic blocks have hasLargeCollisionShape()==true.
        for (int cx = minX >> 4; cx <= (maxX >> 4); cx++) {
            for (int cz = minZ >> 4; cz <= (maxZ >> 4); cz++) {
                var current = chunk(cx, cz);
                if (current == null) {
                    missing = true;
                    return false;
                }
                if (current.getClass() != LevelChunk.class || level.isDebug()) return false;
                int first = current.getSectionIndex(Math.max(minimum, minY));
                int last = current.getSectionIndex(Math.min(minimum + height - 1, maxY));
                for (int section = first; section <= last; section++) {
                    var layer = current.getSection(section);
                    if (!layer.hasOnlyAir() && layer.maybeHas(BlockState::hasLargeCollisionShape)) return false;
                }
            }
        }
        return true;
    }

    @Override protected BlockState readKnown(BlockPos pos) {
        var chunk = chunk(pos.getX() >> 4, pos.getZ() >> 4);
        return chunk == null ? null : chunk.getBlockState(pos);
    }

    @Override public BlockEntity getBlockEntity(BlockPos pos) {
        var chunk = chunk(pos.getX() >> 4, pos.getZ() >> 4);
        return chunk == null ? null : chunk.getBlockEntities().get(pos);
    }

    @Override public int getMinBuildHeight() { return minimum; }
    @Override public int getHeight() { return height; }
}
