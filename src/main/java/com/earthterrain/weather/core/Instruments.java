package com.earthterrain.weather.core;

/**
 * Weather instruments (spec "Forecasting and instruments"): what each one reads and its redstone output 0-15.
 * Pure Java so the scales are unit-tested.
 */
public final class Instruments {
    private Instruments() {}

    public enum Kind { BAROMETER, ANEMOMETER, THERMOMETER, RAIN_GAUGE, WEATHER_STATION, STORM_SIREN }

    /** The weather at one spot. Wind speed 1 = 10 m/s. */
    public record Reading(float tempC, float pressure, float trend, float windU, float windV, float precip, byte ptype,
                          float cover, float instability, float fog, float snow, int lows) {
        public double windMs() {
            return Math.hypot(windU, windV) * 10;
        }

        /** Compass direction the wind blows FROM, degrees (0 = from north, 90 = from east). */
        public double windFromDeg() {
            return (Math.toDegrees(Math.atan2(-windU, windV)) + 360) % 360;
        }

        public static Reading of(AtmosphereGrid g, double x, double z) {
            return of(g, x, 0, z);
        }

        /** Reading at height y: the wind is the wind at that height (upper wind and jet high up). */
        public static Reading of(AtmosphereGrid g, double x, double y, double z) {
            int k = g.cellAt(x, z);
            float[] w = g.windAt(x, y, z);
            return new Reading(g.sampleAt(g.t, x, z), g.sampleAt(g.p, x, z), g.sampleAt(g.pTrend, x, z),
                    w[0], w[1], g.sampleAt(g.precip, x, z),
                    k < 0 ? AtmosphereGrid.NONE : g.ptype[k], g.sampleAt(g.cover, x, z), g.sampleAt(g.instab, x, z),
                    g.sampleAt(g.fog, x, z), g.sampleAt(g.snow, x, z), g.activeLows().size());
        }
    }

    /** Barometer: 970 hPa → 0, 1,040 hPa → 15. */
    public static int barometer(Reading r) {
        return scale(r.pressure - 970, 70);
    }

    /** Anemometer: 2 m/s per level, 30 m/s and over → 15. */
    public static int anemometer(Reading r) {
        return scale(r.windMs(), 30);
    }

    /** Thermometer: −20 °C → 0, +40 °C → 15. */
    public static int thermometer(Reading r) {
        return scale(r.tempC + 20, 60);
    }

    /** Rain gauge: 0 when dry, 1-15 by intensity (1.5 and over = 15). */
    public static int rainGauge(Reading r) {
        return r.precip <= 0.02f ? 0 : Math.max(1, scale(r.precip, 1.5));
    }

    /** Warning level 0-15: the worst of storm, falling-pressure, gale, blizzard and freezing-rain signs. */
    public static int warning(Reading r) {
        double w = 0;
        if (r.precip > 0.3) w = Math.max(w, (r.instability - 6) / 6 * 15);                // thunderstorm
        w = Math.max(w, (-r.trend - 2) / 4 * 15);                                          // pressure falling fast
        w = Math.max(w, (r.windMs() - 12) / 12 * 15);                                      // gale
        if (r.ptype == AtmosphereGrid.SNOW) w = Math.max(w, r.precip * r.windMs() / 15 * 15); // blizzard
        if (r.ptype == AtmosphereGrid.FREEZING_RAIN || r.ptype == AtmosphereGrid.HAIL) w = Math.max(w, 10 + 5 * Math.min(1, r.precip));
        return (int) Math.round(Math.max(0, Math.min(15, w)));
    }

    /** Storm siren: sounds (15) at warning level 8 and over. */
    public static int siren(Reading r) {
        return warning(r) >= 8 ? 15 : 0;
    }

    public static int signal(Kind kind, Reading r) {
        return switch (kind) {
            case BAROMETER -> barometer(r);
            case ANEMOMETER -> anemometer(r);
            case THERMOMETER -> thermometer(r);
            case RAIN_GAUGE -> rainGauge(r);
            case WEATHER_STATION -> warning(r);
            case STORM_SIREN -> siren(r);
        };
    }

    /** Short outlook from the pressure trend and current state (the sim-run one is {@link Forecast}). */
    public static String outlook(Reading r) {
        if (warning(r) >= 8) return "WARNING: severe weather now";
        if (r.trend < -3) return "pressure falling fast: storm likely within hours";
        if (r.trend < -1) return "pressure falling: unsettled, rain likely";
        if (r.trend > 1.5) return "pressure rising: clearing";
        if (r.pressure > 1020) return "high pressure: settled" + (r.fog > 0.3 ? ", fog" : "");
        return "little change";
    }

    public static String describe(Kind kind, Reading r) {
        return switch (kind) {
            case BAROMETER -> String.format("Barometer: %.1f hPa, %+.1f hPa in 3 h (%s)", r.pressure, r.trend, outlook(r));
            case ANEMOMETER -> String.format("Wind: %.0f m/s from %.0f°", r.windMs(), r.windFromDeg());
            case THERMOMETER -> String.format("Temperature: %.1f °C", r.tempC);
            case RAIN_GAUGE -> String.format("Rain gauge: %s, intensity %.2f, snow on ground %.0f cm",
                    AtmosphereGrid.PRECIP_NAMES[r.ptype], r.precip, r.snow);
            case WEATHER_STATION -> String.format("Weather station: %.1f °C, %.1f hPa (%+.1f/3 h), wind %.0f m/s from %.0f°, cloud %.0f%%, %s %.2f\nOutlook: %s",
                    r.tempC, r.pressure, r.trend, r.windMs(), r.windFromDeg(), r.cover * 100,
                    AtmosphereGrid.PRECIP_NAMES[r.ptype], r.precip, outlook(r));
            case STORM_SIREN -> String.format("Storm siren: warning level %d/15 (sounds at 8)", warning(r));
        };
    }

    private static int scale(double v, double full) {
        return (int) Math.round(Math.max(0, Math.min(15, v / full * 15)));
    }
}
