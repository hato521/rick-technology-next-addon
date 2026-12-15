package cn.zzydd.ricktechnology.addon.network;

import cn.zzydd.ricktechnology.addon.parallel.UniverseCatalog;

/** Small wire/UI policy shared with the server. A visit bit never bypasses Travel's final checks. */
public final class UniverseSelectionPolicy {
    private UniverseSelectionPolicy() {}
    public static boolean validDimension(int ordinal) { return ordinal >= 0 && ordinal < 3; }
    public static boolean selectable(int dimension, int visitedMask) {
        return validDimension(dimension) && (dimension == 0 || (visitedMask & (1 << dimension)) != 0);
    }
    public static String error(UniverseCatalog.Entry entry, int dimension, int visitedMask) {
        if (!validDimension(dimension)) return "invalid_address";
        if (entry == null || !entry.exists()) return "missing";
        if (entry.blocked()) return "blocked";
        if (entry.state() == UniverseCatalog.State.DRAINING || entry.state() == UniverseCatalog.State.FAILED)
            return "stale_or_locked";
        return selectable(dimension, visitedMask) ? null : "unvisited";
    }
}
