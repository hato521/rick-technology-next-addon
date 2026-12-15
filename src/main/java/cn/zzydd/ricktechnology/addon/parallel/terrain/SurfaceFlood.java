package cn.zzydd.ricktechnology.addon.parallel.terrain;

import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/** Conservative top-down exposed-column fill; no connectivity search or neighbour reads.
 * A waterlogged roof is still a roof. FluidState alone must NOT classify it as an open column. */
public final class SurfaceFlood {
    public record Step(BlockState state, boolean exposedBelow) {}
    private SurfaceFlood() {}
    public static Step step(BlockState before, int y, int height, boolean exposed) {
        if (!exposed) return new Step(before, false);
        if (before.isAir()) return new Step(y < height ? Blocks.WATER.defaultBlockState() : before, true);
        if (before.is(Blocks.WATER)) return new Step(before, true);
        if (y < height && before.hasProperty(BlockStateProperties.WATERLOGGED))
            return new Step(before.setValue(BlockStateProperties.WATERLOGGED, true), false);
        return new Step(before, false);
    }
}
