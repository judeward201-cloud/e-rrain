package com.earthterrain.hazard.core;

import com.earthterrain.gen.chunk.RiverScan;
import com.earthterrain.gen.core.GenSettings;
import com.earthterrain.weather.core.AtmosphereGrid;
import com.earthterrain.weather.core.JetStream;
import com.earthterrain.weather.core.RegionClimateSource;
import com.earthterrain.weather.core.WeatherSettings;
import java.nio.file.Path;
import java.util.Locale;

/**
 * How hard the wind blows while it snows and how many blizzards that makes, by the place's mean temperature (one year, background weather, land only).
 * gradlew runBiomeAudit -PauditMain=com.earthterrain.hazard.core.SnowWindYears --args="seed,x,z ..."
 */
public final class SnowWindYears {
    static final double[] COLD = {-10, -5, 0, 5, 10};
    static final double[] WIND = {0, 4, 6, 8, 10, 12, 15, 18}, SNOW = {0.02, 0.1, 0.3, 0.6};

    public static void main(String[] a) throws Exception {
        Locale.setDefault(Locale.ROOT);
        double year = WeatherSettings.BACKGROUND.yearDays();
        long[][][] time = new long[COLD.length + 1][WIND.length][SNOW.length];
        long[] cells = new long[COLD.length + 1], high = new long[COLD.length + 1];
        double[] windy = new double[COLD.length + 1];
        Blizzards[][] all = new Blizzards[COLD.length + 1][BlizzardRate.values().length];
        for (Blizzards[] row : all) for (int r = 0; r < row.length; r++) row[r] = new Blizzards();
        java.util.Arrays.stream(a).parallel().forEach(place -> {
            String[] at = place.split(",");
            long seed = Long.parseLong(at[0]);
            RiverScan.Source src = new RiverScan.Source(seed, Path.of("build/scan-regions-" + seed));
            GenSettings s = src.settings();
            AtmosphereGrid g = new AtmosphereGrid(new RegionClimateSource(src::region, s.cellSize(), s.cellsPerRegion()), WeatherSettings.BACKGROUND,
                    Integer.parseInt(at[1]), Integer.parseInt(at[2]), seed, 48);
            g.jet = JetStream.of(src.noise(), s);
            int n = g.n * g.n;
            int[][][] own = new int[n][WIND.length][SNOW.length];
            double[] t = new double[n], w = new double[n];
            Blizzards[][] mine = new Blizzards[n][all[0].length];
            for (Blizzards[] row : mine) for (int r = 0; r < row.length; r++) row[r] = new Blizzards();
            long steps = (long) (year * 600);
            for (long i = 1; i <= steps; i++) {
                g.step(48 + i / 600.0);
                for (int k = 0; k < n; k++) {
                    double v = 10 * Math.hypot(g.u[k], g.v[k]);
                    t[k] += g.t[k] / steps;
                    w[k] += v / steps;
                    double snow = g.ptype[k] == AtmosphereGrid.SNOW ? g.precip[k] : 0;
                    if (!g.isWater(k)) for (BlizzardRate rate : BlizzardRate.values()) {
                        double p = BlizzardRules.power(v, snow, g.t[k], rate);
                        mine[k][rate.ordinal()].step(i, p);
                    }
                    if (g.ptype[k] == AtmosphereGrid.SNOW)
                        for (int i1 = 0; i1 < WIND.length; i1++) for (int j = 0; j < SNOW.length; j++) if (v >= WIND[i1] && g.precip[k] >= SNOW[j]) own[k][i1][j]++;
                }
            }
            synchronized (time) {
                System.out.printf("%s: mean temperature %.1f to %.1f%n", place, java.util.Arrays.stream(t).min().orElse(0), java.util.Arrays.stream(t).max().orElse(0));
                for (int k = 0; k < n; k++) {
                    if (g.isWater(k)) continue;
                    int c = 0;
                    while (c < COLD.length && t[k] > COLD[c]) c++;
                    cells[c]++;
                    windy[c] += w[k];
                    for (int r = 0; r < mine[k].length; r++) all[c][r].add(mine[k][r]);
                    for (int i = 0; i < WIND.length; i++) for (int j = 0; j < SNOW.length; j++) time[c][i][j] += own[k][i][j];
                }
            }
        });
        for (int c = 0; c <= COLD.length; c++) {
            if (cells[c] == 0) continue;
            System.out.printf("%nmean %s C: %d cells, mean wind %.1f m/s. Minutes a year with at least this wind (rows) and snowfall (columns)%n", c == COLD.length ? "over 10" : "up to " + COLD[c], cells[c], windy[c] / cells[c]);
            for (int i = 0; i < WIND.length; i++) {
                System.out.printf("  %4.0f m/s", WIND[i]);
                for (int j = 0; j < SNOW.length; j++) System.out.printf("  %.2f: %7.1f", SNOW[j], time[c][i][j] / 30.0 / cells[c]);
                System.out.println();
            }
            for (BlizzardRate rate : BlizzardRate.values()) if (rate != BlizzardRate.NEVER) all[c][rate.ordinal()].print(rate, cells[c]);
        }
    }

    /** The blizzards of a place; a lull of up to a minute does not end one. Steps of 2 s. */
    private static final class Blizzards {
        private static final int LULL = 30, SHORT = 15;
        final java.util.List<Double> minutes = new java.util.ArrayList<>(), peak = new java.util.ArrayList<>();
        long from = -1, last = -1;
        double most;

        void step(long i, double p) {
            if (from >= 0 && i - last > LULL) end();
            if (p > 0) {
                if (from < 0) from = i;
                last = i;
                most = Math.max(most, p);
            }
        }

        private void end() {
            if (last - from >= SHORT) { minutes.add((last - from) / 30.0); peak.add(most); }
            from = -1;
            most = 0;
        }

        void add(Blizzards b) {
            if (b.from >= 0) b.end();
            minutes.addAll(b.minutes);
            peak.addAll(b.peak);
        }

        void print(BlizzardRate rate, long places) {
            System.out.printf("  %s: %.1f blizzards a year of half a minute or more, minutes %s, strength at the worst %s%n", rate, (double) minutes.size() / places, spread(minutes), spread(peak));
        }

        /** A tenth, half and nine tenths are at most this. */
        private static String spread(java.util.List<Double> v) {
            if (v.isEmpty()) return "-";
            java.util.List<Double> s = v.stream().sorted().toList();
            return String.format("%.2f/%.2f/%.2f", s.get(s.size() / 10), s.get(s.size() / 2), s.get(s.size() * 9 / 10));
        }
    }
}
