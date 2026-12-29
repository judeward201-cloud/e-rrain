package com.earthterrain.gen.underground;

import com.earthterrain.gen.chunk.RiverScan;
import java.nio.file.Path;
import java.util.stream.IntStream;

/** Lists the underground rivers (G1.6.5) of the cells within r cells of the origin: --args="seed r". Prints way in, end, size and time. */
public final class CaveRiverScan {
    public static void main(String[] a) {
        long seed = Long.parseLong(a[0]);
        int r = Integer.parseInt(a[1]), n = 2 * r;
        RiverScan.Source src = new RiverScan.Source(seed, Path.of("build/slopeview-" + seed));
        CaveRivers rivers = new CaveRivers(src);
        int[] tries = IntStream.range(0, n * n).filter(i -> CaveRivers.tries(seed, (i % n - r) * CaveRivers.CELL, (i / n - r) * CaveRivers.CELL)).toArray();
        IntStream.of(tries).parallel().forEach(i -> rivers.at(i % n - r, i / n - r));
        int found = 0, wet = 0, fed = 0;
        for (int i : tries) {
            CaveRiver v = rivers.at(i % n - r, i / n - r);
            if (v == null) continue;
            found++;
            if (v.byWater) wet++;
            if (v.feed != null) fed++;
            System.out.printf("river: in %d %d %d, first pool %d, end %d %d %d, %.0f long, %d falls, lake %.0f wide%s%n", v.headX, v.groundY, v.headZ,
                    v.headLevel(), v.endX, v.endLevel(), v.endZ, v.length, v.falls(), 2 * v.lakeRadius, v.feed != null ? String.format(", stream from %d %d %d, %d columns", v.feed.fromX, v.feed.level, v.feed.fromZ, v.feed.columns) : v.byWater ? ", by water" : "");
            CaveRiverTest.Blocks b = new CaveRiverTest.Blocks(v);
            String wrong = "";
            if (v.feed != null) {
                RiverWorld arm = RiverWorld.arm(v, new com.earthterrain.gen.chunk.ColumnSampler(src));
                draw(arm, Path.of("build/cave-river-" + seed + "-" + fed + ".png"));
                String w = arm.armWrong();
                if (w != null) wrong = w;
            } else try { CaveRiverTest.assertStill(b, "water"); } catch (AssertionError e) { wrong = e.getMessage(); }
            double way = CaveRiverTest.walk(v, b);
            if (way >= 0) wrong += " stuck after " + way;
            if (!wrong.isEmpty()) System.out.println("  WRONG: " + wrong);
        }
        // Before sinkholes were looked for beside streams.
        CaveRivers.STREAMS = false;
        CaveRivers old = new CaveRivers(src);
        long before = IntStream.of(tries).parallel().filter(i -> old.at(i % n - r, i / n - r) != null).count();
        CaveRivers.STREAMS = true;
        System.out.printf("seed %d: %d rivers without looking for streams%n", seed, before);
        // Time of a plan, regions loaded.
        CaveRivers again = new CaveRivers(src);
        long t0 = System.nanoTime(), worst = 0;
        int k = 0;
        for (; k < tries.length && System.nanoTime() - t0 < 10e9; k++) {
            long t = System.nanoTime();
            again.at(tries[k] % n - r, tries[k] / n - r);
            worst = Math.max(worst, System.nanoTime() - t);
        }
        System.out.printf("seed %d: %d rivers (%d by water, %d fed by a stream) in %.0f km2, %d cells tried; plan %.0f ms, worst %.0f%n", seed, found, wet, fed,
                n * n * 1.048576, tries.length, (System.nanoTime() - t0) / 1e6 / Math.max(1, k), worst / 1e6);
        // Time added to a chunk: with a river (reading its columns), and without (asking the cell). Second round, warmed up.
        for (int round = 0; round < 2; round++) {
            long in = 0, out = 0, sum = 0;
            int with = 0, none = 0;
            for (int i : tries) {
                CaveRiver v = rivers.at(i % n - r, i / n - r);
                if (v == null) continue;
                int x0 = (i % n - r) * CaveRivers.CELL, z0 = (i / n - r) * CaveRivers.CELL;
                for (int z = z0; z < z0 + CaveRivers.CELL; z += 16) for (int x = x0; x < x0 + CaveRivers.CELL; x += 16) {
                    long t = System.nanoTime();
                    CaveRiver q = rivers.near(x, z);
                    if (q == null) { out += System.nanoTime() - t; none++; continue; }
                    CaveRiver.Reader rd = q.reader();
                    for (int b = 0; b < 256; b++) if (rd.column(x + (b & 15), z + (b >> 4))) sum += rd.out[0];
                    in += System.nanoTime() - t; with++;
                }
            }
            if (round == 1) System.out.printf("chunks with a river: %d, %.3f ms each; without: %.5f ms (%d)%n", with, in / 1e6 / Math.max(1, with), out / 1e6 / Math.max(1, none), sum);
        }
    }

    /** The ground and water round a sinkhole from above, shaded, 8 pixels a block. */
    private static void draw(RiverWorld w, Path file) {
        CaveRiverTest.Blocks b = w.b;
        int[] top = new int[b.w * b.d];
        for (int i = 0; i < top.length; i++) {
            int y = b.lo + b.h - 1;
            while (y > b.lo && b.at(b.x0 + i % b.w, y, b.z0 + i / b.w) == CaveRiver.AIR) y--;
            top[i] = y;
        }
        var img = new java.awt.image.BufferedImage(b.w * 8, b.d * 8, java.awt.image.BufferedImage.TYPE_INT_RGB);
        for (int i = 0; i < top.length; i++) {
            int x = i % b.w, z = i / b.w, y = top[i], up = top[Math.max(0, z - 1) * b.w + Math.max(0, x - 1)];
            byte c = b.at(b.x0 + x, y, b.z0 + z);
            double light = Math.max(0.35, Math.min(1.25, 1 + 0.12 * (y - up))) * Math.max(0.3, Math.min(1, 1 + 0.02 * (y - w.river.groundY)));
            int red = c >= CaveRiver.WATER ? 50 : c == CaveRiver.TURF ? 150 : 110, green = c >= CaveRiver.WATER ? 100 : 160, blue = c >= CaveRiver.WATER ? 220 : 80;
            int rgb = (int) Math.min(255, red * light) << 16 | (int) Math.min(255, green * light) << 8 | (int) Math.min(255, blue * light);
            for (int q = 0; q < 64; q++) img.setRGB(x * 8 + q % 8, z * 8 + q / 8, rgb);
        }
        try { javax.imageio.ImageIO.write(img, "png", file.toFile()); } catch (java.io.IOException e) { throw new java.io.UncheckedIOException(e); }
    }
}
