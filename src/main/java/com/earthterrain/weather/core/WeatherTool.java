package com.earthterrain.weather.core;

import com.earthterrain.gen.core.GenSettings;
import com.earthterrain.gen.core.GenTool;
import com.earthterrain.gen.core.RegionMaps;
import com.earthterrain.gen.core.RegionPipeline;
import com.earthterrain.gen.core.WorldNoise;
import java.io.File;
import java.util.HashMap;
import java.util.Map;

/**
 * Headless weather run: gradlew runWeatherTool --args="--seed 42 --days 10 --out maps/weather/ [--x 0 --z 0 --start 30]"; --jet 1 writes the four-season jet maps instead (see JetMap); --seasons 8 prints 8 days of each season (see SeasonReport); --jumps 8 compares played weather with time jumps (see JumpReport).
 * Builds the region maps, runs the atmosphere and writes every layer as PNG once per in-game day, with stats.
 */
public final class WeatherTool {
    private WeatherTool() {}

    public static void main(String[] args) throws Exception {
        Map<String, String> a = new HashMap<>();
        for (int i = 0; i + 1 < args.length; i += 2) a.put(args[i].replaceFirst("^--", ""), args[i + 1]);
        long seed = GenTool.parseSeed(a.getOrDefault("seed", "42"));
        int days = Integer.parseInt(a.getOrDefault("days", "6"));
        double start = Double.parseDouble(a.getOrDefault("start", "24")); // day 24 = start of summer
        int x = Integer.parseInt(a.getOrDefault("x", "0")), z = Integer.parseInt(a.getOrDefault("z", "0"));
        File out = new File(a.getOrDefault("out", "maps/weather"));
        if (a.containsKey("jet")) {
            JetMap.write(seed, x, z, Double.parseDouble(a.getOrDefault("size", "64000")), WeatherSettings.DEFAULT.yearDays(),
                    new File(a.getOrDefault("out", "maps/jet")));
            return;
        }
        GenSettings s = GenSettings.DEFAULT;
        WorldNoise wn = new WorldNoise(seed, s);
        Map<Long, RegionMaps> cache = new HashMap<>();
        RegionClimateSource src = new RegionClimateSource((rx, rz) -> cache.computeIfAbsent(((long) rx << 32) ^ (rz & 0xffffffffL),
                key -> RegionPipeline.generate(wn, s, rx, rz)), s.cellSize(), s.cellsPerRegion());

        if (a.containsKey("seasons")) {
            SeasonReport.print(SeasonReport.run(src, a.containsKey("nojet") ? null : JetStream.of(wn, s), x, z, seed,
                    Integer.parseInt(a.get("seasons")), WeatherSettings.DEFAULT.yearDays()));
            return;
        }

        if (a.containsKey("jumps")) {
            // --at "0,0 9000,-6000" looks at several places, --only 30 runs only the mode whose name starts with that.
            for (String at : a.getOrDefault("at", x + "," + z).split("[ ;]+")) {
                String[] xz = at.split(",");
                System.out.println("seed " + seed + " at " + at);
                JumpReport.print(src, a.containsKey("nojet") ? null : JetStream.of(wn, s), Integer.parseInt(xz[0]), Integer.parseInt(xz[1]), seed,
                        Integer.parseInt(a.get("jumps")), WeatherSettings.DEFAULT.yearDays(), Integer.parseInt(a.getOrDefault("runs", "3")), a.get("only"));
            }
            return;
        }

        if (a.containsKey("snowAt")) {
            // --snowAt <ground y above sea level>: a year in quarter-day jumps; prints each day the coldest column
            // temperature, the cell's snowpack and the layers the seasonal snow would lay at (x, z) (G1.4.7.9).
            double y = Double.parseDouble(a.get("snowAt")), yd = WeatherSettings.DEFAULT.yearDays();
            WeatherWorld w = new WeatherWorld(src, x, z, seed, start);
            if (!a.containsKey("nojet")) w.setJet(JetStream.of(wn, s));
            AtmosphereGrid g = w.active;
            int k = g.cellAt(x, z);
            System.out.printf("cell height %.0f, climate %.1f C, year %.0f days%n", g.cHeight[k], g.climateTempAt(k), yd);
            for (int d = 0; d < yd; d++) {
                double tMin = 99, tMax = -99, snowMax = 0; int layers = 0;
                for (int q = 0; q < 4; q++) {
                    w.step(g.day + 0.25);
                    SurfaceWeather.Column c = new SurfaceWeather.Snapshot(g).at(x + 0.5, y, z + 0.5);
                    tMin = Math.min(tMin, c.tempC()); tMax = Math.max(tMax, c.tempC()); snowMax = Math.max(snowMax, c.snowCm());
                    layers = Math.max(layers, SurfaceWeather.targetLayers(c, 8));
                }
                System.out.printf("day %5.1f %-6s tMin %6.1f snow %6.1f cm layers %d  tMax %6.1f, can lie above y %.0f, melts below y %.0f%n", g.day, Season.name(g.day, yd), tMin, snowMax, layers,
                        tMax, y + (tMin - 0.5) / SurfaceWeather.LAPSE, y + (tMax - 1) / SurfaceWeather.LAPSE);
            }
            return;
        }

        if (a.containsKey("storm")) {
            // --storm <minutes>: /tc weather storm at x,z after a short spin-up; prints what the player there gets.
            WeatherWorld w = new WeatherWorld(src, x, z, seed, start);
            if (!a.containsKey("nojet")) w.setJet(JetStream.of(wn, s));
            double st = 2.0 / Season.DAY_SECONDS;
            for (int k = 0; k < 300; k++) w.step(w.active.day + st);
            if (!a.containsKey("calm")) w.addStorm(x, z);
            stormTrace(w, x, z, Integer.parseInt(a.get("storm")));
            return;
        }

        long t0 = System.nanoTime();
        // --players "0,0 20000,0" runs the game's grids per player instead of one pair, and shows the first player's.
        java.util.function.DoubleConsumer step;
        AtmosphereGrid g, bg;
        JetStream jet = a.containsKey("nojet") ? null : JetStream.of(wn, s);
        if (a.containsKey("players")) {
            java.util.List<WeatherGrids.Player> who = new java.util.ArrayList<>();
            for (String at : a.get("players").split("[ ;]+")) {
                String[] xz = at.split(",");
                who.add(new WeatherGrids.Player(who.size(), Integer.parseInt(xz[0]), Integer.parseInt(xz[1])));
            }
            WeatherGrids w = new WeatherGrids(src, WeatherSettings.DEFAULT, WeatherSettings.BACKGROUND, seed);
            w.setJet(jet);
            step = day -> w.advance(who, day, (x0, z0, x1, z1) -> true);
            step.accept(start);
            g = w.activeAt(who.get(0).x(), who.get(0).z());
            bg = g.parent();
            System.out.printf("%d players: %d active + %d background grids%n", who.size(), w.actives().size(), w.backgrounds().size());
        } else {
            WeatherWorld w = new WeatherWorld(src, x, z, seed, start);
            w.setJet(jet);
            step = w::step;
            g = w.active;
            bg = w.background;
        }
        System.out.printf("Climate loaded in %.2f s (%d regions)%n", (System.nanoTime() - t0) / 1e9, cache.size());
        double stepDays = 2.0 / Season.DAY_SECONDS; // the in-game update interval: 2 s
        long simNs = 0; int steps = 0;
        for (int d = 0; d <= days; d++) {
            for (String layer : WeatherMapExport.LAYERS) {
                WeatherMapExport.write(g, layer, new File(out, String.format("day%02d_%s.png", d, layer)));
            }
            WeatherMapExport.write(bg, "overview", new File(out, String.format("day%02d_bg_overview.png", d)));
            WeatherMapExport.write(bg, "pressure", new File(out, String.format("day%02d_bg_pressure.png", d)));
            printStats(g, d);
            persistence(g);
            System.out.print("  background: ");
            printStats(bg, d);
            if (d == days) break;
            for (int k = 0; k < Season.DAY_SECONDS / 2; k++) {
                long s0 = System.nanoTime();
                step.accept(g.day + stepDays);
                simNs += System.nanoTime() - s0;
                steps++;
                markRain(g);
                if (a.containsKey("trace") && k % 50 == 0) {
                    int kc = g.n * g.n / 2 + g.n / 2;
                    AtmosphereGrid b = bg;
                    int kb = b.cellAt(g.originX + g.n * g.cs / 2.0, g.originZ + g.n * g.cs / 2.0);
                    System.out.printf("  %.2f t %.1f clim %.1f water %b wind %.2f,%.2f cover %.2f | bg t %.1f clim %.1f water %b wind %.2f,%.2f%n",
                            g.day, g.t[kc], g.climateTempAt(kc), g.isWater(kc), g.u[kc], g.v[kc], g.cover[kc],
                            b.t[kb], b.climateTempAt(kb), b.isWater(kb), b.u[kb], b.v[kb]);
                }
            }
        }
        if (a.containsKey("jump")) {
            double j = Double.parseDouble(a.get("jump"));
            long s0 = System.nanoTime();
            step.accept(g.day + j);
            System.out.printf("after a %.2f-day jump (%.0f ms): ", j, (System.nanoTime() - s0) / 1e6);
            printStats(g, days);
        }
        System.out.printf("Step: %.3f ms average over %d steps%nWrote %s%n", simNs / 1e6 / steps, steps, out.getAbsolutePath());
    }

