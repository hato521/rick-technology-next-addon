package cn.zzydd.ricktechnology.addon.client;

/** Bounded clock for the standalone upgrade item. */
public final class EnergyCoreShape {
    private EnergyCoreShape(){}
    /** Periodic, bounded time for texture drift; no world or ItemStack mutation. */
    public static float phase(double seconds){return (float)(seconds-Math.floor(seconds/24)*24);}
}
