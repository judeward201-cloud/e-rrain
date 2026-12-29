package com.earthterrain.weather.core;

/**
 * Headless check of how often it is cloudy and wet, and that time jumps (/tc weather forward, sleeping) leave the same
 * weather behind as playing through them. Used by runWeatherTool --jumps &lt;days per season&gt;.
 */
public final class JumpReport {
    private JumpReport() {}

    /** Averages over the sampled moments, as shares of the active grid's inner cells (0-1); {@code humid} is mean humidity over the climate's. */
    public record Row(double rain, double cloudy, double cover, double humid, double lows, double climateRain, double[] byClimate, double stuck, double temp) {}

    /** Rain is also counted per band of climate rain: 0-0.3 (desert), 0.3-0.6, 0.6-0.9, 0.9 and up (rainforest). */
    static final int BINS = 4;
    static final double BIN = 0.3;

    /** Looks at the weather every {@code every} days for {@code days} days, getting there in steps of {@code step} days; averages {@code runs} runs. */
    public static Row run(ClimateSource src, JetStream jet, int x, int z, long seed, double start, double days, double every, double step, int runs) {
        double rain = 0, cloudy = 0, cover = 0, humid = 0, lows = 0;
        int cells = 0, looks = 0;
        double climateRain = 0, stuck = 0, temp = 0;
        double[] wet = new double[BINS], all = new double[BINS];
        int total = 0;
        for (int r = 0; r < runs; r++) {
            WeatherWorld w = new WeatherWorld(src, x, z, seed + 1000L * r, start - 3);
            if (jet != null) w.setJet(jet);
            AtmosphereGrid g = w.active;
            int[] times = new int[g.n * g.n];
            int mine = 0;
            int each = (int) Math.max(1, Math.round(every / step));
            for (double end = start + days; g.day < end - 1e-6; ) {
                for (int i = 0; i < each; i++) w.step(g.day + every / each);
                if (g.day < start) continue;
                looks++; mine++;
                lows += g.activeLows().size();
                for (int j = 3; j < g.n - 3; j++) for (int i = 3; i < g.n - 3; i++) {
                    int k = j * g.n + i;
                    cells++;
                    int b = Math.min(BINS - 1, (int) (g.cRain[k] / BIN));
                    all[b]++; climateRain += g.cRain[k];
                    if (g.precip[k] > 0.02) { rain++; wet[b]++; times[k]++; }
                    if (g.cover[k] > 0.5) cloudy++;
                    cover += g.cover[k]; temp += g.t[k];
                    humid += g.humidityRatio(k);
                }
            }
            total += (g.n - 6) * (g.n - 6);
            for (int t : times) if (t > 0.4 * mine) stuck++;
        }
        for (int b = 0; b < BINS; b++) wet[b] = all[b] == 0 ? Double.NaN : wet[b] / all[b];
        return new Row(rain / cells, cloudy / cells, cover / cells, humid / cells, lows / looks, climateRain / cells, wet, stuck / total, temp / cells);
    }

    private static String bins(Row r) {
        StringBuilder b = new StringBuilder();
        for (double d : r.byClimate) b.append(Double.isNaN(d) ? "    -" : String.format(" %4.1f", 100 * d));
        return b.toString();
    }

    static void print(ClimateSource src, JetStream jet, int x, int z, long seed, int days, double yearDays, int runs, String only) {
        String[] names = {"2 s steps (play)", "30 s steps", "6 h jumps", "24 h jumps"};
        double[] step = {2 / Season.DAY_SECONDS, 30 / Season.DAY_SECONDS, 0.25, 1};
        for (int s = 0; s < 4; s++) {
            double start = (s + 0.5) * yearDays / 4 - days / 2.0;
            for (int m = 0; m < step.length; m++) {
                if (only != null && !names[m].startsWith(only)) continue;
                Row r = run(src, jet, x, z, seed, start, days, Math.max(0.25, step[m]), step[m], runs);
                System.out.printf("%-7s %-17s rain %4.1f%%  cloudy %4.1f%%  cover %.2f  humidity %.2f x climate  lows %.1f  climate rain %.2f  rain by climate%s  stuck %.1f%%  %.0f °C%n",
                        Season.name(start + days / 2.0, yearDays), names[m], 100 * r.rain, 100 * r.cloudy, r.cover, r.humid, r.lows, r.climateRain, bins(r), 100 * r.stuck, r.temp);
            }
        }
    }
}
