package com.earthterrain.weather.core;

/** Year and day cycle. One Minecraft day = 24,000 ticks = 1,200 s. */
public final class Season {
    public static final double DAY_SECONDS = 1200.0;

    private Season() {}

    /** The land's warmth follows the sun's height (highest at the start of summer) by this part of a year. */
    static final double LAND_LAG = 0.125;

    /**
     * Seasonal factor in [-1, 1]: +1 in mid-summer, -1 in mid-winter, 0 in mid-spring and mid-autumn. Day 0 is the start
     * of spring. (Without the land's lag behind the sun, spring was as warm as summer and autumn as cold as winter.)
     */
    public static double factor(double day, double yearDays) {
        return Math.sin(2 * Math.PI * (day / yearDays - LAND_LAG));
    }

    /** Seasonal factor lagged by {@code lagFraction} of a year (the sea lags the land by ~1/8, so it is warmest as summer ends). */
    public static double lagged(double day, double yearDays, double lagFraction) {
        return factor(day - lagFraction * yearDays, yearDays);
    }

    /**
     * Sun height in [0, 1] from the fraction of the day (0 = sunrise as in Minecraft time 0, 0.25 = noon,
     * 0.5 = sunset); 0 at night.
     */
    public static double sunHeight(double dayFraction) {
        return Math.max(0, Math.sin(2 * Math.PI * dayFraction));
    }

    /** Diurnal temperature shape in [-1, 1], warmest mid-afternoon, coldest before sunrise. */
    public static double diurnal(double dayFraction) {
        return Math.sin(2 * Math.PI * (dayFraction - 0.08));
    }

    /** Name of the season for a day of the year. */
    public static String name(double day, double yearDays) {
        double f = ((day % yearDays) + yearDays) % yearDays / yearDays;
        return f < 0.25 ? "spring" : f < 0.5 ? "summer" : f < 0.75 ? "autumn" : "winter";
    }

    /** The seasons in order from day 0, as {@link #name} gives them. */
    public static final java.util.List<String> NAMES = java.util.List.of("spring", "summer", "autumn", "winter");

    /** Day of the year in the middle of a named season, where it is most itself (mid-summer is the warmest day). */
    public static double middle(String season, double yearDays) {
        int i = NAMES.indexOf(season);
        if (i < 0) throw new IllegalArgumentException("No season called " + season);
        return (i + 0.5) / NAMES.size() * yearDays;
    }
}
