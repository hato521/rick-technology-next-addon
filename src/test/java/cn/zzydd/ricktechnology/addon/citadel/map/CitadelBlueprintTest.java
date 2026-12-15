package cn.zzydd.ricktechnology.addon.citadel.map;

import cn.zzydd.ricktechnology.addon.citadel.CitadelAccess;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;

public final class CitadelBlueprintTest {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        CitadelBlueprint blueprint = CitadelBlueprint.bundled();
        require(CitadelMap.chunkPositions().size() == 597, "footprint chunk count");
        require(CitadelMap.contains(0, 199, 54) && CitadelMap.contains(0, 260, 0), "central dome and landing");
        require(CitadelMap.district(new BlockPos(0, 199, 54)) == 0, "central district");
        require(CitadelMap.district(new BlockPos(145, 199, -311)) == 1, "commercial district");
        require(CitadelMap.district(new BlockPos(-296, 199, -46)) == 2, "Morty district");
        require(CitadelMap.district(new BlockPos(216, 199, 253)) == 3, "industrial district");
        require(CitadelMap.contains(-346, 199, -68), "unroofed approved road");
        for (BlockPos pos : BlockPos.betweenClosed(13, 215, -6, 21, 223, 2)) {
            require(CitadelMap.contains(pos) && CitadelMap.baseline(pos).isAir(), "parliament upper passage");
        }
        for (BlockPos pos : new BlockPos[]{new BlockPos(-346, 203, -68), new BlockPos(107, 203, -244),
                                           new BlockPos(180, 203, 204)}) {
            require(CitadelMap.contains(pos) && CitadelMap.baseline(pos).isAir(), "satellite passage");
        }
        for (BlockPos pos : new BlockPos[]{new BlockPos(-11, 284, -14), new BlockPos(-11, 284, -15),
                new BlockPos(10, 280, -5), new BlockPos(11, 280, -5), new BlockPos(241, 200, 239),
                new BlockPos(241, 200, 240), new BlockPos(241, 200, 242)}) {
            require(CitadelMap.contains(pos) && CitadelMap.baseline(pos).isAir(), "reported clear interior " + pos);
        }
        require(CitadelMap.baseline(new BlockPos(-11, 289, -14)).is(Blocks.CYAN_STAINED_GLASS)
            && CitadelMap.baseline(new BlockPos(10, 289, -5)).is(Blocks.SMOOTH_QUARTZ), "original dome states");
        require(CitadelMap.baseline(new BlockPos(-13, 287, -15)).is(Blocks.CYAN_STAINED_GLASS)
            && CitadelMap.baseline(new BlockPos(10, 288, -5)).is(Blocks.SMOOTH_QUARTZ), "measured parliament roof gap");
        require(CitadelMap.baseline(new BlockPos(239, 200, 240)).isAir()
            && CitadelMap.baseline(new BlockPos(243, 200, 240)).isAir()
            && CitadelMap.baseline(new BlockPos(241, 198, 243)).is(Blocks.SMOOTH_STONE), "removed shaft and level deck");
        for (int y = 224; y <= 226; y++) {
            require(CitadelMap.baseline(new BlockPos(241, y, 243)).is(Blocks.CYAN_STAINED_GLASS), "industrial roof cap");
        }
        require(CitadelMap.baseline(new BlockPos(241, 227, 243)).is(Blocks.BARRIER)
            && !CitadelMap.withinBoundary(new BlockPos(241, 228, 243)), "outer wall follows industrial cap");
        BlockPos outerSkin = new BlockPos(16, 288, -2);
        require(CitadelMap.contains(outerSkin.below()) && CitadelMap.baseline(outerSkin.below()).is(Blocks.CYAN_STAINED_GLASS)
            && !CitadelMap.contains(outerSkin) && CitadelMap.baseline(outerSkin).is(Blocks.BARRIER)
            && !CitadelMap.contains(outerSkin.above()) && CitadelMap.baseline(outerSkin.above()).isAir(),
            "outer roof glass, exterior barrier, then void");
        require(CitadelMap.withinBoundary(outerSkin) && !CitadelMap.withinBoundary(outerSkin.above()), "recall starts past the outer barrier");
        require(CitadelAccess.bound(CitadelDimension.KEY, 16.5, 219, -1.5).x == 16.5
            && CitadelAccess.bound(CitadelDimension.KEY, 16.5, 289, -1.5).equals(CitadelMap.RETURN_POS),
            "legitimate passage and roof escape route");
        require(!CitadelMap.contains(-180, 199, 230) && !CitadelMap.contains(0, 297, 0)
            && !CitadelMap.contains(0, -61, 54), "inter-dome gap, above roof and below city");
        require(CitadelMap.baseline(CitadelMap.RETURN_BLOCK.below()).is(Blocks.GLOWSTONE)
            && CitadelMap.baseline(CitadelMap.RETURN_BLOCK).isAir()
            && CitadelMap.baseline(CitadelMap.RETURN_BLOCK.above()).isAir(), "unaltered three-block landing");
        require(CitadelMap.baseline(new BlockPos(0, -61, 54)).isAir(), "flat test floor excluded");
        require(CitadelMap.baseline(new BlockPos(900, 198, 900)).isAir(), "far void");
        var fountain = CitadelMap.baseline(new BlockPos(-23, 202, 26));
        require(fountain.is(Blocks.WATER) && fountain.getValue(LiquidBlock.LEVEL) == 1, "flowing fountain state");
        var returnTemplate = CitadelMap.chunk(new ChunkPos(CitadelMap.RETURN_BLOCK));
        require(returnTemplate.hasSection(12) && !returnTemplate.hasSection(-4)
            && returnTemplate.state(0, 198, 54 & 15).is(Blocks.GLOWSTONE), "absolute template section heights");
        var voidTemplate = CitadelMap.chunk(new ChunkPos(50, 50));
        require(!voidTemplate.hasSection(12) && voidTemplate.state(0, 198, 0).isAir(), "real off-map void template");

        int original = 0, barriers = 0, allowed = 0;
        for (var pos : CitadelMap.chunkPositions()) {
            var template = blueprint.chunk(pos.x, pos.z);
            for (int y = CitadelBlueprint.MIN_Y; y < CitadelBlueprint.MIN_Y + CitadelBlueprint.HEIGHT; y++) {
                for (int localZ = 0; localZ < 16; localZ++) for (int localX = 0; localX < 16; localX++) {
                    var state = template.state(localX, y, localZ);
                    boolean inside = template.contains(localX, y, localZ);
                    if (inside) allowed++;
                    if (state.is(Blocks.BARRIER)) {
                        require(!inside, "barrier must be outside the fixed legal volume");
                        barriers++;
                    } else if (!state.isAir()) {
                        require(inside && !state.hasBlockEntity(), "original block must remain in legal volume");
                        original++;
                    }
                }
            }
        }
        require(original == 3_011_747 && barriers == 404_960 && allowed == 6_873_642, "blueprint semantic totals");
        System.out.println("PASS CitadelBlueprintTest original=" + original + " barriers=" + barriers + " mask=" + allowed);
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
