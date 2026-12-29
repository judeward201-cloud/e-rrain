package com.earthterrain.weather.core;

import com.earthterrain.weather.core.WeatherGrids.Player;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Measures the station's forecast at six kinds of places in four seasons against the weather that then comes, stepped every 2 s as
 * in the game (G2.4.2.2). Not a test: {@code java -cp ... ForecastSkill <starts per place and season> <threads>}.
 */
final class ForecastSkill {
    private static ClimateSource land(double temp, double rain, double sun, double wind, double hills, double forest) {
        return (x, z, o) -> {
            o.water = false;
            o.height = (float) (80 + hills * (1 + Math.sin(x / 900.0) * Math.cos(z / 1300.0)));
            o.tempC = (float) (temp - o.height * 0.0065 + 2 * Math.sin(z / 9000.0));
            o.rain = (float) (rain * (1 + 0.15 * Math.sin(x / 5000.0 + 1)));
            o.sun = (float) sun; o.windU = (float) wind; o.windV = (float) (0.2 * wind); o.forest = (float) forest;
        };
    }

    static final Map<String, ClimateSource> PLACES = new LinkedHashMap<>();
    static {
        PLACES.put("coast", AtmosphereGridTest.COAST);
        PLACES.put("inland", land(14, 0.55, 0.7, 0.4, 30, 0.3));
        PLACES.put("mountain", land(12, 0.7, 0.65, 0.5, 450, 0.3));
        PLACES.put("dry", land(26, 0.12, 0.95, 0.35, 40, 0));
        PLACES.put("cold", land(-8, 0.5, 0.45, 0.4, 60, 0.4));
        PLACES.put("wet", land(24, 1.1, 0.85, 0.35, 50, 0.8));
    }

    /** Sums over starts, per day ahead. */
    static final class Score {
        final double[] n = new double[3], said = new double[3], came = new double[3], error = new double[3], hits = new double[3], warm = new double[3];
        double ms;

        void add(Score o) {
            for (int d = 0; d < 3; d++) {
                n[d] += o.n[d]; said[d] += o.said[d]; came[d] += o.came[d]; error[d] += o.error[d]; hits[d] += o.hits[d]; warm[d] += o.warm[d];
            }
            ms += o.ms;
        }

        /** Per day: chance said, share that came, squared error, that of always saying the usual share, hits, high off by. */
        String text() {
            StringBuilder s = new StringBuilder();
            for (int d = 0; d < 3; d++) {
                double c = came[d] / n[d];
                s.append(String.format(Locale.ROOT, " | said %.2f came %.2f err %.3f (usual %.3f) hit %.2f T %.1f", said[d] / n[d], c, error[d] / n[d], c * (1 - c), hits[d] / n[d], warm[d] / n[d]));
            }
            return s + String.format(Locale.ROOT, " | %.0f ms", ms / n[0]);
        }
    }

    private static Score measure(ClimateSource src, double startDay, int starts, long seed) {
        JetStream.Fields f = new JetStream.Fields() {
            public double sun(double x, double z) { return JetStream.THRESHOLD + x * 2e-5; }
            public double height(double x, double z) { return 0; }
        };
        Player p = new Player("a", 0, 0);
        WeatherGrids w = new WeatherGrids(src, WeatherSettings.DEFAULT, WeatherSettings.BACKGROUND, seed);
        w.setJet(new JetStream(f, 0.65, 1, seed));
        w.advance(List.of(p), startDay - 4, HeldWeatherTest.YES, false);
        w.advance(List.of(p), startDay - 0.5, HeldWeatherTest.YES, false);
        for (int i = 0; i < 300; i++) HeldWeatherTest.step(w, false, p);
        Forecast[] said = new Forecast[starts];
        double[] came = new double[starts + 3], high = new double[starts + 3];
        Score s = new Score();
        for (int day = 0; day < starts + 2; day++) {
            if (day < starts) {
                long t0 = System.nanoTime();
                said[day] = Forecast.run(w.copyAt(0, 0, 77 * day + 5), 0, 70, 0, Forecast.DAYS, Forecast.RUNS, 77 * day + 5, () -> false);
                s.ms += (System.nanoTime() - t0) / 1e6;
            }
            high[day] = -99;
            for (int i = 0; i < 600; i++) {
                HeldWeatherTest.step(w, false, p);
                if (i % 30 != 29) continue; // looked at as often as the runs are
                Instruments.Reading r = Instruments.Reading.of(w.activeAt(0, 0), 0, 70, 0);
                if (r.precip() > 0.02 && r.ptype() != AtmosphereGrid.NONE) came[day] = 1;
                high[day] = Math.max(high[day], r.tempC());
            }
        }
        for (int a = 0; a < starts; a++) for (int d = 0; d < 3; d++) {
            Forecast.Day x = said[a].days().get(d);
            double is = came[a + d];
            s.n[d]++; s.said[d] += x.wet(); s.came[d] += is; s.error[d] += (x.wet() - is) * (x.wet() - is);
            s.hits[d] += x.wet() >= 0.5 == is > 0 ? 1 : 0; s.warm[d] += Math.abs(x.high() - high[a + d]);
        }
        return s;
    }

    public static void main(String[] a) throws Exception {
        int starts = Integer.parseInt(a[0]);
        ExecutorService pool = Executors.newFixedThreadPool(Integer.parseInt(a[1]));
        List<Future<Score>> jobs = new ArrayList<>();
        for (ClimateSource place : PLACES.values()) for (String season : Season.NAMES) {
            long seed = 1000 + jobs.size();
            jobs.add(pool.submit(() -> measure(place, Math.floor(96 + Season.middle(season, 96)), starts, seed)));
        }
        Map<String, Score> sums = new LinkedHashMap<>();
        int i = 0;
        for (String place : PLACES.keySet()) for (String season : Season.NAMES) {
            Score r = jobs.get(i++).get();
            for (String of : List.of(place, season, "all")) sums.computeIfAbsent(of, k -> new Score()).add(r);
        }
        sums.forEach((of, s) -> System.out.println("SKILL " + of + s.text()));
        pool.shutdown();
    }
}
