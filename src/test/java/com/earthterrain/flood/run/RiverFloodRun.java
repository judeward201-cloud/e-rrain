package com.earthterrain.flood.run;

import com.earthterrain.flood.core.Flood;
import com.earthterrain.flood.watch.FloodRate;
import com.earthterrain.flood.watch.Gauge;
import com.earthterrain.flood.watch.Gauges;
import com.earthterrain.flood.watch.Place;
import com.earthterrain.flood.watch.Sky;
import com.earthterrain.flood.watch.SkyShot;
import com.earthterrain.gen.chunk.RiverScan;
import com.earthterrain.weather.core.AtmosphereGrid;
import com.earthterrain.weather.core.WeatherSettings;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/**
 * What {@code /tc flood rain} does over the mod's own ground, without the game: the rivers watched round a place, whether their drawn river is found, the
 * floods hour by hour until they are over, and what each part costs.
 * gradlew runBiomeAudit -PauditMain=com.earthterrain.flood.run.RiverFloodRun --args="seed x z mm hours"
 */
public final class RiverFloodRun {
    public static void main(String[] a) throws Exception {
        Locale.setDefault(Locale.ROOT);
        long seed = Long.parseLong(a[0]);
        int x = Integer.parseInt(a[1]), z = Integer.parseInt(a[2]), hours = Integer.parseInt(a[4]);
        RiverScan.Source src = new RiverScan.Source(seed, Path.of("build/scan-regions-" + seed));
        int size = src.settings().cellSize() * src.settings().cellsPerRegion();
        FloodLand land = FloodLand.of(src, (x0, z0, x1, z1) -> CompletableFuture.completedFuture(null));
        RiverWatch.Finder finder = (px, pz) -> {
            Gauges find = new Gauges((rx, rz) -> Math.abs(rx - Math.floorDiv(px, size)) > 1 || Math.abs(rz - Math.floorDiv(pz, size)) > 1 ? null : src.region(rx, rz),
                    src.settings().cellsPerRegion(), src.settings().cellSize(), Gauges.Channels.BY_FLOW);
            return new RiverWatch.Found(find.find(px, pz, RiverWatch.RADIUS).stream().map(g -> find.place(g, 200)).toList(), true);
        };
        finder.find(x, z); // makes the maps
        for (int i = 0; i < 3; i++) {
            long t0 = System.nanoTime();
            List<Place> p = finder.find(x, z).places();
            System.out.printf("%d gauges found in %.1f ms%n", p.size(), (System.nanoTime() - t0) / 1e6);
        }
        List<Place> places = finder.find(x, z).places();
        int drawn = 0;
        for (Place p : places) {
            Gauge g = p.gauge();
            long t0 = System.nanoTime();
            FloodLand.River v = land.nearestRiver(g.pourX(), g.pourZ()).join();
            int off = v == null ? -1 : Math.max(Math.abs(v.x() - g.pourX()), Math.abs(v.z() - g.pourZ()));
            if (off >= 0 && off <= 160) drawn++;
            System.out.printf("  gauge %d %d, water in at %d %d, %.2f km², %.1f h, channel %.0f | %s, %.1f s%n", g.x(), g.z(), g.pourX(), g.pourZ(), g.cells() * 0.001024, g.hours(), g.channel(),
                    v == null ? "no river" : String.format("river %d blocks off, %.0f wide, %.1f deep, carries %.0f", off, v.width(), v.depth(), v.carries()), (System.nanoTime() - t0) / 1e9);
        }
        System.out.printf("%d of %d have their river%n", drawn, places.size());

        AtmosphereGrid grid = new AtmosphereGrid((px, pz, o) -> { o.height = 50; o.rain = 0.5f; o.tempC = 10; }, WeatherSettings.BACKGROUND, x, z, 1, 0);
        SkyShot sky = null;
        for (int i = 0; i < 200; i++) {
            long t0 = System.nanoTime();
            sky = new SkyShot();
            for (Place p : places) sky.keep(p.gauge(), Sky.of(grid));
            if (i % 66 == 0) System.out.printf("weather copied in %.3f ms (time %d)%n", (System.nanoTime() - t0) / 1e6, i + 1);
        }

        RiverWatch w = new RiverWatch(finder, src.settings().cellSize(), land::nearestRiver, r -> System.out.println("  warning for the river at " + r.river()[0] + " " + r.river()[1]));
        Flood f = new Flood(land);
        int[] here = {x, z};
        SkyShot dry = new SkyShot();
        w.follow(here, 5);
        w.rain(f, Double.parseDouble(a[3]), 5, FloodRate.NORMAL, here);
        for (int h = 1; h <= hours; h++) {
            long t0 = System.nanoTime();
            double worst = 0;
            int moving = 0;
            for (int i = 0; i < 200 && !f.over(); i++) {
                long t1 = System.nanoTime();
                f.advance();
                worst = Math.max(worst, (System.nanoTime() - t1) / 1e6);
                moving = Math.max(moving, f.sim.awakeTiles());
            }
            double step = (System.nanoTime() - t0) / 1e6 / 200;
            t0 = System.nanoTime();
            w.follow(here, 5 + (h - 0.99) / 24);
            w.hour(f, dry, 1, 5 + h / 24.0, FloodRate.NORMAL, here);
            w.status();
            double watch = (System.nanoTime() - t0) / 1e6;
            t0 = System.nanoTime();
            f.watch = w.write();
            int bytes = f.write().length;
            System.out.printf("hour %d: %d sources, %.0f blocks³/s, %d tiles, %d move%s, water %.0f, gone %.0f | step %.1f ms (worst %.1f), watch %.2f ms, saving %.0f ms, %d KB%n", h, f.sources(), f.inflow(),
                    f.sim.tileCount(), moving, f.sim.full() ? " (limit)" : "", f.sim.volume(), f.sim.removed(), step, worst, watch, (System.nanoTime() - t0) / 1e6, bytes / 1024);
            if (h > 3 && f.over() && w.status().stream().allMatch(s -> s.state() == RiverWatch.State.NORMAL && s.times() < 3)) break;
        }
        System.exit(0);
    }
}
