package com.earthterrain.weather.core;

/**
 * Headless check that the seasons show in the weather: runs some days around the middle of each season and prints, per
 * season, land and sea temperature, rain over the coast and inland, the wind's onshore part (monsoon), snow and the
 * strongest wind. Used by runWeatherTool --seasons &lt;days per season&gt;.
 */
public final class SeasonReport {
    private SeasonReport() {}

    /** Averages over one season's run. Wind in m/s, rain as a share of time and cells. */
    public record Row(String season, double landT, double seaT, double coastRain, double inlandRain, double onshore,
            double snowLand, double cloudy, double strongWind) {}

    /** Runs {@code days} days centred on mid-spring, mid-summer, mid-autumn and mid-winter (after 3 days of settling). */
    public static Row[] run(ClimateSource src, JetStream jet, int x, int z, long seed, int days, double yearDays) {
        Row[] rows = new Row[4];
        for (int s = 0; s < 4; s++) {
            double mid = (s + 0.5) * yearDays / 4;
            WeatherWorld w = new WeatherWorld(src, x, z, seed, mid - days / 2.0 - 3);
            if (jet != null) w.setJet(jet);
            w.step(w.active.day + 3);
            rows[s] = measure(w, days, Season.name(mid, yearDays));
        }
        return rows;
    }

    private static Row measure(WeatherWorld w, int days, String name) {
        // The background grid: 32 km across, so it holds both coasts and interiors.
        AtmosphereGrid g = w.background;
        int n = g.n, c = n * n;
        double[] toLandX = new double[c], toLandZ = new double[c];
        boolean[] coast = new boolean[c];
        for (int k = 0; k < c; k++) {
            int i = k % n, j = k / n;
            if (i < 2 || j < 2 || i >= n - 2 || j >= n - 2) continue;
            double dx = 0, dz = 0;
            for (int b = -2; b <= 2; b++) for (int a = -2; a <= 2; a++) {
                if (!g.isWater((j + b) * n + i + a)) { dx += a; dz += b; }
            }
            double l = Math.hypot(dx, dz);
            if (l < 6) continue; // no clear coast here
            coast[k] = true; toLandX[k] = dx / l; toLandZ[k] = dz / l;
        }
        double landT = 0, seaT = 0, coastRain = 0, inRain = 0, on = 0, snow = 0, cloudy = 0, strong = 0;
        int land = 0, sea = 0, coastLand = 0, inland = 0, coastAll = 0, samples = 0;
        double step = 30 / Season.DAY_SECONDS;
        for (int s = 0; s < days * 40; s++) {
            w.step(g.day + step);
            if (s % 5 != 0) continue;
            samples++;
            for (int k = 0; k < c; k++) {
                boolean wet = g.precip[k] > 0.02;
                if (g.isWater(k)) { sea++; seaT += g.t[k]; }
                else {
                    land++; landT += g.t[k];
                    if (g.snow[k] > 1) snow++;
                    if (coast[k]) { coastLand++; if (wet) coastRain++; } else { inland++; if (wet) inRain++; }
                }
                if (coast[k]) { coastAll++; on += 10 * (g.u[k] * toLandX[k] + g.v[k] * toLandZ[k]); }
                if (g.cover[k] > 0.5) cloudy++;
                strong = Math.max(strong, 10 * Math.hypot(g.u[k], g.v[k]));
            }
        }
        return new Row(name, landT / Math.max(1, land), seaT / Math.max(1, sea), coastRain / Math.max(1, coastLand),
                inRain / Math.max(1, inland), on / Math.max(1, coastAll), snow / Math.max(1, land),
                cloudy / (double) (samples * c), strong);
    }

    static void print(Row[] rows) {
        for (Row r : rows) {
            System.out.printf("%-7s land %5.1f °C sea %5.1f °C  rain coast %4.1f%% inland %4.1f%%  onshore wind %+5.2f m/s  snow on %3.0f%% of land  cloudy %3.0f%%  strongest wind %2.0f m/s%n",
                    r.season, r.landT, r.seaT, 100 * r.coastRain, 100 * r.inlandRain, r.onshore, 100 * r.snowLand, 100 * r.cloudy, r.strongWind);
        }
    }
}
