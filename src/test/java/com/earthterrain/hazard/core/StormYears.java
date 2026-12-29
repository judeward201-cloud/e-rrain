package com.earthterrain.hazard.core;

import com.earthterrain.gen.chunk.RiverScan;
import com.earthterrain.gen.core.GenSettings;
import com.earthterrain.weather.core.AtmosphereGrid;
import com.earthterrain.weather.core.JetStream;
import com.earthterrain.weather.core.RegionClimateSource;
import com.earthterrain.weather.core.SurfaceWeather;
import com.earthterrain.weather.core.WeatherSettings;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * How often it thunders and hails at one place in a year of the mod's own weather, how long and how strongly, without the game.
 * gradlew runBiomeAudit -PauditMain=com.earthterrain.hazard.core.StormYears --args="years seed,x,z ..."
 * The background weather of 32 km round each place, 2 s steps (about a minute a year; the places run side by side), land cells only.
 */
public final class StormYears {
    private static final double START = 48;

    public static void main(String[] a) throws Exception {
        Locale.setDefault(Locale.ROOT);
        int years = Integer.parseInt(a[0]);
        java.util.Arrays.stream(a).skip(1).parallel().forEach(place -> { // each place has its own land and weather
            String[] at = place.split(",");
            long seed = Long.parseLong(at[0]);
            RiverScan.Source src = new RiverScan.Source(seed, Path.of("build/scan-regions-" + seed));
            GenSettings s = src.settings();
            AtmosphereGrid g = new AtmosphereGrid(new RegionClimateSource(src::region, s.cellSize(), s.cellsPerRegion()), WeatherSettings.BACKGROUND,
                    Integer.parseInt(at[1]), Integer.parseInt(at[2]), seed, START);
            g.jet = JetStream.of(src.noise(), s);
            Storms thunder = new Storms(g.n * g.n), hail = new Storms(g.n * g.n);
            long land = 0, steps = (long) (years * WeatherSettings.BACKGROUND.yearDays() * 600);
            for (int k = 0; k < g.n * g.n; k++) if (!g.isWater(k)) land++;
            for (long i = 1; i <= steps; i++) {
                g.step(START + i / 600.0);
                for (int k = 0; k < g.n * g.n; k++) {
                    if (g.isWater(k)) continue;
                    boolean t = SurfaceWeather.thunders(g.instab[k], g.precip[k]), h = g.ptype[k] == AtmosphereGrid.HAIL && StormPower.hail(g.instab[k], g.precip[k]) > 0;
                    thunder.step(k, t, g.instab[k], g.precip[k], g.t[k]);
                    hail.step(k, h, g.instab[k], g.precip[k], g.t[k]);
                }
            }
            synchronized (System.out) {
                System.out.printf("%s, %d years, %d land cells of %d blocks%n", place, years, land, g.cs);
                thunder.print("thunder", land, years, steps);
                hail.print("hail", land, years, steps);
            }
        });
    }

    /** The storms of all cells: how long each lasted, and the values while they stood. */
    private static final class Storms {
        private final int[] on;
        private final List<Double> minutes = new ArrayList<>(), instab = new ArrayList<>(), precip = new ArrayList<>(), temp = new ArrayList<>(), instabThen = new ArrayList<>(), precipThen = new ArrayList<>();
        private long all;

        Storms(int cells) { on = new int[cells]; }

        void step(int k, boolean now, double in, double pr, double t) {
            if (now) {
                on[k]++;
                if (all++ % 50 == 0) { instab.add(in); precip.add(pr); temp.add(t); }
            } else if (on[k] > 0) {
                minutes.add(on[k] / 30.0);
                on[k] = 0;
            }
        }

        void print(String name, long land, int years, long steps) {
            System.out.printf(" %s: %.2f%% of the time, %.1f storms a year at a place%n", name, 100.0 * all / land / steps, (double) minutes.size() / land / years);
            instabThen.addAll(instab);
            precipThen.addAll(precip);
            spread("minutes long", minutes);
            spread("instability", instab);
            spread("lightning", power(false));
            spread("hail size", power(true));
            spread("precipitation", precip);
            spread("temperature", temp);
        }

        /** The strengths the game would use. */
        private List<Double> power(boolean hail) {
            List<Double> out = new ArrayList<>();
            for (int i = 0; i < instabThen.size(); i++) out.add(hail ? StormPower.hail(instabThen.get(i), precipThen.get(i)) : StormPower.lightning(instabThen.get(i), precipThen.get(i)));
            return out;
        }

        private static void spread(String what, List<Double> v) {
            if (v.isEmpty()) return;
            v.sort(null);
            int n = v.size();
            System.out.printf("   %-14s tenth %.2f, half %.2f, three quarters %.2f, nine tenths %.2f, 99%% %.2f, most %.2f%n", what, v.get(n / 10), v.get(n / 2), v.get(n * 3 / 4), v.get(n * 9 / 10),
                    v.get(n * 99 / 100), v.get(n - 1));
        }
    }
}
