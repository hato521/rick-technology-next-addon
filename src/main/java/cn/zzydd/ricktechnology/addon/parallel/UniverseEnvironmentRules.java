package cn.zzydd.ricktechnology.addon.parallel;

/** Pure clock policy, shared by both logical sides. Linked: UniverseEnvironment and time Mixins. */
public final class UniverseEnvironmentRules {
    private UniverseEnvironmentRules() {}

    /** Underlying local dayTime still stores calendar progress. No gameTime, scheduler or machine clock changes. */
    public static long solarTime(UniverseTraits.Time time, long calendarTime) {
        int fixed = time == UniverseTraits.Time.DAY ? 6000 : time == UniverseTraits.Time.NIGHT ? 18000 : -1;
        return fixed < 0 ? calendarTime : calendarTime - Math.floorMod(calendarTime, 24000L) + fixed;
    }

    /** Called only at vanilla's automatic daylight increment, not command/sleep setters. */
    public static long nextDayTime(UniverseTraits.Time time, long vanillaNext, long gameTime) {
        return time == UniverseTraits.Time.LONG && Math.floorMod(gameTime, 4L) != 0 ? vanillaNext - 1 : vanillaNext;
    }

    public static int moonPhase(UniverseTraits.Moon moon, int natural) {
        return moon == UniverseTraits.Moon.FULL ? 0 : moon == UniverseTraits.Moon.NEW ? 4 : natural;
    }

    /** Vanilla clear weather holds rain/thunder timers at 0/1; those timers must not trigger per-tick rewrites. */
    public static boolean weatherNeedsRefresh(UniverseTraits.Weather weather, boolean raining, boolean thundering,
            int clearTime, int rainTime, int thunderTime) {
        if (weather == UniverseTraits.Weather.NORMAL) return false;
        boolean rain = weather != UniverseTraits.Weather.CLEAR;
        boolean thunder = weather == UniverseTraits.Weather.THUNDER;
        boolean held = rain ? clearTime == 0 && rainTime > 20 && thunderTime > 20 : clearTime > 20;
        return raining != rain || thundering != thunder || !held;
    }
}
