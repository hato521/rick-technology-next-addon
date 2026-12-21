package cn.zzydd.ricktechnology.addon.citadel.map;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.StairsShape;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;

/** Check the actual packaged blueprint, including access after the barrel occupies its cell. */
public final class ReturnSitesTest {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var sites = ReturnSites.all();
        require(sites.size() == 40, "site count");
        Set<ChunkPos> chunks = new HashSet<>();
        Set<BlockPos> barrels = new HashSet<>();
        int[] elevated = new int[4];
        for (int i = 0; i < sites.size(); i++) {
            var site = sites.get(i);
            var pos = site.barrel();
            var facing = site.facing();
            var chunk = new ChunkPos(pos);
            require(site.dome() == i / 10 && CitadelMap.district(pos) == site.dome(), "district " + site);
            require(chunks.add(chunk) && facing.getAxis().isHorizontal(), "separate chunk and horizontal face " + site);
            require(site.approach().equals(pos.relative(facing)), "front " + site);
            require(pos.distSqr(CitadelMap.RETURN_BLOCK) >= 30 * 30, "plaza " + site);
            for (BlockPos other : barrels) {
                int dx = other.getX() - pos.getX(), dz = other.getZ() - pos.getZ();
                require(dx * dx + dz * dz >= 12 * 12, "adjacent candidates " + other + " and " + site);
            }
            barrels.add(pos);
            if (pos.getY() > CitadelMap.RETURN_BLOCK.getY()) elevated[site.dome()]++;
            var wall = pos.relative(facing.getOpposite());
            require(chunk.equals(new ChunkPos(wall)), "wall chunk " + site);
            support(wall, facing);
            support(wall.above(), facing);
            for (int step = 0; step <= 2; step++) {
                BlockPos feet = pos.relative(facing, step);
                require(chunk.equals(new ChunkPos(feet)), "approach chunk " + site);
                require(air(feet) && air(feet.above()), "blocked " + feet);
                support(feet.below(), Direction.UP);
            }
        }
        for (int count : elevated) require(count > 0 && count < 10, "street and upper levels in each dome");

        // Deliberately close all forty positions at once. Preserve access to every other reachable cell.
        var original = reachable(Set.of());
        require(original.containsAll(barrels), "inaccessible barrel");
        original.removeAll(barrels);
        var occupied = reachable(barrels);
        require(occupied.equals(original), "barrel cut off a passage");
        for (var site : sites) {
            require(occupied.contains(site.approach()) && occupied.contains(site.approach().relative(site.facing())),
                "unreachable approach " + site);
        }
        System.out.println("PASS ReturnSitesTest sites=" + sites.size() + " chunks=" + chunks.size()
            + " otherReachable=" + occupied.size());
    }

    private static boolean air(BlockPos pos) {
        return CitadelMap.contains(pos) && CitadelMap.baseline(pos).is(Blocks.AIR);
    }

    private static void support(BlockPos pos, Direction face) {
        var state = CitadelMap.baseline(pos);
        require(CitadelMap.contains(pos) && state.isFaceSturdy(EmptyBlockGetter.INSTANCE, pos, face)
            && state.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, pos), "support " + pos);
    }

    // Four cardinal moves only. No jumps, falls, ladders, door changes or diagonal shortcuts.
    private static Set<BlockPos> reachable(Set<BlockPos> blocked) {
        Set<BlockPos> seen = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        queue.add(CitadelMap.RETURN_BLOCK);
        seen.add(CitadelMap.RETURN_BLOCK);
        while (!queue.isEmpty()) {
            var pos = queue.removeFirst();
            for (Direction dir : Direction.Plane.HORIZONTAL) {
                var next = pos.relative(dir);
                for (int dy = -1; dy <= 1; dy++) {
                    BlockPos to = next.above(dy);
                    if (seen.contains(to) || blocked.contains(to) || !air(to) || !air(to.above())) continue;
                    if (dy == 0) {
                        if (!floor(pos, dir) || !floor(to, dir.getOpposite())) continue;
                    } else {
                        var lower = dy > 0 ? pos : to;
                        var higher = dy > 0 ? to : pos;
                        var up = dy > 0 ? dir : dir.getOpposite();
                        if (!air(lower.above(2)) || !floor(lower, up) || !stair(higher.below(), up)) continue;
                    }
                    if (seen.add(to)) queue.addLast(to);
                }
            }
        }
        return seen;
    }

    private static boolean floor(BlockPos pos, Direction direction) {
        var below = pos.below();
        return CitadelMap.contains(below) && (stair(below, direction)
            || CitadelMap.baseline(below).isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, below));
    }

    private static boolean stair(BlockPos pos, Direction direction) {
        var state = CitadelMap.baseline(pos);
        return state.getBlock() instanceof StairBlock && state.getValue(StairBlock.FACING) == direction
            && state.getValue(StairBlock.HALF) == Half.BOTTOM && state.getValue(StairBlock.SHAPE) == StairsShape.STRAIGHT;
    }

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
