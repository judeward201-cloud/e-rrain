package com.earthterrain.weather.core;

import com.earthterrain.gen.chunk.RiverScan;
import com.earthterrain.gen.core.GenSettings;
import com.earthterrain.hazard.core.BlizzardAhead;
import com.earthterrain.hazard.core.BlizzardRules;
import com.earthterrain.weather.core.WeatherGrids.Player;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * How long before a blizzard the player is warned, and how often in vain (G2.5.1.3): both grids stepped every 2 s as in the game, one look ahead every 20 s.
 * gradlew runBiomeAudit -PauditMain=com.earthterrain.weather.core.BlizzardWarning --args="days seed,x,z ..."
 * Real land with its jet stream; at each place up to five cold spots within 14 km (yearly mean -12 to 5 °C).
 */
public final class BlizzardWarning {
    private static final int SEA = 63;

    /** Blizzards worth a warning, those warned of before, warnings after which none came, looks. */
    static final class Score {
        int storms, early, alarms, vain, looks;
        double millis, windInSnow;
        final List<Double> lead = new ArrayList<>();
    }

    static Score measure(ClimateSource land, JetStream jet, int px, int pz, int days, long seed) {
        Player p = new Player("a", px, pz);
        ClimateSource.Sample ground = new ClimateSource.Sample();
        land.sample(px, pz, ground);
        int y = SEA + (int) ground.height;
        WeatherGrids w = new WeatherGrids(land, WeatherSettings.DEFAULT, WeatherSettings.BACKGROUND, seed);
        w.setJet(jet);
        double start = Math.floor(96 + Season.middle("winter", 96)) - days / 2.0;
        w.advance(List.of(p), start - 4, HeldWeatherTest.YES, false);
        w.advance(List.of(p), start - 0.5, HeldWeatherTest.YES, false);
        for (int i = 0; i < 300; i++) HeldWeatherTest.step(w, false, p);
        Score s = new Score();
        int warned = -1, seen = -1, last = -1; // steps: first warning, last look that saw one, last blizzard
        for (int i = 0; i < days * 600; i++) {
            HeldWeatherTest.step(w, false, p);
            double now = BlizzardRules.power(new SurfaceWeather.Snapshots(w.actives()), px, y, pz, SEA);
            Instruments.Reading here = Instruments.Reading.of(w.activeAt(px, pz), px, y, pz);
            if (here.ptype() == AtmosphereGrid.SNOW) s.windInSnow = Math.max(s.windInSnow, here.windMs());
            if (now >= BlizzardAhead.WORTH) {
                if (last < 0 || i - last > 150) { // the player is told once per event: five quiet minutes between two
                    s.storms++;
                    if (warned >= 0) s.early++;
                    s.lead.add(warned < 0 ? 0 : (i - warned) * 2.0);
                }
                last = i;
                warned = -1;
            }
            if (i % 10 == 0) {
                long t0 = System.nanoTime();
                BlizzardAhead a = BlizzardAhead.look(w.copyAt(px, pz, i), px, y, pz, SEA);
                s.millis += (System.nanoTime() - t0) / 1e6;
                s.looks++;
                if (a.power() > 0 && now < BlizzardAhead.WORTH && (last < 0 || i - last > 150)) {
                    if (warned < 0) { warned = i; s.alarms++; }
                    seen = i;
                }
            }
            if (warned >= 0 && i - seen > 150) { warned = -1; s.vain++; }
        }
        return s;
    }

    private record Spot(ClimateSource land, JetStream jet, int x, int z, long seed, double mean) {}

    public static void main(String[] a) {
        Locale.setDefault(Locale.ROOT);
        int days = Integer.parseInt(a[0]);
        List<Spot> spots = new ArrayList<>();
        for (int k = 1; k < a.length; k++) {
            String[] at = a[k].split(",");
            long seed = Long.parseLong(at[0]);
            RiverScan.Source src = new RiverScan.Source(seed, Path.of("build/scan-regions-" + seed));
            GenSettings g = src.settings();
            ClimateSource land = new RegionClimateSource(src::region, g.cellSize(), g.cellsPerRegion());
            List<Spot> cold = new ArrayList<>();
            for (int i = -14; i <= 14; i += 2) for (int j = -14; j <= 14; j += 2) {
                ClimateSource.Sample s = new ClimateSource.Sample();
                int x = Integer.parseInt(at[1]) + 1024 * i, z = Integer.parseInt(at[2]) + 1024 * j;
                land.sample(x, z, s);
                if (!s.water && s.tempC > -12 && s.tempC < 5) cold.add(new Spot(land, JetStream.of(src.noise(), g), x, z, seed, s.tempC));
            }
            for (int i = 0; i < 5 && i < cold.size(); i++) spots.add(cold.get(i * cold.size() / Math.min(5, cold.size())));
        }
        List<Score> all = spots.stream().parallel().map(p -> {
            Score s = measure(p.land, p.jet, p.x, p.z, days, p.seed);
            synchronized (System.out) {
                System.out.printf("seed %d at %d,%d, mean %.1f C: %d blizzards, %d told before, %d warnings, %d in vain, strongest wind in snow %.1f m/s%n", p.seed, p.x, p.z, p.mean, s.storms, s.early,
                        s.alarms, s.vain, s.windInSnow);
            }
            return s;
        }).toList();
        List<Double> lead = all.stream().flatMap(s -> s.lead.stream()).sorted().toList();
        int n = lead.size();
        System.out.printf("ALL: %d blizzards in %d winters of %d days, %d told before; seconds before %s; %d warnings, %d in vain; a look %.1f ms%n", n, all.size(), days,
                all.stream().mapToInt(s -> s.early).sum(), n == 0 ? "-" : String.format("%.0f/%.0f/%.0f", lead.get(n / 10), lead.get(n / 2), lead.get(n * 9 / 10)),
                all.stream().mapToInt(s -> s.alarms).sum(), all.stream().mapToInt(s -> s.vain).sum(),
                all.stream().mapToDouble(s -> s.millis).sum() / Math.max(1, all.stream().mapToInt(s -> s.looks).sum()));
    }
}
