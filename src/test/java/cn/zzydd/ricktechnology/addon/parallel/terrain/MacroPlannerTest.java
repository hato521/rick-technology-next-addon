package cn.zzydd.ricktechnology.addon.parallel.terrain;

import java.util.HashSet;

public final class MacroPlannerTest {
    public static void main(String[] args) {
        parameters(); centres(); fallback(); nearest(); geometry();
        System.out.println("PASS MACRO_PLANNER_PASS (pure geometry/planning only, not Forge or TPS)");
    }
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
    private static void parameters() {
        var p = MacroParameters.DEFAULT;
        check(p.regionSize() == 1536 && p.chance() == .35, "default density");
        check(p.craterDiameter().min() == 256 && p.craterDepth().max() == 64, "crater defaults");
        check(p.riftLength().max() == 896 && p.canopyHeight().min() == 40, "rift/canopy defaults");
    }
    private static void centres() {
        int occupied = 0, count = 0;
        for (int seed = 0; seed < 512; seed++) {
            var planner = new MacroPlanner(seed, MacroPlanner.Kind.RIFT, MacroParameters.DEFAULT, 29_999_984);
            for (int x = -8; x < 8; x++) for (int z = -8; z < 8; z++) {
                var site = planner.atRegion(x, z); count++;
                if (site == null) continue;
                occupied++;
                check(site.x() >= x * 1536L && site.x() < (x + 1L) * 1536, "x owns region");
                check(site.z() >= z * 1536L && site.z() < (z + 1L) * 1536, "z owns region");
                check(site.equals(planner.atRegion(x, z)), "determinism");
                check(site.span() >= 512 && site.span() <= 896, "rift length");
            }
        }
        check(Math.abs(occupied / (double)count - .35) < .008, "marginal density");
    }
    private static void fallback() {
        for (int seed = 0; seed < 100; seed++) {
            var shifted = new MacroPlanner(seed, MacroPlanner.Kind.CRATER, MacroParameters.DEFAULT, 16, -12345, 54513);
            var site = shifted.nearest(-12345, 54513).orElseThrow().site();
            check(site.x() >= -12361 && site.x() < -12329 && site.z() >= 54497 && site.z() < 54529,
                "small offset border contains a local site");
        }
        for (int seed = 0; seed < 500; seed++) for (double radius : new double[]{1, 16, 1448, 3072, 29_999_984}) {
            var planner = new MacroPlanner(seed, MacroPlanner.Kind.CRATER, MacroParameters.DEFAULT, radius);
            boolean any = false;
            if (radius < 3072) {
                for (int x = -2; x < 2; x++) for (int z = -2; z < 2; z++) {
                    var site = planner.atRegion(x, z);
                    if (site != null && site.x() >= -radius && site.x() < radius
                            && site.z() >= -radius && site.z() < radius) any = true;
                }
                check(any, "strong small-border guarantee");
            } else check(planner.fallback().isEmpty(), "large border has normal witness, no unnecessary fallback");
            planner.fallback().ifPresent(s -> {
                check(s.x() >= -radius && s.x() < radius && s.z() >= -radius && s.z() < radius, "fallback inside");
                check(planner.atRegion(s.regionX(), s.regionZ()).equals(s), "fallback replaces region");
            });
        }
    }
    private static void nearest() {
        for (int seed = 0; seed < 32; seed++) for (long x : new long[]{-10000, -1, 0, 29990000}) {
            long z = -x / 2;
            var planner = new MacroPlanner(seed, MacroPlanner.Kind.CUT, MacroParameters.DEFAULT, 1448);
            var nearest = planner.nearest(x, z).orElseThrow();
            check(nearest.candidatesChecked() <= 101, "constant query budget");
            double brute = Double.POSITIVE_INFINITY;
            long rx = Math.floorDiv(x, 1536), rz = Math.floorDiv(z, 1536);
            for (long a = rx - 8; a <= rx + 8; a++) for (long b = rz - 8; b <= rz + 8; b++) {
                var site = planner.atRegion(a, b);
                if (site != null) brute = Math.min(brute, Math.pow(site.x() - x, 2) + Math.pow(site.z() - z, 2));
            }
            check(nearest.distanceSquared() == brute, "exact nearest matches exhaustive local oracle");
        }
        check(new MacroPlanner(1, MacroPlanner.Kind.FLOOD, MacroParameters.DEFAULT, 1448).nearest(0, 0).isEmpty(),
            "global flood has no false centre");
    }
    private static void geometry() {
        for (int seed = 0; seed < 512; seed++) {
            var site = new MacroPlanner(seed, MacroPlanner.Kind.RIFT, MacroParameters.DEFAULT, 1).fallback().orElseThrow();
            check(MacroShape.column(site, site.x(), site.z()).affected(), "rift centre lies on its continuous axis");
        }
        for (var kind : MacroPlanner.Kind.values()) {
            if (kind == MacroPlanner.Kind.NONE || kind == MacroPlanner.Kind.FLOOD) continue;
            var p = new MacroPlanner(3, kind, MacroParameters.DEFAULT, 1);
            var site = p.fallback().orElseThrow();
            check(MacroShape.column(site, 0, 0).affected(), "representative centre " + kind);
            check(!MacroShape.column(site, 5000, 5000).affected(), "finite support " + kind);
            var seen = new HashSet<Long>();
            for (int cx = -2; cx <= 2; cx++) for (int cz = -2; cz <= 2; cz++) {
                var sites = p.intersecting(cx, cz);
                check(sites.contains(site), "continuous slice includes centre");
                for (int x = cx * 16; x < cx * 16 + 16; x++) for (int z = cz * 16; z < cz * 16 + 16; z++) {
                    check(seen.add(((long)x << 32) ^ (z & 0xffffffffL)), "no duplicate chunk samples");
                    check(MacroShape.column(site, x, z).equals(MacroShape.column(sites.get(sites.indexOf(site)), x, z)),
                        "world-coordinate continuity");
                }
            }
        }
    }
}
