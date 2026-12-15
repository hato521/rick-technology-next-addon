package cn.zzydd.ricktechnology.addon.parallel.terrain;

/** Continuous world-coordinate profiles. Sampling never depends on chunk order or adjacent data.
 * Material choice and height clipping belong to MacroTerrainTask, not this pure geometry layer. */
public final class MacroShape {
    private MacroShape() {}
    public record Column(int excavation, int rim, int crownBottom, int crownTop, boolean trunk) {
        public static final Column NONE = new Column(0, 0, 0, 0, false);
        public boolean affected() { return excavation > 0 || rim > 0 || crownTop > 0; }
    }
    public static Column column(MacroPlanner.Site site, long x, long z) {
        double dx = x - site.x(), dz = z - site.z();
        double cos = Math.cos(site.angle()), sin = Math.sin(site.angle());
        double u = dx * cos + dz * sin, v = -dx * sin + dz * cos;
        double phase = MacroPlanner.unit(site.seed() ^ 0xAF21L) * Math.PI * 2;
        return switch (site.kind()) {
            case CRATER -> crater(site, u, v, phase);
            case RIFT -> rift(site, u, v, phase);
            case CANOPY -> canopy(site, u, v, phase);
            case CUT -> cut(site, u, v);
            case COLLAPSE -> collapse(site, u, v, phase);
            default -> Column.NONE;
        };
    }
    private static Column crater(MacroPlanner.Site s, double u, double v, double phase) {
        double theta = Math.atan2(v, u);
        double edge = 1 + .07 * Math.sin(theta * 5 + phase) + .035 * Math.sin(theta * 9 - phase);
        double r = Math.hypot(u, v) / (s.span() * .5 * edge);
        if (r < 1) {
            int depth = (int)Math.round(s.depth() * Math.pow(1 - r * r, 1.35));
            return new Column(depth, 0, 0, 0, false);
        }
        double broken = .5 + .5 * Math.sin(theta * 11 + phase);
        int rim = r < 1.18 && broken > .25 ? (int)Math.round(12 * Math.sin((r - 1) / .18 * Math.PI) * broken) : 0;
        return rim == 0 ? Column.NONE : new Column(0, rim, 0, 0, false);
    }
    private static Column rift(MacroPlanner.Site s, double u, double v, double phase) {
        double along = Math.abs(u) / (s.span() * .5);
        if (along >= 1) return Column.NONE;
        double bend = s.width() * .7 * Math.sin(u / s.span() * Math.PI * 3 + phase)
            + s.width() * .22 * Math.sin(u / s.span() * Math.PI * 7 - phase);
        double half = s.width() * .5 * Math.sqrt(1 - along * along);
        double lateral = Math.abs(v - bend);
        if (lateral >= half) return Column.NONE;
        double shoulder = Math.min(1, (half - lateral) / 3);
        int depth = (int)Math.round(s.depth() * shoulder * Math.sqrt(1 - along * along));
        return new Column(depth, 0, 0, 0, false);
    }
    private static Column cut(MacroPlanner.Site s, double u, double v) {
        boolean cylinder = (s.seed() & 1) == 0;
        boolean inside = cylinder ? u * u + v * v <= s.span() * (double)s.span() * .25
            : Math.abs(u) <= s.span() * .5 && Math.abs(v) <= s.span() * .35;
        return inside ? new Column(s.depth(), 0, 0, 0, false) : Column.NONE;
    }
    private static Column collapse(MacroPlanner.Site s, double u, double v, double phase) {
        double theta = Math.atan2(v, u);
        double edge = 1 + .09 * Math.sin(theta * 7 + phase) + .04 * Math.sin(theta * 13);
        double r = Math.hypot(u, v) / (s.span() * .5 * edge);
        if (r >= 1) return Column.NONE;
        // Broad exposed shaft plus concentric broken terraces, not an explosion simulation.
        int terrace = Math.min(4, (int)(r * 5));
        int depth = (int)Math.round(s.depth() * (1 - .17 * terrace));
        return new Column(depth, 0, 0, 0, false);
    }
    private static Column canopy(MacroPlanner.Site s, double u, double v, double phase) {
        double r = Math.hypot(u, v) / (s.span() * .5);
        double edge = 1 + .04 * Math.sin(Math.atan2(v, u) * 9 + phase);
        if (r >= edge) return Column.NONE;
        double dome = Math.sqrt(Math.max(0, 1 - r * r / (edge * edge)));
        int top = Math.max(1, (int)Math.round(s.height() * (.72 + .28 * dome)));
        int bottom = Math.max(1, top - (int)Math.round(7 + 7 * dome));
        // Thick connected trunks on a global site-local lattice, cut only at the forest edge.
        double su = u - Math.rint(u / 56) * 56, sv = v - Math.rint(v / 56) * 56;
        boolean trunk = r < .85 && su * su + sv * sv < 49;
        return new Column(0, 0, bottom, top, trunk);
    }
}
