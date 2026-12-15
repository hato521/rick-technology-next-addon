package cn.zzydd.ricktechnology.addon.core;

import java.util.function.IntSupplier;
import java.util.function.LongSupplier;

/** Ordered Y candidates only. The caller owns all terrain, collision and opening decisions. */
public final class HeightSearch {
    public static final int MAX_DISTANCE = 1024;
    private static final int FOOTING_WINDOW = 2;
    private static final long TIME_LIMIT_NS = 12_000_000L;

    public enum Fit { BLOCKED, OPEN, SUPPORTED, UNKNOWN }
    public interface Probe {
        boolean possible(int y);
        Fit check(int y);
        boolean missing();
    }

    public record Result(int y, int samples, int checks, String reason) {
        public boolean matched() { return reason.equals("matched"); }
        public boolean rejected() { return reason.equals("blocked"); }
    }
    private HeightSearch() {}

    /** The timer starts after native preparation. A timeout cannot prove a solid column. */
    public static Result search(int initial, int maximum, int distance, int attempts, int ticks,
                                Probe probe, IntSupplier clock, LongSupplier nanos) {
        int start = clock.getAsInt();
        long begin = nanos.getAsLong();
        int last = (int)Math.min(maximum, (long)initial + Math.min(MAX_DISTANCE, Math.max(0, distance)));
        int checks = 0, samples = 0;
        Integer open = null;
        String stop = "blocked";
        if (initial > maximum) return new Result(initial, 0, 0, "coordinate_limit");
        for (int y = initial; ; y++) {
            if (clock.getAsInt() - start >= ticks || nanos.getAsLong() - begin >= TIME_LIMIT_NS) {
                stop = "deadline";
                break;
            }
            samples++;
            boolean possible = probe.possible(y);
            if (probe.missing()) { stop = "chunk_not_ready"; break; }
            if (possible) {
                // Solid rows cost no exact attempts. The input itself always gets a free test.
                if (y != initial && checks >= attempts) { stop = "attempt_limit"; break; }
                if (y != initial) checks++;
                Fit fit = probe.check(y);
                if (fit == Fit.UNKNOWN || probe.missing()) { stop = "chunk_not_ready"; break; }
                if (fit != Fit.BLOCKED) {
                    if (y == initial || fit == Fit.SUPPORTED) return new Result(y, samples, checks, "matched");
                    if (open == null) open = y;
                }
            }
            // Never lose a proven exit while looking for nearby support.
            if (y == last || (open != null && y - open >= FOOTING_WINDOW)) break;
        }
        return open != null ? new Result(open, samples, checks, "matched")
                : new Result(initial, samples, checks, stop);
    }
}
