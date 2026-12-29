package com.earthterrain.flood.run;

import com.earthterrain.flood.core.Flood;
import com.earthterrain.flood.core.FloodSim;
import com.earthterrain.flood.watch.FloodRate;
import com.earthterrain.flood.watch.Gauges;
import com.earthterrain.flood.watch.SkyShot;
import com.earthterrain.gen.chunk.RiverScan;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/**
 * When the water of a flood that starts by itself comes to each place along its river, beside what the warning says (G3.1.1.4): floods as after
 * {@code /tc flood rain}, over the mod's own ground. For every river and every 300 blocks down from its source: seconds from the warning until the river has
 * risen half a block and until water stands on land within 64 blocks.
 * gradlew runBiomeAudit -PauditMain=com.earthterrain.flood.run.FloodArrival --args="hours mm seed x z [seed x z ...]"
 */
public final class FloodArrival {
    private record River(RiverWatch.Warning told, int second, double[] along, int[] rises, int[] floods) {}

    public static void main(String[] a) throws Exception {
        Locale.setDefault(Locale.ROOT);
        for (int n = 2; n < a.length; n += 3) run(Long.parseLong(a[n]), Integer.parseInt(a[n + 1]), Integer.parseInt(a[n + 2]), Double.parseDouble(a[1]), Integer.parseInt(a[0]));
        System.exit(0);
    }

