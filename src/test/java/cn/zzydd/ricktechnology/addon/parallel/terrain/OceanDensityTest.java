package cn.zzydd.ricktechnology.addon.parallel.terrain;

import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadType;

public final class OceanDensityTest {
    public static void main(String[] args) {
        net.minecraft.SharedConstants.tryDetectVersion(); net.minecraft.server.Bootstrap.bootStrap();
        var placement = new RandomSpreadStructurePlacement(32, 5, RandomSpreadType.LINEAR, 10387313);
        int extraRegions = 0, total = 0;
        for (int rx = -50; rx < 50; rx++) for (int rz = -25; rz < 25; rz++) {
            var base = placement.getPotentialStructureChunk(12345L, rx * 32, rz * 32);
            int found = 0;
            for (int x = 0; x < 32; x++) for (int z = 0; z < 32; z++) {
                boolean selected = OceanStructureDensity.additionalCandidate(8754, 32, 5, base.x, base.z,
                    rx * 32 + x, rz * 32 + z, 1.25);
                if (selected) {
                    found++;
                    check(x < 27 && z < 27, "native placement separation");
                    check(rx * 32 + x != base.x || rz * 32 + z != base.z, "no normal candidate duplicate");
                }
            }
            check(found <= 1, "at most one 25% supplement per region");
            extraRegions += found; total++;
        }
        check(Math.abs(extraRegions / (double)total - .25) < .025, "one-quarter candidate increase");
        var base = placement.getPotentialStructureChunk(3, 0, 0);
        int full = 0;
        for (int x = 0; x < 32; x++) for (int z = 0; z < 32; z++) {
            check(!OceanStructureDensity.additionalCandidate(4, 32, 5, base.x, base.z, x, z, 1), "multiplier one disables extras");
            if (OceanStructureDensity.additionalCandidate(4, 32, 5, base.x, base.z, x, z, 4)) full++;
        }
        check(full == 3, "multiplier four adds three unique opportunities");
        check(!OceanStructureDensity.additionalCandidate(1, 1, 0, 0, 0, 0, 0, 4), "one-slot placement cannot duplicate");
        System.out.println("PASS OCEAN_DENSITY_PASS extra=" + extraRegions + "/" + total
            + " (candidate arithmetic only; actual ocean biome/native structure acceptance needs Forge)");
    }
    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
