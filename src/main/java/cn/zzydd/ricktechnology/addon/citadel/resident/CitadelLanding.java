package cn.zzydd.ricktechnology.addon.citadel.resident;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;

/** The Citadel sells a trip to the public overworld spawn, never an inferred
 * expedition origin. Work only in the small area already prepared by UniversePortals. */
final class CitadelLanding {
    static final int RADIUS = 10;
    private CitadelLanding() {}

    static BlockPos find(ServerLevel level, BlockPos spawn) {
        for (BlockPos cell : BlockPos.spiralAround(spawn, RADIUS, Direction.EAST, Direction.SOUTH)) {
            int x=cell.getX(), z=cell.getZ();
            if (level.getChunkSource().getChunkNow(x>>4,z>>4)==null) continue;
            // Prefer the configured Y. Nearby natural terrain can be higher or lower.
            if (clear(level,cell)) return cell.immutable();
            var surface=new BlockPos(x,level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,x,z),z);
            if (surface.getY()!=spawn.getY() && clear(level,surface)) return surface;
        }
        return null;
    }

    /** Leave footing for both sides of the vertical exit and recheck before the
     * real traversal. No block placement, floor creation or teleport fallback. */
    static boolean clear(ServerLevel level,BlockPos feet) {
        if (feet==null || feet.getY()<=level.getMinBuildHeight() || feet.getY()>level.getMaxBuildHeight()-3) return false;
        for (BlockPos foot : BlockPos.betweenClosed(feet.offset(-1,0,-1),feet.offset(1,0,1))) {
            if (!level.getWorldBorder().isWithinBounds(foot)
                    ||level.getChunkSource().getChunkNow(foot.getX()>>4,foot.getZ()>>4)==null) return false;
            var floor=foot.below();
            var ground=level.getBlockState(floor);
            if (!ground.isFaceSturdy(level,floor,Direction.UP) || !ground.getFluidState().isEmpty()
                    || ground.is(Blocks.MAGMA_BLOCK) || ground.is(Blocks.CACTUS)
                    || ground.is(BlockTags.CAMPFIRES) || ground.is(BlockTags.LEAVES)) return false;
            for (int y=0;y<3;y++) {
                var pos=foot.above(y);
                var state=level.getBlockState(pos);
                if (!state.isAir() && !state.is(Blocks.GRASS) && !state.is(Blocks.TALL_GRASS)
                        && !state.is(Blocks.FERN) && !state.is(Blocks.LARGE_FERN)) return false;
            }
        }
        return true;
    }
}
