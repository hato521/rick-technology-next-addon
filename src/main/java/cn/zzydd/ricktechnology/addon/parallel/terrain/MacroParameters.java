package cn.zzydd.ricktechnology.addon.parallel.terrain;

/** Immutable generation inputs. Persist with the universe, never read live configuration per chunk.
 * Linked: MacroPlanner (centres), MacroShape (columns), MacroTerrainTask (unpublished sections).
 * This type deliberately has no Minecraft/world dependencies. */
public record MacroParameters(int regionSize, double chance, Range craterDiameter, Range craterDepth,
        Range riftLength, Range riftWidth, Range riftDepth, Range canopyDiameter, Range canopyHeight,
        Range cutWidth, Range cutDepth, Range collapseDiameter, Range collapseDepth) {
    public static final MacroParameters DEFAULT = new MacroParameters(1536, .35,
        new Range(256, 384), new Range(40, 64), new Range(512, 896), new Range(24, 48),
        new Range(48, 96), new Range(256, 384), new Range(40, 64), new Range(160, 256),
        new Range(48, 96), new Range(192, 320), new Range(48, 96));

    public MacroParameters {
        if (regionSize < 256 || regionSize > 65536 || !Double.isFinite(chance)
                || chance < 0 || chance > 1)
            throw new IllegalArgumentException("Invalid macro region/density");
        for (Range range : new Range[]{craterDiameter, craterDepth, riftLength, riftWidth, riftDepth,
                canopyDiameter, canopyHeight, cutWidth, cutDepth, collapseDiameter, collapseDepth}) {
            if (range == null || range.max() > 4096) throw new IllegalArgumentException("Invalid macro size");
        }
        if (maximumReach(craterDiameter, riftLength, riftWidth, canopyDiameter, cutWidth,
                collapseDiameter) > regionSize * 6)
            throw new IllegalArgumentException("Macro reach exceeds bounded neighbourhood");
    }

    public int maximumReach() {
        return maximumReach(craterDiameter, riftLength, riftWidth, canopyDiameter, cutWidth, collapseDiameter);
    }
    private static int maximumReach(Range crater, Range rift, Range width, Range canopy, Range cut, Range collapse) {
        return Math.max((int)Math.ceil((rift.max() + width.max()) * .6),
            (int)Math.ceil(Math.max(Math.max(crater.max(), canopy.max()), Math.max(cut.max(), collapse.max())) * .8));
    }

    public record Range(int min, int max) {
        public Range {
            if (min < 1 || max < min || max > 4096) throw new IllegalArgumentException("Invalid macro range");
        }
        public int choose(long seed) { return min + MacroPlanner.bounded(seed, max - min + 1); }
    }
}
