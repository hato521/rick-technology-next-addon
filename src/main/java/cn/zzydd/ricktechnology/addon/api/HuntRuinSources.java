package cn.zzydd.ricktechnology.addon.api;

import java.util.function.LongFunction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Optional fixtures supplied by the hunt during common setup, after its registries are ready.
 * The planner places them only in newly generated ruins; copied originals become ordinary decoration. */
public record HuntRuinSources(Block relay, Block panel, LongFunction<ItemStack> laboratoryReward) {
    private static HuntRuinSources installed;

    public static void register(HuntRuinSources sources) { installed = sources; }
    /** Null in a main-addon-only installation. */
    public static HuntRuinSources installed() { return installed; }

    public BlockState mirrorDecoration(BlockState state) {
        if (state.is(relay)) return Blocks.CUT_COPPER.defaultBlockState();
        if (state.is(panel)) return Blocks.SMOOTH_STONE.defaultBlockState();
        return state;
    }
}
