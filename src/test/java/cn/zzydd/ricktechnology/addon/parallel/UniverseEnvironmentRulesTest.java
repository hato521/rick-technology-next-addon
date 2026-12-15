package cn.zzydd.ricktechnology.addon.parallel;

/** Clock invariants independently of Minecraft bootstrap or real tick scheduling. */
public final class UniverseEnvironmentRulesTest {
    public static void main(String[] args) {
        for (long calendar = 0; calendar < 24000L * 9; calendar++) {
            long night = UniverseEnvironmentRules.solarTime(UniverseTraits.Time.NIGHT, calendar);
            assert night % 24000 == 18000;
            assert night / 24000 == calendar / 24000 : "Eternal night must not freeze the calendar/moon";
            long day = UniverseEnvironmentRules.solarTime(UniverseTraits.Time.DAY, calendar);
            assert day % 24000 == 6000 && day / 24000 == calendar / 24000;
            assert UniverseEnvironmentRules.solarTime(UniverseTraits.Time.NORMAL, calendar) == calendar;
            assert UniverseEnvironmentRules.solarTime(UniverseTraits.Time.LONG, calendar) == calendar;
        }
        for (int phase = 0; phase < 8; phase++) {
            assert UniverseEnvironmentRules.moonPhase(UniverseTraits.Moon.NATURAL, phase) == phase;
            assert UniverseEnvironmentRules.moonPhase(UniverseTraits.Moon.FULL, phase) == 0;
            assert UniverseEnvironmentRules.moonPhase(UniverseTraits.Moon.NEW, phase) == 4;
        }
        long daylight = 0;
        for (long gameTime = 1; gameTime <= 96000; gameTime++)
            daylight = UniverseEnvironmentRules.nextDayTime(UniverseTraits.Time.LONG, daylight + 1, gameTime);
        assert daylight == 24000 : "4x cycle, while all 96000 gameTime ticks remain untouched";
        // Simulate a saved world resumed at each of the four sub-tick phases.
        for (int phase = 0; phase < 4; phase++) {
            long resumed = 12345;
            for (long gameTime = 100 + phase; gameTime < 104 + phase; gameTime++)
                resumed = UniverseEnvironmentRules.nextDayTime(UniverseTraits.Time.LONG, resumed + 1, gameTime);
            assert resumed == 12346;
        }
        long sleptTo = 48000;
        assert UniverseEnvironmentRules.nextDayTime(UniverseTraits.Time.LONG, sleptTo + 1, 104) == 48001;
        assert UniverseEnvironmentRules.nextDayTime(UniverseTraits.Time.NORMAL, 42, 1) == 42;
        assert UniverseEnvironmentRules.nextDayTime(UniverseTraits.Time.NIGHT, 42, 1) == 42;
        assert UniverseEnvironmentRules.solarTime(UniverseTraits.Time.NIGHT, -1) == -6000;
        assert !UniverseEnvironmentRules.weatherNeedsRefresh(UniverseTraits.Weather.NORMAL, true, true, 0, 0, 0);
        assert !UniverseEnvironmentRules.weatherNeedsRefresh(UniverseTraits.Weather.CLEAR, false, false, 5999, 1, 1);
        assert UniverseEnvironmentRules.weatherNeedsRefresh(UniverseTraits.Weather.CLEAR, true, false, 5999, 1, 1);
        assert UniverseEnvironmentRules.weatherNeedsRefresh(UniverseTraits.Weather.CLEAR, false, false, 20, 1, 1);
        assert !UniverseEnvironmentRules.weatherNeedsRefresh(UniverseTraits.Weather.RAIN, true, false, 0, 5999, 5999);
        assert UniverseEnvironmentRules.weatherNeedsRefresh(UniverseTraits.Weather.RAIN, true, true, 0, 5999, 5999);
        assert UniverseEnvironmentRules.weatherNeedsRefresh(UniverseTraits.Weather.RAIN, true, false, 50, 5999, 5999);
        assert !UniverseEnvironmentRules.weatherNeedsRefresh(UniverseTraits.Weather.THUNDER, true, true, 0, 5999, 5999);
        assert UniverseEnvironmentRules.weatherNeedsRefresh(UniverseTraits.Weather.THUNDER, true, false, 0, 5999, 5999);
        assert UniverseEnvironmentRules.weatherNeedsRefresh(UniverseTraits.Weather.THUNDER, true, true, 0, 5999, 20);
        System.out.println("PASS environment clocks: fixed solar 6000/18000, independent local days/natural moon, fixed phases, 96000:24000 long cycle, restart phases, native sleep setter");
        System.out.println("PASS weather: natural untouched, clear/rain/thunder flags, native clear 0/1 timers do not rewrite each tick, bounded refresh/command correction");
    }
}
