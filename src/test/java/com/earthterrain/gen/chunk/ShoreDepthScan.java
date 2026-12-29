package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.RegionMaps;
import com.earthterrain.gen.core.RockField;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * How deep the sea is at 32 to 1024 blocks from open shore, by the kind of coast (G1.9.38), on the finished region maps (49 x 49 km).
 * Every sea cell counts for the shore cell nearest to it. "seed ..." (without and with the shelf); "border seed": how far neighbour regions are apart; "lines seed x0,z0,x1,z1 ..." prints heights every 32 blocks along lines instead;
 * -Dnotches=only: compares without and with {@link com.earthterrain.gen.core.Shelf#NOTCHES} (G1.9.42) instead of the whole shelf;
 * "at seed x,z ..." compares every block of 161 x 161 round places;
 * "shore seed" counts blocks that are land with the shelf and sea without, or the other way round; "map seed out.png x0,z0,x1,z1" draws the depth without (left) and with.
 * gradlew runBiomeAudit -PauditMain=com.earthterrain.gen.chunk.ShoreDepthScan --args="42"
 */
public final class ShoreDepthScan {
    static final int R0 = -3, R1 = 2, CELL = 32, FAR = 34;
    static final int[] AT = {32, 64, 128, 256, 512, 1024};
    static final String[] KIND = {"range at the sea", "volcano", "fjord", "delta", "hard cliff", "chalk", "lowland", "other"};

    public static void main(String[] a) throws Exception {
        if (a[0].equals("lines")) {
            RiverScan.Source src = new RiverScan.Source(Long.parseLong(a[1]), Path.of("build/scan-regions-" + a[1]));
            for (int i = 2; i < a.length; i++) line(src, a[i]);
            return;
        }
        if (a[0].equals("shore")) { shore(Long.parseLong(a[1]), a.length > 2 ? a[2] : ""); return; }
        if (a[0].equals("at")) { at(a); return; }
        if (a[0].equals("border")) { border(Long.parseLong(a[1])); return; }
        if (a[0].equals("map")) { map(Long.parseLong(a[1]), new java.io.File(a[2]), RangeShoreScan.ints(a[3])); return; }
        for (String s : a) for (int on = 0; on < 2; on++) scan(Long.parseLong(s), on);
    }

    private static void line(RiverScan.Source src, String spec) {
        int[] p = RangeShoreScan.ints(spec);
        double len = Math.hypot(p[2] - p[0], p[3] - p[1]);
        StringBuilder sb = new StringBuilder("line " + spec + ":");
        for (int d = 0; d <= len; d += 32) sb.append(String.format(" %d:%.0f", d, RangeShoreScan.smooth(src, p[0] + (p[2] - p[0]) * d / len, p[1] + (p[3] - p[1]) * d / len)));
        System.out.println(sb);
    }

    /** Regions without (0) or with (1) the shelf. */
    private static RiverScan.Source source(long seed, int on) {
        if (System.getProperty("notches") != null) com.earthterrain.gen.core.Shelf.NOTCHES = on == 1;
        else com.earthterrain.gen.core.Shelf.ENABLED = on == 1;
        return new RiverScan.Source(seed, Path.of("build/scan-regions-" + seed));
    }

    /** How far two neighbour regions are apart in the sea along the borders both cover (blocks), without and with the shelf. */
    private static void border(long seed) {
        for (int on = 0; on < 2; on++) {
            RiverScan.Source src = source(seed, on);
            List<Double> v = new ArrayList<>();
            double worst = 0;
            int wx = 0, wz = 0;
            for (int rz = -2; rz < 2; rz++) for (int rx = -2; rx < 2; rx++) {
                RegionMaps a = src.region(rx, rz), b = src.region(rx + 1, rz);
                for (int gj = rz * a.inner; gj < (rz + 1) * a.inner; gj++) for (int k = -5; k < 5; k++) {
                    int gi = (rx + 1) * a.inner + k;
                    float p = a.height[a.index(gi, gj)], q = b.height[b.index(gi, gj)];
                    if (p > 0 || q > 0) continue;
                    v.add((double) Math.abs(p - q));
                    if (Math.abs(p - q) > worst) { worst = Math.abs(p - q); wx = gi * CELL; wz = gj * CELL; }
                }
            }
            double[] d = v.stream().mapToDouble(x -> x).sorted().toArray();
            System.out.printf("border seed %d %s: %d sea cells, apart mean %.2f q90 %.2f q99 %.2f max %.1f at %d,%d%n", seed, on == 1 ? "with" : "without", d.length, Arrays.stream(d).average().orElse(0), d[d.length * 9 / 10], d[d.length * 99 / 100], worst, wx, wz);
        }
    }

    private static void at(String[] a) {
        RiverScan.Source[] src = new RiverScan.Source[2];
        int w = 161;
        int[][] y = new int[a.length][];
        for (int on = 0; on < 2; on++) {
            src[on] = source(Long.parseLong(a[1]), on);
            for (int i = 2; i < a.length; i++) {
                int[] p = RangeShoreScan.ints(a[i]), was = y[i], now = y[i] = new int[w * w];
                ColumnSampler cs = new ColumnSampler(src[on]);
                ColumnSampler.Column c = new ColumnSampler.Column();
                cs.prepareRivers(p[0] - 80, p[1] - 80, p[0] + 80, p[1] + 80);
                for (int k = 0; k < w * w; k++) { cs.sampleCore(p[0] - 80 + k % w, p[1] - 80 + k / w, c); now[k] = c.surfaceY; }
                if (on == 0) continue;
                int toLand = 0, toSea = 0, land = 0, moved = 0, lifted = 0, lowest = 999, lowestNow = 999;
                for (int k = 0; k < w * w; k++) {
                    if (was[k] < 62 && now[k] >= 62) toLand++;
                    if (was[k] >= 62) { land++; if (now[k] < 62) toSea++; else if (now[k] != was[k]) moved++; }
                    else if (now[k] > was[k]) lifted++;
                    lowest = Math.min(lowest, was[k]);
                    lowestNow = Math.min(lowestNow, now[k]);
                }
                System.out.printf("at %s: land %d of %d, sea to land %d, land to sea %d, land of another height %d; sea floor lifted %d, lowest y %d -> %d%n", a[i], land, w * w, toLand, toSea, moved, lifted, lowest, lowestNow);
            }
        }
    }

    private static void shore(long seed, String off) {
        if (off.contains("cliffs")) SeaCliffs.ENABLED = false;
        if (off.contains("coves")) Coves.ENABLED = false;
        int w = 128, windows = 144;
        int[][][] y = new int[2][windows][];
        for (int on = 0; on < 2; on++) {
            RiverScan.Source src = source(seed, on);
            int[][] to = y[on];
            java.util.stream.IntStream.range(0, windows).parallel().forEach(q -> {
                int x0 = (q % 12 - 6) * 3000 + 1024, z0 = (q / 12 - 6) * 3000 + 1024;
                ColumnSampler cs = new ColumnSampler(src);
                ColumnSampler.Column c = new ColumnSampler.Column();
                cs.prepareRivers(x0, z0, x0 + 4 * w - 1, z0 + 4 * w - 1);
                to[q] = new int[w * w];
                for (int k = 0; k < w * w; k++) { cs.sampleCore(x0 + k % w * 4, z0 + k / w * 4, c); to[q][k] = c.surfaceY; }
            });
        }
        int edge = 0, toLand = 0, toSea = 0, moved = 0, land = 0, lower = 0;
        for (int q = 0; q < windows; q++) for (int k = 0; k < w * w; k++) {
            int a = y[0][q][k], b = y[1][q][k];
            if (k % w > 0 && a >= 62 != y[0][q][k - 1] >= 62) edge++;
            if (a < 62 && b >= 62) { toLand++; }
            if (a >= 62 && b < 62) toSea++;
            if (a >= 62) { land++; if (a != b) moved++; }
            if (b < a - 1) lower++;
        }
        System.out.printf("seed %d: columns %d (every 4th block), land %d, shore crossings %d; sea to land %d, land to sea %d, land with another height %d, lowered by 2+ %d; off: %s%n", seed, windows * w * w, land, edge, toLand, toSea, moved, lower, off);
        for (int q = 0; q < windows; q++) {
            int m = 0, at = 0, sum = 0;
            for (int k = 0; k < w * w; k++) if (y[0][q][k] >= 62 && y[1][q][k] < 62) { m++; at = k; sum += y[0][q][k] - 62; }
            int other = 0, first = 0;
            for (int k = 0; k < w * w; k++) if (y[0][q][k] >= 62 && y[1][q][k] != y[0][q][k] && other++ == 0) first = k;
            if (other > 0) System.out.printf("  window with %d land columns of another height, first %d,%d%n", other, (q % 12 - 6) * 3000 + 1024 + first % w * 4, (q / 12 - 6) * 3000 + 1024 + first / w * 4);
            if (m > 40) System.out.printf("  window with %d land to sea, mean height before %.1f, last %d,%d%n", m, (double) sum / m, (q % 12 - 6) * 3000 + 1024 + at % w * 4, (q / 12 - 6) * 3000 + 1024 + at / w * 4);
        }
    }

    private static void map(long seed, java.io.File out, int[] p) throws Exception {
        int step = Math.max(8, (int) Math.ceil((p[2] - p[0]) / 512.0)), w = (p[2] - p[0]) / step, hh = (p[3] - p[1]) / step;
        var img = new java.awt.image.BufferedImage(2 * w + 8, hh, java.awt.image.BufferedImage.TYPE_INT_RGB);
        for (int on = 0; on < 2; on++) {
            RiverScan.Source src = source(seed, on);
            for (int k = 0; k < w * hh; k++) {
                double bx = p[0] + k % w * step, bz = p[1] + k / w * step, v = RangeShoreScan.smooth(src, bx, bz);
                double sh = RangeShoreScan.smooth(src, bx - 24, bz - 24) - RangeShoreScan.smooth(src, bx + 24, bz + 24);
                double d = Math.min(1, -v / 180), l = Math.max(0.5, Math.min(1.3, 1 - sh / 120));
                int rgb = v > 0 ? RangeShoreScan.colour(v, l) : (int) (Math.min(1, l) * (150 - 140 * d)) << 16 | (int) (Math.min(1, l) * (225 - 190 * d)) << 8 | (int) (Math.min(1, l) * (225 - 130 * d));
                img.setRGB(on * (w + 8) + k % w, k / w, rgb);
            }
        }
        javax.imageio.ImageIO.write(img, "png", out);
    }

    static void scan(long seed, int on) {
        RiverScan.Source src = source(seed, on);
        int in = src.region(0, 0).inner, n = (R1 - R0 + 1) * in, o = R0 * in;
        float[] h = new float[n * n], pre = new float[n * n];
        boolean[] low = new boolean[n * n];
        for (int rz = R0; rz <= R1; rz++) for (int rx = R0; rx <= R1; rx++) {
            RegionMaps m = src.region(rx, rz);
            for (int j = 0; j < in; j++) for (int i = 0; i < in; i++) {
                int k = m.index(rx * in + i, rz * in + j), g = ((rz - R0) * in + j) * n + (rx - R0) * in + i;
                h[g] = m.height[k];
                pre[g] = m.preHeight[k];
                low[g] = m.height[k] <= 0 && !m.isLake(k);
            }
        }
        boolean[] sea = open(low, n);
        var deltas = src.wn.deltas.near(o * CELL, o * CELL, (o + n) * CELL, (o + n) * CELL);
        RockField rf = new RockField(src.wn);
        // Kind of every open shore cell; -1 not a shore, -2 a sheltered one.
        int[] kind = new int[n * n], count = new int[KIND.length];
        Arrays.fill(kind, -1);
        for (int j = FAR; j < n - FAR; j++) for (int i = FAR; i < n - FAR; i++) {
            int k = j * n + i;
            if (sea[k] || !(sea[k - 1] || sea[k + 1] || sea[k - n] || sea[k + n])) continue;
            int wet = 0, all = 0;
            double m320 = 0, m640 = 0, wall = 0;
            boolean cut = false;
            for (int dj = -20; dj <= 20; dj++) for (int di = -20; di <= 20; di++) {
                double d = Math.sqrt(di * di + dj * dj) * CELL;
                if (d > 640) continue;
                int q = k + dj * n + di;
                if (d <= 320) { all++; if (sea[q]) wet++; m320 = Math.max(m320, h[q]); }
                if (d <= 100) { wall = Math.max(wall, h[q]); cut |= sea[q] && pre[q] > 3 && h[q] < -8; }
                m640 = Math.max(m640, h[q]);
            }
            if (wet < 0.25 * all) { kind[k] = -2; continue; }
            int x = (o + i) * CELL + 16, z = (o + j) * CELL + 16;
            rf.column(x, z);
            boolean delta = false;
            for (var d : deltas) for (int t = 0; t < 9 && !delta; t++) delta = d.sediment(x + (t % 3 - 1) * 200, z + (t / 3 - 1) * 200) > 0.5;
            boolean volcano = src.wn.volcanoes.in(x - 300, z - 300, x + 300, z + 300).stream().anyMatch(v -> Math.hypot(v.x() - x, v.z() - z) < v.radius());
            kind[k] = volcano ? 1 : cut ? 2 : delta ? 3 : m640 >= 300 ? 0 : wall >= 15 && rf.rock(2) == RockField.CHALK ? 5
                    : wall >= 15 && rf.hardness(2) >= WaveWear.HARD ? 4 : m320 < 40 ? 6 : 7;
            count[kind[k]]++;
        }
        // Nearest shore cell of every sea cell, and how far it is.
        List<List<List<Double>>> depth = new ArrayList<>();
        for (int t = 0; t < KIND.length; t++) { depth.add(new ArrayList<>()); for (int d : AT) depth.get(t).add(new ArrayList<>()); }
        for (int j = FAR; j < n - FAR; j++) for (int i = FAR; i < n - FAR; i++) {
            int k = j * n + i;
            if (!sea[k]) continue;
            int best = FAR * FAR, at = -1;
            for (int dj = -FAR; dj <= FAR; dj++) for (int di = -FAR; di <= FAR; di++) {
                int r = di * di + dj * dj, q = k + dj * n + di;
                if (r < best && !low[q]) { best = r; at = q; }
            }
            if (at < 0 || kind[at] < 0) continue;
            double d = Math.sqrt(best) * CELL;
            for (int t = 0; t < AT.length; t++) if (Math.abs(d - AT[t]) <= Math.max(8, AT[t] / 16.0)) depth.get(kind[at]).get(t).add((double) -h[k]);
        }
        int open = Arrays.stream(count).sum();
        System.out.println("== seed " + seed + (on == 1 ? " with" : " without") + " shelf: open shore cells " + open + "; depth q10/q50/q90 at blocks from shore, and share over 40 deep at 128, over 100 at 256");
        for (int t = 0; t < KIND.length; t++) {
            if (count[t] == 0) continue;
            StringBuilder sb = new StringBuilder(String.format("  %-16s %4.1f%%", KIND[t], 100.0 * count[t] / open));
            for (int d = 0; d < AT.length; d++) {
                double[] v = depth.get(t).get(d).stream().mapToDouble(e -> e).sorted().toArray();
                if (v.length > 0) sb.append(String.format("  %d: %.0f/%.0f/%.0f", AT[d], v[v.length / 10], v[v.length / 2], v[v.length * 9 / 10]));
            }
            sb.append(String.format("  | %.0f%% %.0f%%", share(depth.get(t).get(2), 40), share(depth.get(t).get(3), 100)));
            System.out.println(sb);
        }
    }

    private static double share(List<Double> v, double over) {
        return v.isEmpty() ? 0 : 100.0 * v.stream().filter(d -> d > over).count() / v.size();
    }

    /** Water joined to 2 km2 or more. */
    static boolean[] open(boolean[] low, int n) {
        boolean[] sea = new boolean[n * n], seen = new boolean[n * n];
        int[] st = new int[n * n];
        for (int s = 0; s < n * n; s++) if (low[s] && !seen[s]) {
            int top = 0, cur = 0;
            st[top++] = s;
            seen[s] = true;
            while (cur < top) {
                int k = st[cur++], i = k % n;
                for (int q : new int[] {i > 0 ? k - 1 : -1, i < n - 1 ? k + 1 : -1, k - n, k + n < n * n ? k + n : -1}) if (q >= 0 && low[q] && !seen[q]) { seen[q] = true; st[top++] = q; }
            }
            if (top >= 2000) for (int q = 0; q < top; q++) sea[st[q]] = true;
        }
        return sea;
    }
}
