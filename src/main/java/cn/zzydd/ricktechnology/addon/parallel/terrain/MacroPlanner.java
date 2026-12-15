package cn.zzydd.ricktechnology.addon.parallel.terrain;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/** Pure, bounded, order-independent centre planning. No world, registry, chunks or tickets.
 *
 * A tile contains a power-of-two square of regions. A seeded permutation selects floor(p*N)
 * or ceil(p*N) distinct regions, with expectation p*N; each region has marginal probability p.
 * The tile is the smallest whose expected occupancy is >= 1, so it has 1..4 centres.
 * Region gates are deliberately stratified, NOT independent Bernoulli trials. This retains
 * the specified per-region 35% probability and at-most-one centre, while making both the
 * exact border-empty fallback and nearest search bounded even at a world-sized border.
 * A fallback replaces its region's ordinary candidate (if outside the border), never adds a
 * second centre in one region. Seeds/sampling version are part of the saved generation contract. */
public final class MacroPlanner {
    public static final int VERSION = 1;
    public enum Kind { NONE, CRATER, RIFT, CANOPY, CUT, COLLAPSE, FLOOD }
    public record Site(long regionX, long regionZ, long x, long z, Kind kind, long seed,
                       int span, int width, int depth, int height, double angle, boolean fallback) {}
    public record Nearest(Site site, double distanceSquared, int candidatesChecked) {}
    private final long seed;
    private final Kind kind;
    private final MacroParameters parameters;
    private final long tileSide, tileBlocks, slots;
    private final Site fallback;

    /** borderRadius is the saved generation radius, not a later mutable border setting. */
    public MacroPlanner(long seed, Kind kind, MacroParameters parameters, double borderRadius) {
        this(seed, kind, parameters, borderRadius, 0, 0);
    }
    public MacroPlanner(long seed, Kind kind, MacroParameters parameters, double borderRadius, int centerX, int centerZ) {
        if (kind == null || parameters == null || !Double.isFinite(borderRadius)
                || borderRadius < 1 || borderRadius > 29_999_984)
            throw new IllegalArgumentException("Invalid macro generation identity");
        this.seed = seed; this.kind = kind; this.parameters = parameters;
        long side = 1;
        // Below one-in-2^40, a tile exceeds the entire legal Minecraft world. Use a sparse
        // bounded tile instead of shifting into overflow; fallback still examines all four
        // world-intersecting tiles exactly. Such tiny values do not cause a world scan.
        while (parameters.chance() > 0 && side < (1L << 20) && side * side * parameters.chance() < 1) side <<= 1;
        tileSide = side; slots = side * side; tileBlocks = side * parameters.regionSize();
        // Keep the seeded region grid in absolute coordinates. Only the guaranteed local site
        // depends on the portion of the world inside the first portal's border.
        long x0 = Math.max(-29_999_984, (long)Math.ceil(centerX - borderRadius));
        long z0 = Math.max(-29_999_984, (long)Math.ceil(centerZ - borderRadius));
        long x1 = Math.min(29_999_984, (long)Math.ceil(centerX + borderRadius));
        long z1 = Math.min(29_999_984, (long)Math.ceil(centerZ + borderRadius));
        fallback = local() && x0 < x1 && z0 < z1 && emptyBorder(x0, z0, x1, z1)
            ? fallback(x0, z0, x1, z1) : null;
    }
    public Kind kind() { return kind; }
    public MacroParameters parameters() { return parameters; }
    public Optional<Site> fallback() { return Optional.ofNullable(fallback); }
    public boolean local() { return kind != Kind.NONE && kind != Kind.FLOOD; }

    /** At most 25 tiles / 100 candidates, independent of border size and distance from spawn.
     * Every tile has a centre, so a centre in this tile is at most sqrt(2)*tileBlocks away;
     * any tile beyond the surrounding 5x5 is at least 2*tileBlocks away. */
    public Optional<Nearest> nearest(long x, long z) {
        if (!local()) return Optional.empty();
        Site best = fallback;
        double distance = best == null ? Double.POSITIVE_INFINITY : distance(best, x, z);
        int checked = best == null ? 0 : 1;
        if (parameters.chance() > 0) {
            long tx = Math.floorDiv(x, tileBlocks), tz = Math.floorDiv(z, tileBlocks);
            for (long dz = -2; dz <= 2; dz++) for (long dx = -2; dx <= 2; dx++) {
                for (Site site : tile(tx + dx, tz + dz)) {
                    if (replaced(site)) continue;
                    checked++;
                    double next = distance(site, x, z);
                    if (next < distance || next == distance && order(site, best) < 0) {
                        best = site; distance = next;
                    }
                }
            }
        }
        return best == null ? Optional.empty() : Optional.of(new Nearest(best, distance, checked));
    }

    /** Intersecting centres only. Max reach <= 6 regions, so <= 196 region tests per chunk.
     * Chunk and site bounds are inclusive; no neighbouring chunk is ever inspected. */
    public List<Site> intersecting(int chunkX, int chunkZ) {
        if (!local()) return List.of();
        long minX = (long)chunkX * 16, minZ = (long)chunkZ * 16;
        int reach = parameters.maximumReach(), size = parameters.regionSize();
        long rx0 = Math.floorDiv(minX - reach, size), rx1 = Math.floorDiv(minX + 15 + reach, size);
        long rz0 = Math.floorDiv(minZ - reach, size), rz1 = Math.floorDiv(minZ + 15 + reach, size);
        var result = new ArrayList<Site>();
        for (long rz = rz0; rz <= rz1; rz++) for (long rx = rx0; rx <= rx1; rx++) {
            Site site = atRegion(rx, rz);
            if (site != null && site.x() + reach >= minX && site.x() - reach <= minX + 15
                    && site.z() + reach >= minZ && site.z() - reach <= minZ + 15) result.add(site);
        }
        result.sort(Comparator.comparingLong(Site::regionX).thenComparingLong(Site::regionZ));
        return List.copyOf(result);
    }

