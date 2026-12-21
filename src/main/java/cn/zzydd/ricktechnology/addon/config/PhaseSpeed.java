package cn.zzydd.ricktechnology.addon.config;

/** Percentages are whole points. The server's existing personal load is independent of the bill. */
public record PhaseSpeed(int boostPercent, int boostSeconds, int slowPercent, int slowSeconds, int wallPercent) {
    public static final PhaseSpeed DEFAULTS = new PhaseSpeed(20, 5, 20, 5, 10);

    public PhaseSpeed {
        if (boostPercent < 0 || boostPercent > 100 || slowPercent < 0 || slowPercent > 100
                || wallPercent < 0 || wallPercent > 100 || boostSeconds < 0 || boostSeconds > 3600
                || slowSeconds < 0 || slowSeconds > 3600) throw new IllegalArgumentException("Invalid phase speed");
    }

    public int endTicks() { return (boostSeconds + slowSeconds) * 20; }

    /** Negative reduction grants a boost. Add wall drag during either segment, without changing load. */
    public double reduction(long load, boolean inside) {
        int t = (int)Math.max(0, Math.min(load, endTicks()));
        int boostTicks = boostSeconds * 20;
        double points = inside ? wallPercent : 0;
        if (t < boostTicks) points -= boostPercent * (1.0 - (double)t / boostTicks);
        else if (slowSeconds > 0) points += slowPercent * (double)(t - boostTicks) / (slowSeconds * 20);
        return points / 100.0;
    }
}