    /** Steps the weather for the given minutes and prints, every 20 s, what an instrument at (x, z) reads and why. */
    static void stormTrace(WeatherWorld w, int x, int z, int minutes) {
        AtmosphereGrid g = w.active;
        double st = 2.0 / Season.DAY_SECONDS;
        double maxWind = 0, maxTop = 0; int gale = 0, firstGale = -1, wet = 0;
        for (int s = 0; s <= minutes * 30; s++) {
            if (s > 0) w.step(g.day + st);
            Instruments.Reading r = Instruments.Reading.of(g, x, 70, z);
            int k = g.cellAt(x, z);
            maxWind = Math.max(maxWind, r.windMs()); maxTop = Math.max(maxTop, g.cloudTop[k] - g.cloudBase[k]);
            if (r.windMs() >= 15) { gale++; if (firstGale < 0) firstGale = s * 2; }
            if (g.precip[k] > 0.02) wet++;
            if (s % (minutes > 60 ? 600 : 10) == 0) {
                AtmosphereGrid.Low near = null;
                for (AtmosphereGrid.Low l : g.activeLows()) if (near == null || Math.hypot(l.x - x, l.z - z) < Math.hypot(near.x - x, near.z - z)) near = l;
                System.out.printf("%4d s: wind %4.1f m/s (cell %4.1f) p %6.1f instab %4.1f precip %.2f %s tower %4.0f m h %.0f q %.3f qs %.3f cloud %.3f | low %s%n", s * 2,
                        r.windMs(), Math.hypot(g.u[k], g.v[k]) * 10, g.p[k], g.instab[k], g.precip[k],
                        AtmosphereGrid.PRECIP_NAMES[g.ptype[k]], g.cloudTop[k] - g.cloudBase[k], g.cHeight[k] + g.t[k] * 0, g.q[k], AtmosphereGrid.qs(g.t[k]), g.cloud[k],
                        near == null ? "-" : String.format("%.0f blocks, depth %.0f", Math.hypot(near.x - x, near.z - z), near.depth));
            }
        }
        System.out.printf("max wind %.1f m/s, gale %d s from %d s, tallest cloud %.0f m, precipitation %.1f%% of the time%n", maxWind, gale * 2, firstGale, maxTop, 100.0 * wet / (minutes * 30 + 1));
    }