    private static void run(long seed, int x, int z, double mm, int hours) throws Exception {
        System.out.printf("seed %d at %d %d, %.0f mm%n", seed, x, z, mm);
        RiverScan.Source src = new RiverScan.Source(seed, Path.of("build/scan-regions-" + seed));
        int size = src.settings().cellSize() * src.settings().cellsPerRegion();
        FloodLand land = FloodLand.of(src, (x0, z0, x1, z1) -> CompletableFuture.completedFuture(null));
        RiverWatch.Finder finder = (px, pz) -> {
            Gauges find = new Gauges((rx, rz) -> Math.abs(rx - Math.floorDiv(px, size)) > 1 || Math.abs(rz - Math.floorDiv(pz, size)) > 1 ? null : src.region(rx, rz),
                    src.settings().cellsPerRegion(), src.settings().cellSize(), Gauges.Channels.BY_FLOW);
            return new RiverWatch.Found(find.find(px, pz, RiverWatch.RADIUS).stream().map(g -> find.place(g, 200)).toList(), true);
        };
        rivers.clear();
        int[] second = {0};
        java.util.Map<String, Integer> warned = new java.util.HashMap<>();
        List<River> all = new ArrayList<>();
        int cs = src.settings().cellSize();
        List<com.earthterrain.flood.watch.Place> places = finder.find(x, z).places();
        RiverWatch w = new RiverWatch(finder, cs, land::nearestRiver, told -> {
            // The whole way, not just the part that is warned of.
            long[] way = places.stream().map(com.earthterrain.flood.watch.Place::way).filter(v -> (int) (v[0] >> 32) * cs + cs / 2 == told.river()[0] && (int) v[0] * cs + cs / 2 == told.river()[1])
                    .findFirst().orElseThrow();
            int[] cellsAt = new int[2 * way.length];
            for (int k = 0; k < way.length; k++) {
                cellsAt[2 * k] = (int) (way[k] >> 32) * cs + cs / 2;
                cellsAt[2 * k + 1] = (int) way[k] * cs + cs / 2;
            }
            RiverWatch.Warning t = new RiverWatch.Warning(cellsAt, told.starts());
            warned.put(cellsAt[0] + " " + cellsAt[1], told.river().length / 2);
            int cells = t.river().length / 2;
            double[] along = new double[cells];
            for (int k = 1; k < cells; k++) along[k] = along[k - 1] + Math.hypot(t.river()[2 * k] - t.river()[2 * k - 2], t.river()[2 * k + 1] - t.river()[2 * k - 1]);
            all.add(new River(t, second[0], along, new int[cells], new int[cells]));
        });
        Flood f = new Flood(land);
        int[] here = {x, z};
        SkyShot dry = new SkyShot();
        w.follow(here, 5);
        w.rain(f, mm, 5, FloodRate.NORMAL, here);
        for (; second[0] < hours * 50; ) {
            second[0]++;
            for (int i = 0; i < 4; i++) {
                f.advance();
                while (land.waiting() > 0) Thread.sleep(1); // the ground is always there
            }
            if (second[0] % 5 == 0) w.follow(here, 5 + second[0] / 1200.0);
            if (second[0] % 50 == 0) w.hour(f, dry, 1, 5 + second[0] / 1200.0, FloodRate.NORMAL, here);
            for (River r : all) for (int k = 0; k < r.along.length; k++) if (r.rises[k] == 0 || r.floods[k] == 0) look(f.sim, land, r, k, second[0]);
        }
        for (River r : all) {
            var s = w.status().stream().filter(o -> Math.abs(o.gauge().pourX() - r.told.river()[0]) < 32 && Math.abs(o.gauge().pourZ() - r.told.river()[1]) < 32).findFirst().orElse(null);
            FloodLand.River v = land.nearestRiver(r.told.river()[0], r.told.river()[1]).join();
            System.out.printf(" river from %d %d, told at %d s, %.0f wide, %.1f deep, channel %.0f, pours %.0f%n", r.told.river()[0], r.told.river()[1], r.second, v.width(), v.depth(),
                    s == null ? 0 : s.gauge().channel(), s == null ? 0 : s.pours());
            double next = 0;
            StringBuilder b = new StringBuilder("  blocks along: river up, land wet (s after the warning):");
            for (int k = 0; k < r.along.length && r.along[k] < 4000; k++) {
                if (r.along[k] < next) continue;
                next += 300;
                b.append(String.format(" | %.0f%s, %d tiles (says %.0f): %s, %s", r.along[k], k < warned.get(r.told.river()[0] + " " + r.told.river()[1]) ? "" : " not warned",
                        Math.max(Math.abs(Math.floorDiv(r.told.river()[2 * k], 128) - Math.floorDiv(r.told.river()[0], 128)), Math.abs(Math.floorDiv(r.told.river()[2 * k + 1], 128) - Math.floorDiv(r.told.river()[1], 128))), r.told.seconds(r.told.river()[2 * k], r.told.river()[2 * k + 1]), r.rises[k] == 0 ? "-" : r.rises[k] - r.second, r.floods[k] == 0 ? "-" : r.floods[k] - r.second));
            }
            System.out.println(b);
        }
    }

    private static final java.util.Map<String, float[]> rivers = new java.util.HashMap<>();

    private static void look(FloodSim s, FloodLand land, River r, int k, int now) {
        int cx = r.told.river()[2 * k] / 2, cz = r.told.river()[2 * k + 1] / 2, up = 0, wet = 0;
        for (int j = -32; j <= 32; j += 2) for (int i = -32; i <= 32; i += 2) {
            double d = s.depth(cx + i, cz + j);
            if (d < 0.1) continue;
            int i0 = i, j0 = j;
            float[] river = rivers.computeIfAbsent(Math.floorDiv(cx + i, 64) + " " + Math.floorDiv(cz + j, 64), t -> {
                float[] v = land.river(Math.floorDiv(cx + i0, 64), Math.floorDiv(cz + j0, 64));
                return v == null ? new float[4096] : v;
            });
            if (river[Math.floorMod(cz + j, 64) * 64 + Math.floorMod(cx + i, 64)] > 0) {
                if (d > 0.5) up++;
            } else wet++;
        }
        if (r.rises[k] == 0 && up > 2) r.rises[k] = now;
        if (r.floods[k] == 0 && wet > 5) r.floods[k] = now;
    }
}
