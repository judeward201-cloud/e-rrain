package com.earthterrain.weather.core;

import com.earthterrain.hazard.core.BlizzardRules;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * The weather station's forecast (G2.4.2): copies of the live weather run ahead, each with its own chance for new lows.
 * Where the runs agree the forecast is sure; the further ahead, the more they part, as with real ensemble forecasts.
 */
public record Forecast(double madeAt, List<Day> days) {
    /** Days ahead, and runs. */
    public static final int DAYS = 3, RUNS = 10;
    /** Weather comes from beyond the background grid within a day or two, so no forecast is surer than this per day. */
    static final double[] SUREST = {0.95, 0.85, 0.75};
    /** Strength from which a blizzard is worth telling. */
    private static final double BLIZZARD = 0.15;
    /** The parts of a day (6 h) in which the runs have to agree. */
    private static final int PARTS = 4;

    /**
     * One day ahead (24 h from when the forecast was made). Temperatures °C with the runs' spread, wind m/s, chances 0-1 ({@code blizzard}: of one during the day).
     * {@code kind}: what falls most, {@link AtmosphereGrid#NONE} if nothing does in any run. {@code sure}: 0-1.
     */
    public record Day(double low, double high, double spread, double wind, double cover, double wet, byte kind, double thunder, double blizzard, double sure) {}

    /**
     * Runs {@code from} (a copy, {@link WeatherGrids#copyAt}; it stays as it is) ahead for the place (x, y, z). Returns null when
     * {@code stop} says so or no grid lies there.
     */
    public static Forecast run(WeatherGrids from, double x, double y, double z, int days, int runs, long seed, BooleanSupplier stop) {
        double start = from.day();
        Tally[] tally = new Tally[days];
        for (int d = 0; d < days; d++) tally[d] = new Tally(runs);
        for (int r = 0; r < runs; r++) {
            if (stop.getAsBoolean()) return null;
            WeatherGrids w = from.copyAt(x, z, seed + 31L * r);
            if (w == null) return null;
            AtmosphereGrid g = w.actives().get(0);
            int run = r;
            w.stepThrough(start + days, () -> {
                double ahead = Math.max(0, g.day - start - 1e-9);
                int d = Math.min(days - 1, (int) ahead);
                tally[d].add(run, Math.min(PARTS - 1, (int) ((ahead - d) * PARTS)), Instruments.Reading.of(g, x, y, z));
            });
        }
        List<Day> out = new ArrayList<>();
        double sure = 1;
        for (int d = 0; d < days; d++) {
            Day day = tally[d].day(Math.min(sure, SUREST[Math.min(d, SUREST.length - 1)]));
            sure = day.sure;
            out.add(day);
        }
        return new Forecast(start, List.copyOf(out));
    }

    /** What the runs did on one day. */
    private static final class Tally {
        final int runs;
        final double[] low, high, wind;
        final boolean[][] wet;
        final boolean[] thunder, blizzard;
        final int[] kinds = new int[AtmosphereGrid.PRECIP_NAMES.length];
        double cover;
        int samples;

        Tally(int runs) {
            this.runs = runs;
            low = new double[runs]; high = new double[runs]; wind = new double[runs];
            java.util.Arrays.fill(low, Double.POSITIVE_INFINITY);
            java.util.Arrays.fill(high, Double.NEGATIVE_INFINITY);
            wet = new boolean[runs][PARTS];
            thunder = new boolean[runs];
            blizzard = new boolean[runs];
        }

        void add(int r, int part, Instruments.Reading w) {
            low[r] = Math.min(low[r], w.tempC());
            high[r] = Math.max(high[r], w.tempC());
            wind[r] = Math.max(wind[r], w.windMs());
            if (w.precip() > 0.02 && w.ptype() != AtmosphereGrid.NONE) { wet[r][part] = true; kinds[w.ptype()]++; }
            thunder[r] |= SurfaceWeather.thunders(w.instability(), w.precip());
            blizzard[r] |= BlizzardRules.power(w.windMs(), w.ptype() == AtmosphereGrid.SNOW ? w.precip() : 0, w.tempC()) >= BLIZZARD;
            cover += w.cover();
            samples++;
        }

        Day day(double surest) {
            int wetRuns = 0, thunderRuns = 0, blizzardRuns = 0;
            double agree = 0;
            for (int p = 0; p < PARTS; p++) {
                int k = 0;
                for (boolean[] w : wet) if (w[p]) k++;
                agree += Math.abs(2.0 * k / runs - 1) / PARTS;
            }
            for (int r = 0; r < runs; r++) {
                boolean any = false;
                for (boolean b : wet[r]) any |= b;
                if (any) wetRuns++;
                if (thunder[r]) thunderRuns++;
                if (blizzard[r]) blizzardRuns++;
            }
            byte kind = AtmosphereGrid.NONE;
            for (byte k = 1; k < kinds.length; k++) if (kinds[k] > (kind == 0 ? 0 : kinds[kind])) kind = k;
            // Half for whether it rains that day, half for when.
            agree = (agree + Math.abs(2.0 * wetRuns / runs - 1)) / 2;
            double spread = (deviation(low) + deviation(high)) / 2;
            return new Day(mean(low), mean(high), spread, mean(wind), cover / samples, (double) wetRuns / runs, kind,
                    (double) thunderRuns / runs, (double) blizzardRuns / runs, Math.min(surest, agree / (1 + spread / 8)));
        }

        private static double mean(double[] a) {
            double s = 0;
            for (double x : a) s += x;
            return s / a.length;
        }

        private static double deviation(double[] a) {
            double m = mean(a), s = 0;
            for (double x : a) s += (x - m) * (x - m);
            return Math.sqrt(s / a.length);
        }
    }

    /** Lines per day in {@link #lines}: the heading first. */
    public static final int LINES = 3;

    /** The forecast as text, {@link #LINES} lines a day, for the station's screen and /tc weather. */
    public List<String> lines() {
        List<String> l = new ArrayList<>();
        for (int i = 0; i < days.size(); i++) {
            Day d = days.get(i);
            l.add((i == 0 ? "Next 24 h" : 24 * i + "-" + 24 * (i + 1) + " h") + ": " + sureText(d.sure));
            l.add(String.format("%.0f to %.0f °C%s, wind to %.0f m/s", d.low, d.high, d.spread < 0.5 ? "" : String.format(" (±%.0f)", d.spread), d.wind));
            l.add(skyText(d));
        }
        return l;
    }

    private static String sureText(double sure) {
        return (sure >= 0.7 ? "quite sure" : sure >= 0.4 ? "fairly sure" : "unsure") + String.format(" (%.0f%%)", sure * 100);
    }

    private static String skyText(Day d) {
        if (d.wet < 0.1) return d.cover < 0.25 ? "Dry and clear" : d.cover < 0.6 ? "Dry, some cloud" : "Dry but cloudy";
        String what = AtmosphereGrid.PRECIP_NAMES[d.kind], chance = String.format(" (%.0f%%)", d.wet * 100);
        String s = d.wet < 0.35 ? "Small chance of " + what + chance
                : Character.toUpperCase(what.charAt(0)) + what.substring(1) + (d.wet < 0.7 ? " possible" : " likely") + chance;
        if (d.thunder >= 0.1) s += String.format(", thunder %.0f%%", d.thunder * 100);
        return d.blizzard < 0.1 ? s : s + String.format(", blizzard %.0f%%", d.blizzard * 100);
    }
}
