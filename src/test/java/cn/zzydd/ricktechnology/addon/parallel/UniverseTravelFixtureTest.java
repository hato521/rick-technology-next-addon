package cn.zzydd.ricktechnology.addon.parallel;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.portal.PortalShape;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;

/** Native portal-shape regression in a small block view; not a Forge/server acceptance test. */
public final class UniverseTravelFixtureTest {
    public static void main(String[] args) {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        BlocksView view = new BlocksView();
        BlockPos entrance = new BlockPos(80, 100, 80);
        UniverseTravelRuntimeProbe.portal(view.level, entrance);
        require(view.state(entrance).is(Blocks.NETHER_PORTAL), "Fixture entrance survived construction");
        require(new PortalShape(view.level, entrance, Direction.Axis.X).isComplete(), "Complete 2x3 native portal");
        require(view.blocks.values().stream().filter(state -> state.is(Blocks.NETHER_PORTAL)).count() == 6,
            "All six portal blocks survived neighbor shape updates");
        // Ensure this view actually applies the native destruction rule, rather than ignoring updates.
        view.set(entrance.below(), Blocks.AIR.defaultBlockState(), 3);
        require(view.blocks.values().stream().noneMatch(state -> state.is(Blocks.NETHER_PORTAL)),
            "Removing the base destroys the portal through native updateShape");
        System.out.println("PASS travel fixture: portal frame ordering, six live blocks, native destruction");
    }

    private static final class BlocksView {
        final Map<BlockPos, BlockState> blocks = new HashMap<>();
        final LevelAccessor level = (LevelAccessor) Proxy.newProxyInstance(LevelAccessor.class.getClassLoader(),
            new Class<?>[] {LevelAccessor.class}, (proxy, method, args) -> switch (method.getName()) {
                case "getBlockState" -> state((BlockPos) args[0]);
                case "getMinBuildHeight" -> -64;
                case "getHeight" -> 384;
                case "setBlock" -> set((BlockPos) args[0], (BlockState) args[1], (int) args[2]);
                default -> throw new AssertionError("Unexpected block-view operation: " + method.getName());
            });
        BlockState state(BlockPos pos) { return blocks.getOrDefault(pos, Blocks.AIR.defaultBlockState()); }
        boolean set(BlockPos pos, BlockState replacement, int flags) {
            if (state(pos) == replacement) return false;
            blocks.put(pos.immutable(), replacement);
            if ((flags & 16) == 0) {
                for (Direction direction : Direction.values()) {
                    BlockPos neighbor = pos.relative(direction);
                    BlockState state = state(neighbor);
                    if (state.is(Blocks.NETHER_PORTAL)) {
                        BlockState updated = state.updateShape(direction.getOpposite(), replacement, level, neighbor, pos);
                        if (updated != state) set(neighbor, updated, flags);
                    }
                }
            }
            return true;
        }
    }
    private static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