    private static boolean[] lastRain, dayRain;
    private static long thunderCells, seenCells;

    /** Marks cells raining now; call every step. */
    static void markRain(AtmosphereGrid g) {
        if (dayRain == null) dayRain = new boolean[g.n * g.n];
        for (int k = 0; k < dayRain.length; k++) {
            if (g.precip[k] > 0.02) dayRain[k] = true;
            if (SurfaceWeather.thunders(g.instab[k], g.precip[k])) thunderCells++;
            seenCells++;
        }
    }

    /** Share of cells that rained during the day, and how many of those also rained the day before (1 = stuck). */
    static void persistence(AtmosphereGrid g) {
        if (dayRain == null) return;
        int c = g.n * g.n, now = 0, both = 0;
        for (int k = 0; k < c; k++) if (dayRain[k]) { now++; if (lastRain != null && lastRain[k]) both++; }
        System.out.printf("  rained during the day %d%%, of those also the day before %s; thunderstorm %.2f%% of the time%n", 100 * now / c,
                lastRain == null || now == 0 ? "-" : 100 * both / now + "%", 100.0 * thunderCells / Math.max(1, seenCells));
        thunderCells = seenCells = 0;
        lastRain = dayRain;
        dayRain = new boolean[c];
    }

    static void printStats(AtmosphereGrid g, int d) {
        int c = g.n * g.n, raining = 0, cloudy = 0, fog = 0;
        int[] types = new int[AtmosphereGrid.PRECIP_NAMES.length];
        double rhSum = 0, rhMax = 0, wMax = 0, tMin = 1e9, tMax = -1e9, pMin = 1e9, pMax = -1e9;
        for (int k = 0; k < c; k++) {
            if (g.precip[k] > 0.02) { raining++; types[g.ptype[k]]++; }
            if (g.cover[k] > 0.5) cloudy++;
            if (g.fog[k] > 0.5) fog++;
            tMin = Math.min(tMin, g.t[k]); tMax = Math.max(tMax, g.t[k]);
            pMin = Math.min(pMin, g.p[k]); pMax = Math.max(pMax, g.p[k]);
            wMax = Math.max(wMax, Math.hypot(g.u[k], g.v[k]) * 10);
            double rh = g.q[k] / AtmosphereGrid.qs(g.t[k]);
            rhSum += rh; rhMax = Math.max(rhMax, rh);
        }
        StringBuilder ty = new StringBuilder();
        for (int i = 1; i < types.length; i++) if (types[i] > 0) ty.append(' ').append(AtmosphereGrid.PRECIP_NAMES[i]).append('=').append(types[i]);
        System.out.printf("day %d (%s, %.2f): T %.1f..%.1f °C, p %.0f..%.0f hPa, cloudy %d%%, precip %d%%%s, fog %d%%, lows %d, wind max %.0f m/s, centre %.1f (climate %.1f), RH mean %.2f max %.2f%n",
                d, Season.name(g.day, g.settings.yearDays()), g.day, tMin, tMax, pMin, pMax, 100 * cloudy / c, 100 * raining / c,
                ty, 100 * fog / c, g.activeLows().size(), wMax,
                g.t[c / 2 + g.n / 2], g.climateTempAt(c / 2 + g.n / 2), rhSum / c, rhMax);
    }
}
