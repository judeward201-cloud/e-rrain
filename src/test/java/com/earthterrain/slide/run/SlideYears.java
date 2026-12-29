package com.earthterrain.slide.run;

import com.earthterrain.flood.watch.Sky;
import com.earthterrain.gen.chunk.RiverScan;
import com.earthterrain.gen.core.BiomeId;
import com.earthterrain.gen.core.RegionMaps;
import com.earthterrain.slide.SlideRate;
import com.earthterrain.slide.core.Slides;
import com.earthterrain.weather.core.AtmosphereGrid;
import com.earthterrain.weather.core.WeatherSettings;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.zip.InflaterInputStream;

/**
 * Counts the landslides near players over some years of the mod's own weather, without the game.
 * gradlew runBiomeAudit -PauditMain=com.earthterrain.slide.run.SlideYears --args="years/recorded years seed,x,z ..."
 * Players stand still in a grid over 16 km round each place (four regions: Slides keeps the maps of nine). Needs the weather that flood.watch.FloodYears keeps in build/flood-weather (so many recorded years, same places). One place a run, side by side, is quickest.
 */
public final class SlideYears {
    private static final double START = 48, YEAR = WeatherSettings.BACKGROUND.yearDays();
    private static final int STEP = 1000, SIDE = 8;

    public static void main(String[] a) throws Exception {
        Locale.setDefault(Locale.ROOT);
        int years = Integer.parseInt(a[0].split("/")[0]), recorded = Integer.parseInt(a[0].substring(a[0].indexOf('/') + 1));
        SlideRate[] rates = {SlideRate.RARE, SlideRate.NORMAL, SlideRate.OFTEN, SlideRate.VERY_OFTEN};
        String[] kinds = {"flat (steepest under 0.4)", "hills (0.4 to 0.9)", "mountains (over 0.9)"};
        int[][] count = new int[rates.length][3];
        double[][] blocks = new double[rates.length][3];
        int[] places = new int[3];
        for (int p = 1; p < a.length; p++) {
            String[] at = a[p].split(",");
            long seed = Long.parseLong(at[0]);
            int x = Integer.parseInt(at[1]), z = Integer.parseInt(at[2]);
            RiverScan.Source src = new RiverScan.Source(seed, Path.of("build/scan-regions-" + seed));
            int cs = src.settings().cellSize(), in = src.settings().cellsPerRegion(), size = cs * in;
            List<int[]> players = new ArrayList<>();
            List<GroundWater.Sample> points = new ArrayList<>();
            for (int j = -SIDE; j <= SIDE; j++) for (int i = -SIDE; i <= SIDE; i++) {
                int px = x + i * STEP, pz = z + j * STEP;
                RegionMaps m = src.region(Math.floorDiv(px, size), Math.floorDiv(pz, size));
                if (m.height[m.index(Math.floorDiv(px, cs), Math.floorDiv(pz, cs))] <= 0) continue;
                double steep = 0;
                for (int dj = -5; dj <= 5; dj++) for (int di = -5; di <= 5; di++) {
                    int ci = Math.floorDiv(px, cs) + di, cj = Math.floorDiv(pz, cs) + dj;
                    RegionMaps o = src.region(Math.floorDiv(ci, in), Math.floorDiv(cj, in));
                    steep = Math.max(steep, o.slope[o.index(ci, cj)]);
                }
                int kind = steep < 0.4 ? 0 : steep < 0.9 ? 1 : 2;
                places[kind]++;
                if (kind == 0) continue; // nothing there can slide
                players.add(new int[] {px, pz, kind});
                for (int[] q : GroundWater.around(px, pz, SlideWatch.RADIUS)) points.add(new GroundWater.Sample(q[0], q[1], 0, 0, 0));
            }
            points = new ArrayList<>(new java.util.LinkedHashSet<>(points));
            SlideWatch[] watch = new SlideWatch[rates.length];
            for (int r = 0; r < rates.length; r++) watch[r] = new SlideWatch(src);
            File kept = new File("build/flood-weather/" + seed + "_" + x + "_" + z + "_" + recorded + ".bin");
            double[] top = new double[points.size()], sum = new double[points.size()];
            long spent = 0;
            int hours = (int) ((YEAR - START + years * YEAR) * 24);
            try (DataInputStream f = new DataInputStream(new BufferedInputStream(new InflaterInputStream(Files.newInputStream(kept.toPath())), 1 << 16))) {
                AtmosphereGrid g = new AtmosphereGrid((u, v, o) -> { }, WeatherSettings.BACKGROUND, 0, 0, 0, 0);
                g.originX = f.readInt();
                g.originZ = f.readInt();
                Sky sky = Sky.of(g);
                Sky.Reading now = new Sky.Reading();
                byte[] row = new byte[g.n * g.n * 9];
                double[] base = new double[players.size()];
                for (int h = 1; h <= hours; h++) {
                    f.readFully(row);
                    java.nio.ByteBuffer b = java.nio.ByteBuffer.wrap(row);
                    for (int k = 0; k < g.n * g.n; k++) {
                        g.precip[k] = b.getShort() / 10000f;
                        g.t[k] = b.getShort() / 100f;
                        g.snow[k] = Short.toUnsignedInt(b.getShort()) / 20f;
                        g.soil[k] = b.getShort() / 30000f;
                        g.ptype[k] = b.get();
                    }
                    double day = START + h / 24.0;
                    List<GroundWater.Sample> s = new ArrayList<>(points.size());
                    for (GroundWater.Sample q : points) {
                        sky.read(q.x(), q.z(), now);
                        s.add(new GroundWater.Sample(q.x(), q.z(), now.rain, now.snow, now.temp));
                    }
                    long t0 = System.nanoTime();
                    for (int r = 0; r < rates.length; r++) {
                        watch[r].water.advance(s, day);
                        // Weather changes slowly: slopes are only asked where there is more water than usual.
                        for (int[] q : players) {
                            if (!(watch[r].water.extra(q[0], q[1], false) > 1)) continue;
                            List<Slides.Slide> all = watch[r].byWater(q[0], q[1], rates[r]);
                            if (all.isEmpty()) continue;
                            Slides.Slide one = all.get(0);
                            watch[r].slides.slid(one);
                            if (day < YEAR) continue;
                            count[r][q[2]]++;
                            blocks[r][q[2]] += one.volume();
                        }
                    }
                    spent += System.nanoTime() - t0;
                    if (day >= YEAR) for (int k = 0; k < points.size(); k++) {
                        double e = watch[1].water.extra(points.get(k).x() + 1, points.get(k).z() + 1, false);
                        if (e > top[k]) top[k] = e;
                    }
                }
            }
            double[] t = Arrays.stream(top).sorted().toArray();
            System.out.printf("%s: %d players on slopes, %d points; most mm over the usual in %d years: a tenth under %.0f, half %.0f, nine tenths %.0f, most %.0f; %.2f ms an hour for one player%n", a[p], players.size(), points.size(), years,
                    t[t.length / 10], t[t.length / 2], t[t.length * 9 / 10], t[t.length - 1], spent / 1e6 / hours / rates.length / Math.max(1, players.size()));
        }
        System.out.println("slides a year within " + SlideWatch.RADIUS + " blocks of a player who stays there (mean blocks each)");
        System.out.printf("%-28s %6s", "", "places");
        for (SlideRate r : rates) System.out.printf("  %-18s", r);
        System.out.println();
        for (int k = 0; k < 3; k++) {
            System.out.printf("%-28s %6d", kinds[k], places[k]);
            for (int r = 0; r < rates.length; r++) System.out.printf("  %-18s", String.format("%.3f (%.0f)", (double) count[r][k] / years / Math.max(1, places[k]), blocks[r][k] / Math.max(1, count[r][k])));
            System.out.println();
        }
    }
}
