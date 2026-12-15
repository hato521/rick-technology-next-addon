package cn.zzydd.ricktechnology.addon.holiday;

import java.time.LocalDate;

/** Local calendar days. A time change may legitimately move in either direction. */
public enum Holiday {
    // Message 44 sends the ordinal. Keep existing entries in their original order.
    NONE, SPRING, APRIL, DOUBLE, HALLOWEEN, CHRISTMAS;

    // 公历日期按香港天文台年历核对。春节只开放已核定的正月初一至初七。
    private static final LocalDate[] NEW_YEARS = {
        LocalDate.of(2027, 2, 6),
        LocalDate.of(2028, 1, 26),
        LocalDate.of(2029, 2, 13),
        LocalDate.of(2030, 2, 3),
        LocalDate.of(2031, 1, 23)
    };

    public static Holiday on(LocalDate day) {
        int year = day.getYear();
        int date = day.getMonthValue() * 100 + day.getDayOfMonth();
        // These two annual events predate the five-year calendar and continue after it.
        if (date == 401 || date == 402) return APRIL;
        if (date == 1111 && year >= 2027) return DOUBLE;
        if (year < 2026 || year > 2031) return NONE;
        if (date >= 1224 && date < 1227) return CHRISTMAS;
        if (year == 2026) return NONE;
        if (date >= 1030 && date < 1102) return HALLOWEEN;
        // 2028 crosses the January/February boundary.
        LocalDate first = NEW_YEARS[year - 2027];
        return !day.isBefore(first) && day.isBefore(first.plusDays(7)) ? SPRING : NONE;
    }
}