    public Site atRegion(long regionX, long regionZ) {
        if (!local()) return null;
        if (fallback != null && fallback.regionX() == regionX && fallback.regionZ() == regionZ) return fallback;
        if (parameters.chance() == 0) return null;
        for (Site site : tile(Math.floorDiv(regionX, tileSide), Math.floorDiv(regionZ, tileSide)))
            if (site.regionX() == regionX && site.regionZ() == regionZ) return site;
        return null;
    }

    private List<Site> tile(long tx, long tz) {
        long salt = mix(seed ^ mix(tx + 0x632BE59BD9B4E019L) ^ mix(tz + 0x94D049BB133111EBL));
        double expected = slots * parameters.chance();
        int count = (int)expected + (unit(salt ^ 0x6845L) < expected - Math.floor(expected) ? 1 : 0);
        var result = new ArrayList<Site>(count);
        long mask = slots - 1, multiplier = mix(salt ^ 0xA511L) | 1L, offset = mix(salt ^ 0xB371L);
        for (int index = 0; index < count; index++) {
            // An odd affine map is a bijection modulo this power-of-two slot count.
            long slot = (index * multiplier + offset) & mask;
            long rx = tx * tileSide + slot % tileSide, rz = tz * tileSide + slot / tileSide;
            long local = mix(seed ^ mix(rx + 0x51EAFL) ^ mix(rz + 0x71CAFL));
            long x = rx * parameters.regionSize() + bounded(local, parameters.regionSize());
            long z = rz * parameters.regionSize() + bounded(local ^ 0xAA55L, parameters.regionSize());
            result.add(site(rx, rz, x, z, local, false));
        }
        return result;
    }

    private boolean emptyBorder(long x0, long z0, long x1, long z1) {
        if (parameters.chance() == 0) return true;
        // Two tile widths always contain a whole tile, even when the wall is offset.
        // Otherwise the clipped square spans at most five tiles per axis.
        if (Math.min(x1 - x0, z1 - z0) >= 2 * tileBlocks && slots * parameters.chance() >= 1) return false;
        long lastX = Math.floorDiv(x1 - 1, tileBlocks), lastZ = Math.floorDiv(z1 - 1, tileBlocks);
        for (long tz = Math.floorDiv(z0, tileBlocks); tz <= lastZ; tz++)
            for (long tx = Math.floorDiv(x0, tileBlocks); tx <= lastX; tx++)
                for (Site site : tile(tx, tz))
                    if (site.x() >= x0 && site.x() < x1 && site.z() >= z0 && site.z() < z1) return false;
        return true;
    }
    private Site fallback(long x0, long z0, long x1, long z1) {
        long x = x0 + Math.floorMod(mix(seed ^ 0xFA11BAC1L), x1 - x0);
        long z = z0 + Math.floorMod(mix(seed ^ 0xFA11BAC2L), z1 - z0);
        return site(Math.floorDiv(x, parameters.regionSize()), Math.floorDiv(z, parameters.regionSize()),
            x, z, mix(seed ^ 0xFA11BAC3L), true);
    }
    private boolean replaced(Site site) {
        return fallback != null && fallback.regionX() == site.regionX() && fallback.regionZ() == site.regionZ();
    }
    private Site site(long rx, long rz, long x, long z, long salt, boolean forced) {
        int span = 0, width = 0, depth = 0, height = 0;
        switch (kind) {
            case CRATER -> { span = parameters.craterDiameter().choose(salt); depth = parameters.craterDepth().choose(salt ^ 1); }
            case RIFT -> { span = parameters.riftLength().choose(salt); width = parameters.riftWidth().choose(salt ^ 1); depth = parameters.riftDepth().choose(salt ^ 2); }
            case CANOPY -> { span = parameters.canopyDiameter().choose(salt); height = parameters.canopyHeight().choose(salt ^ 1); }
            case CUT -> { span = parameters.cutWidth().choose(salt); width = span; depth = parameters.cutDepth().choose(salt ^ 1); }
            case COLLAPSE -> { span = parameters.collapseDiameter().choose(salt); depth = parameters.collapseDepth().choose(salt ^ 1); }
            default -> throw new IllegalStateException("Not a local macro");
        }
        return new Site(rx, rz, x, z, kind, salt, span, width, depth, height, unit(salt ^ 0xA116L) * Math.PI * 2, forced);
    }
    private static int order(Site left, Site right) {
        if (right == null) return -1;
        int x = Long.compare(left.x(), right.x()); return x != 0 ? x : Long.compare(left.z(), right.z());
    }
    private static double distance(Site site, long x, long z) {
        double dx = (double)site.x() - x, dz = (double)site.z() - z; return dx * dx + dz * dz;
    }
    public static long mix(long value) {
        value = (value ^ value >>> 30) * 0xBF58476D1CE4E5B9L;
        value = (value ^ value >>> 27) * 0x94D049BB133111EBL;
        return value ^ value >>> 31;
    }
    public static int bounded(long seed, int bound) { return (int)Math.floorMod(mix(seed), (long)bound); }
    public static double unit(long seed) { return (mix(seed) >>> 11) * 0x1.0p-53; }
}
