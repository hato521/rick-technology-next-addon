package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.Diagnostics;

/** Quiet mode must not start a clock/sample/session, including after a live debug toggle. */
public final class PortalPreparationTraceTest {
    public static void main(String[] args) throws Exception {
        try {
            cn.zzydd.mcmod.rick_technology.Diagnostics.setDebug(false);
            var quiet = PortalPreparationTrace.begin(1);
            check(quiet == PortalPreparationTrace.begin(2) && quiet == PortalPreparationTrace.begin(),
                "quiet mode shares an inert object, no per-request diagnostic session");
            check(PortalPreparationTrace.startTime() == 0, "quiet preparation starts no timer");
            check(field(quiet, "initial") == null && (long)field(quiet, "start") == 0, "no quiet baseline");
            quiet.stage("quiet", null);
            quiet.progress("quiet", null, 0, 0, 0);
            cn.zzydd.mcmod.rick_technology.Diagnostics.setDebug(true);
            var active = PortalPreparationTrace.begin(3);
            check(active != quiet && field(active, "initial") != null, "debug starts real memory/GC baseline");
            check((long)field(active, "start") != 0 && PortalPreparationTrace.startTime() != 0, "debug timing");
            // A session born quiet must not start retroactively after a config change.
            quiet.stage("still-inert", null);
            quiet.progress("still-inert", null, 0, 0, 0);
            cn.zzydd.mcmod.rick_technology.Diagnostics.setDebug(false);
            active.stage("disabled-live", null);
            active.progress("disabled-live", null, 0, 0, 0);
            check(PortalPreparationTrace.begin(4) == quiet, "new quiet sessions remain inert");
            System.out.println("PASS portal diagnostic gate: debug-only sampling/timing, inert quiet sessions, live disable");
        } finally { cn.zzydd.mcmod.rick_technology.Diagnostics.setDebug(false); }
    }
    private static Object field(Object value, String name) throws Exception {
        var field = PortalPreparationTrace.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(value);
    }
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
