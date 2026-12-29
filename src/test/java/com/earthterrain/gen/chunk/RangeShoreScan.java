package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.Grid;
import com.earthterrain.gen.core.RegionMaps;
import com.earthterrain.gen.core.Terrain;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.imageio.ImageIO;

/**
 * Ranges that meet the sea (G1.9.26): how much coast has a high peak close by, how steep the ground rises to it, and whether it has a foot.
 * gradlew runBiomeAudit -PauditMain=com.earthterrain.gen.chunk.RangeShoreScan --args="seed" measures a 49 km square on the finished region maps;
 * "profile seed x0,z0,x1,z1 ..." prints heights over the sea along lines; "map seed out.png x0,z0,x1,z1" a shaded map;
 * "view seed out.png x,z,tx,tz[,size]" the ground as seen from a person at x,z (or from a boat) who looks at tx,tz; stand on water or open ground, on a slope the nearest blocks fill the picture.
 * "ground seed" does the scan on the ground before erosion, without region maps (well under a minute).
 * "fjords seed" counts fjords in the continental plan.
 * With tools/testq.py: set ORG_GRADLE_PROJECT_auditMain to this class instead of -PauditMain.
 */
public final class RangeShoreScan {
    static final int R0 = -3, R1 = 2, CELL = 32, REACH = 30;

    public static void main(String[] a) throws Exception {
        String mode = Character.isLetter(a[0].charAt(0)) ? a[0] : "scan";
        long seed = Long.parseLong(a[mode.equals("scan") ? 0 : 1]);
        RiverScan.Source src = new RiverScan.Source(seed, Path.of("build/rangeshore-" + seed));
        switch (mode) {
            case "profile" -> { for (int i = 2; i < a.length; i++) profile(src, a[i]); }
            case "map" -> map(src, new File(a[2]), a[3]);
            case "view" -> view(src, new File(a[2]), a[3]);
            case "ground" -> { ground = true; scan(src, seed); }
            case "fjords" -> fjords(src, seed);
            default -> scan(src, seed);
        }
    }

    /** Rivers of the continental plan that end in a fjord, over 131 km square round the origin (G1.9.15.1). */
    static void fjords(RiverScan.Source src, long seed) {
        int with = 0, pieces = 0;
        StringBuilder at = new StringBuilder();
        for (var sg : com.earthterrain.gen.core.ContinentalPlan.segmentsNear(src.noise()::plan, -65536, -65536, 65535, 65535)) {
            int p = 0;
            for (int k = 0; k < com.earthterrain.gen.core.ContinentalPlan.CARVE_PIECES; k++) if (sg.fjord(k)) p++;
            if (p > 0) { with++; pieces += p; at.append(String.format(" %.0f,%.0f", sg.bx(), sg.bz())); }
        }
        System.out.println("seed " + seed + ": " + with + " fjord segments, " + pieces + " pieces at" + at);
        // The mouths nearest the origin with the temperature of the sea there (finished maps), for FjordTest.
        String mouths = com.earthterrain.gen.core.ContinentalPlan.segmentsNear(src.noise()::plan, -65536, -65536, 65535, 65535).stream()
                .filter(sg -> sg.next() < 0 && sg.fjord(com.earthterrain.gen.core.ContinentalPlan.CARVE_PIECES - 1))
                .sorted(java.util.Comparator.comparingDouble(sg -> Math.hypot(sg.bx(), sg.bz()))).limit(24).toList().parallelStream().map(sg -> {
                    int gi = Math.floorDiv((int) sg.bx(), CELL), gj = Math.floorDiv((int) sg.bz(), CELL);
                    RegionMaps m = src.region(Math.floorDiv(gi, 256), Math.floorDiv(gj, 256));
                    return String.format(" %.0f,%.0f:%.1fC", sg.bx(), sg.bz(), m.tsl[m.index(gi, gj)] * 50 - 15);
                }).collect(java.util.stream.Collectors.joining());
        System.out.println("  mouths" + mouths);
    }

    static int[] ints(String s) { return Arrays.stream(s.split(",")).mapToInt(Integer::parseInt).toArray(); }

    /** Height over the sea on the region maps (cell values). */
    static float height(RiverScan.Source src, int gi, int gj) {
        int in = src.region(0, 0).inner;
        RegionMaps m = src.region(Math.floorDiv(gi, in), Math.floorDiv(gj, in));
        return m.height[m.index(gi, gj)];
    }

    /** Scan the ground before erosion instead of the finished maps. */
    static boolean ground;

    static void scan(RiverScan.Source src, long seed) {
        int in = ground ? 256 : src.region(0, 0).inner, n = (R1 - R0 + 1) * in, o = R0 * in;
        float[] h = new float[n * n], pre = new float[n * n];
        boolean[] low = new boolean[n * n], sea = new boolean[n * n];
        if (ground) java.util.stream.IntStream.range(0, n).parallel().forEach(j -> {
            for (int i = 0; i < n; i++) {
                int g = j * n + i;
                h[g] = pre[g] = (float) Terrain.heightAt(src.noise(), src.settings(), (o + i + 0.5) * CELL, (o + j + 0.5) * CELL, 0);
                low[g] = h[g] <= 0;
            }
        });
        else for (int rz = R0; rz <= R1; rz++) for (int rx = R0; rx <= R1; rx++) {
            RegionMaps m = src.region(rx, rz);
            for (int j = 0; j < in; j++) for (int i = 0; i < in; i++) {
                int k = m.index(rx * in + i, rz * in + j), g = ((rz - R0) * in + j) * n + (rx - R0) * in + i;
                h[g] = m.height[k];
                pre[g] = m.preHeight[k];
                low[g] = m.height[k] <= 0 && !m.isLake(k);
            }
        }
        // The sea: open water of 2 km2 or more.
        int[] st = new int[n * n];
        boolean[] seen = new boolean[n * n];
        for (int s = 0; s < n * n; s++) if (low[s] && !seen[s]) {
            int top = 0, cur = 0;
            st[top++] = s; seen[s] = true;
            while (cur < top) {
                int k = st[cur++], i = k % n, j = k / n;
                for (int d = 0; d < 4; d++) {
                    int a = i + (d == 0 ? 1 : d == 1 ? -1 : 0), b = j + (d == 2 ? 1 : d == 3 ? -1 : 0);
                    if (a < 0 || b < 0 || a >= n || b >= n || seen[b * n + a] || !low[b * n + a]) continue;
                    seen[b * n + a] = true; st[top++] = b * n + a;
                }
            }
            if (top >= 2000) for (int q = 0; q < top; q++) sea[st[q]] = true;
        }
        // Where land sank under the sea there may be a fjord without shelf (Shelf.troughs), or a single cell that slid off beside a deep floor (shelf since G1.9.39).
        int sunk = 0, alone = 0, deep = 0;
        StringBuilder holes = new StringBuilder();
        for (int j = 6; j < n - 6; j++) for (int i = 6; i < n - 6; i++) {
            int k = j * n + i;
            if (h[k] < -60 && sea[k]) {
                boolean shore = false;
                for (int b = -3; b <= 3 && !shore; b++) for (int d = -3; d <= 3; d++) if (h[k + b * n + d] > 0) { shore = true; break; }
                if (shore) deep++;
            }
            if (h[k] >= -10 || pre[k] <= 2) continue;
            sunk++;
            int by = 0;
            for (int b = -4; b <= 4; b++) for (int d = -4; d <= 4; d++) if (h[k + b * n + d] < -10 && pre[k + b * n + d] > 2) by++;
            if (by > 3) continue;
            alone++;
            if (alone <= 12) holes.append(String.format(" %d,%d", (o + i) * CELL, (o + j) * CELL));
        }
        System.out.printf("  sunk land cells %d, %d of them in groups of 3 or less; sea over 60 deep within 96 of land: %d cells; at%s%n", sunk, alone, deep, holes);
        int coast = 0, openCoast = 0;
        int[][] near = new int[2][6];
        List<double[]> spots = new ArrayList<>();
        List<double[]> feet = new ArrayList<>();
        for (int j = REACH; j < n - REACH; j++) for (int i = REACH; i < n - REACH; i++) {
            int k = j * n + i;
            if (sea[k] || !(sea[k - 1] || sea[k + 1] || sea[k - n] || sea[k + n])) continue;
            int wet = 0, all = 0;
            double m320 = 0, m640 = 0, m960 = 0, best = 0, wall = 0;
            int bi = 0, bj = 0;
            for (int dj = -REACH; dj <= REACH; dj++) for (int di = -REACH; di <= REACH; di++) {
                double d = Math.sqrt(di * di + dj * dj) * CELL;
                if (d > 960) continue;
                int q = (j + dj) * n + i + di;
                if (d <= 320) { all++; if (sea[q]) wet++; }
                if (sea[q]) continue;
                double v = h[q];
                if (d <= 100) wall = Math.max(wall, v);
                if (d <= 320) m320 = Math.max(m320, v);
                if (d <= 640 && v > m640) { m640 = v; bi = di; bj = dj; }
                m960 = Math.max(m960, v);
                if (v >= 300) best = Math.max(best, v / (d + CELL / 2.0));
            }
            boolean open = wet >= 0.25 * all;
            coast++;
            if (open) openCoast++;
            for (int c = 0; c < 2; c++) {
                if (c == 1 && !open) continue;
                if (m320 >= 300) near[c][0]++;
                if (m640 >= 300) near[c][1]++;
                if (m640 >= 500) near[c][2]++;
                if (m960 >= 700) near[c][3]++;
                if (best >= 1) near[c][4]++;
                if (wall >= 120) near[c][5]++;
            }
            if (open && m640 >= 400) {
                double[] f = new double[7];
                int[] at = {64, 128, 256, 384, 512};
                double len = Math.hypot(bi, bj);
                for (int t = 0; t < 5; t++) {
                    double g = Math.min(len, at[t] / (double) CELL) / len;
                    f[t] = Math.max(0, h[(j + (int) Math.round(bj * g)) * n + i + (int) Math.round(bi * g)]);
                }
                f[5] = m640 / (len * CELL);
                f[6] = wall;
                feet.add(f);
                spots.add(new double[]{m640, (o + i) * CELL, (o + j) * CELL, (o + i + bi) * CELL, (o + j + bj) * CELL, len * CELL, wall, m960, pre[(j + bj) * n + i + bi]});
            }
        }
        int[] over = new int[3];
        for (float v : h) { if (v >= 300) over[0]++; if (v >= 700) over[1]++; if (v >= 1000) over[2]++; }
        System.out.printf("seed %d: cells over 300 / 700 / 1000: %d / %d / %d%n", seed, over[0], over[1], over[2]);
        System.out.printf("seed %d: coast cells %d, open %d (%.0f%%)%n", seed, coast, openCoast, 100.0 * openCoast / coast);
        String[] nm = {">=300 in 320", ">=300 in 640", ">=500 in 640", ">=700 in 960", "300+ at 1:1 or steeper", "120+ within 100"};
        for (int c = 0; c < 6; c++) System.out.printf("  %-24s all %.2f%%  open %.2f%%%n", nm[c], 100.0 * near[0][c] / coast, 100.0 * near[1][c] / openCoast);
        String[] fn = {"h at 64", "h at 128", "h at 256", "h at 384", "h at 512", "rise/run to peak", "highest within 100"};
        for (int t = 0; t < 7 && !feet.isEmpty(); t++) {
            int tt = t;
            double[] v = feet.stream().mapToDouble(f -> f[tt]).sorted().toArray();
            System.out.printf("  open coast, 400+ in 640: %-18s q10 %.2f q50 %.2f q90 %.2f max %.2f%n", fn[t], v[v.length / 10], v[v.length / 2], v[v.length * 9 / 10], v[v.length - 1]);
        }
        // Slopes of the same height range away from the sea, to compare: cell slopes between 100 and 400 blocks up.
        double[][] sl = new double[2][n * n];
        int[] c2 = new int[2];
        int[] ds = dist(sea, n);
        for (int j = 1; j < n - 1; j++) for (int i = 1; i < n - 1; i++) {
            int k = j * n + i;
            if (h[k] < 100 || h[k] > 400) continue;
            int w = ds[k] <= 20 ? 0 : ds[k] > 60 ? 1 : -1;
            if (w >= 0) sl[w][c2[w]++] = Math.hypot(h[k + 1] - h[k - 1], h[k + n] - h[k - n]) / (2 * CELL);
        }
        for (int w = 0; w < 2; w++) if (c2[w] > 0) {
            double[] v = Arrays.copyOf(sl[w], c2[w]);
            Arrays.sort(v);
            System.out.printf("  slope of ground 100-400 up, %s: q50 %.2f q90 %.2f q99 %.2f (%d cells)%n", w == 0 ? "within 640 of the sea" : "over 1920 from the sea", v[c2[w] / 2], v[(int) (c2[w] * 0.9)], v[(int) (c2[w] * 0.99)], c2[w]);
        }
        // The feet of the same high ground on its landward side: starts are low spots (lowest within 160), rise is counted from there.
        for (int w = 0; w < 2; w++) {
            List<double[]> f = new ArrayList<>();
            int starts = 0;
            for (int j = REACH; j < n - REACH; j++) for (int i = REACH; i < n - REACH; i++) {
                int k = j * n + i;
                if (w == 0 ? sea[k] || ds[k] != 1 : ds[k] < 60) continue;
                boolean lowest = true;
                for (int dj = -5; dj <= 5 && lowest && w == 1; dj++) for (int di = -5; di <= 5; di++) if (h[k + dj * n + di] < h[k]) { lowest = false; break; }
                if (!lowest) continue;
                double top = 0, best = 0;
                int bi = 0, bj = 0;
                for (int dj = -REACH; dj <= REACH; dj++) for (int di = -REACH; di <= REACH; di++) {
                    double d = Math.sqrt(di * di + dj * dj) * CELL, v = h[k + dj * n + di];
                    if (d > 960) continue;
                    top = Math.max(top, v - h[k]);
                    if (d <= 640 && v - h[k] > best) { best = v - h[k]; bi = di; bj = dj; }
                }
                if (top < 500) continue; // only beside high ground
                starts++;
                if (best < 400) continue;
                double[] r = new double[4];
                double len = Math.hypot(bi, bj);
                int[] at = {64, 128, 256, 512};
                for (int t = 0; t < 4; t++) {
                    double g = Math.min(len, at[t] / (double) CELL) / len;
                    r[t] = h[(j + (int) Math.round(bj * g)) * n + i + (int) Math.round(bi * g)] - Math.max(0, h[k]);
                }
                f.add(r);
            }
            StringBuilder sb = new StringBuilder();
            for (int t = 0; t < 4 && !f.isEmpty(); t++) {
                int tt = t;
                double[] v = f.stream().mapToDouble(r -> r[tt]).sorted().toArray();
                sb.append(String.format(" %d: %.0f/%.0f/%.0f", 64 << t, v[v.length / 10], v[v.length / 2], v[v.length * 9 / 10]));
            }
            System.out.printf("  foot of 500+ ground, %s: %d starts, %.0f%% rise 400+ in 640; rise q10/q50/q90 at%s%n", w == 0 ? "shore" : "inland low spots", starts, 100.0 * f.size() / Math.max(1, starts), sb);
        }
        flanks(h, sea, ds, n);
        spots.sort((x, y) -> Double.compare(y[0], x[0]));
        List<double[]> kept = new ArrayList<>();
        for (double[] s : spots) {
            if (kept.size() >= 14) break;
            if (kept.stream().anyMatch(q -> Math.hypot(q[1] - s[1], q[2] - s[2]) < 1500)) continue;
            kept.add(s);
            System.out.printf("  shore %.0f,%.0f peak %.0f,%.0f: %.0f high at %.0f blocks (%.0f before erosion); %.0f within 100, %.0f within 960%n", s[1], s[2], s[3], s[4], s[0], s[5], s[8], s[6], s[7]);
        }
    }

    /**
     * The fair comparison: summits of 500+ (highest within 640), 16 lines down from each. Drop over the first 384 blocks and the
     * steepest 96 blocks on the way, for lines that reach the sea within 960, other lines of the same summits, and summits far from the sea.
     */
    static void flanks(float[] h, boolean[] sea, int[] ds, int n) {
        List<List<double[]>> all = List.of(new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
        int[] tops = new int[2];
        for (int j = REACH; j < n - REACH; j++) for (int i = REACH; i < n - REACH; i++) {
            int k = j * n + i;
            if (h[k] < 500 || ds[k] > 30 && ds[k] <= 60) continue;
            boolean top = true;
            for (int dj = -20; dj <= 20 && top; dj++) for (int di = -20; di <= 20; di++) if (di * di + dj * dj <= 400 && h[k + dj * n + di] > h[k]) { top = false; break; }
            if (!top) continue;
            boolean far = ds[k] > 60;
            tops[far ? 1 : 0]++;
            for (int t = 0; t < 16; t++) {
                float[] v = new float[31];
                int shore = -1;
                for (int r = 0; r <= 30; r++) {
                    int q = (j + (int) Math.round(r * Math.sin(t * Math.PI / 8))) * n + i + (int) Math.round(r * Math.cos(t * Math.PI / 8));
                    v[r] = Math.max(0, h[q]);
                    if (shore < 0 && sea[q]) shore = r;
                }
                double steep = 0;
                for (int r = 0; r + 3 <= (shore > 0 ? shore : 20); r++) steep = Math.max(steep, (v[r] - v[r + 3]) / 96);
                all.get(far ? 2 : shore > 0 ? 0 : 1).add(new double[]{v[0] - v[12], steep, shore > 0 ? h[k] / (shore * 32.0) : 0});
            }
        }
        String[] nm = {"down to the sea", "landward, same summits", "summits over 1920 inland"};
        System.out.printf("  summits of 500+: %d within 960 of the sea, %d inland%n", tops[0], tops[1]);
        for (int g = 0; g < 3; g++) {
            List<double[]> f = all.get(g);
            if (f.isEmpty()) continue;
            double[] a = f.stream().mapToDouble(r -> r[0]).sorted().toArray(), b = f.stream().mapToDouble(r -> r[1]).sorted().toArray(), c = f.stream().mapToDouble(r -> r[2]).sorted().toArray();
            int m = a.length;
            System.out.printf("  flanks %s (%d lines): drop over 384 q50 %.0f q90 %.0f; steepest 96 blocks q50 %.2f q90 %.2f; whole rise/run q50 %.2f q90 %.2f%n", nm[g], m, a[m / 2], a[m * 9 / 10], b[m / 2], b[m * 9 / 10], c[m / 2], c[m * 9 / 10]);
        }
    }

    /** Cell steps to the nearest sea cell (8 neighbours), at most 100. */
    static int[] dist(boolean[] sea, int n) {
        int[] d = new int[n * n], q = new int[n * n];
        int top = 0, cur = 0;
        for (int k = 0; k < n * n; k++) { d[k] = sea[k] ? 0 : 1000; if (sea[k]) q[top++] = k; }
        while (cur < top) {
            int k = q[cur++], i = k % n, j = k / n;
            for (int b = Math.max(0, j - 1); b <= Math.min(n - 1, j + 1); b++) for (int a = Math.max(0, i - 1); a <= Math.min(n - 1, i + 1); a++)
                if (d[b * n + a] == 1000) { d[b * n + a] = d[k] + 1; q[top++] = b * n + a; }
        }
        return d;
    }

    static void profile(RiverScan.Source src, String line) {
        int[] p = ints(line);
        double len = Math.hypot(p[2] - p[0], p[3] - p[1]);
        ColumnSampler cs = new ColumnSampler(src);
        ColumnSampler.Column c = new ColumnSampler.Column();
        StringBuilder sb = new StringBuilder("profile " + line + " (blocks from the start: height over the sea)");
        for (int d = 0; d <= len; d += 64) {
            cs.sample((int) (p[0] + (p[2] - p[0]) * d / len), (int) (p[1] + (p[3] - p[1]) * d / len), c);
            sb.append(String.format(" %d:%d", d, c.surfaceY - 63));
        }
        System.out.println(sb);
    }

    static void map(RiverScan.Source src, File out, String area) throws Exception {
        int[] p = ints(area);
        int step = Math.max(8, (int) Math.ceil(Math.max(p[2] - p[0], p[3] - p[1]) / 512.0)), w = (p[2] - p[0]) / step, hh = (p[3] - p[1]) / step;
        BufferedImage img = new BufferedImage(w, hh, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < hh; y++) for (int x = 0; x < w; x++) {
            double bx = p[0] + x * step, bz = p[1] + y * step;
            double v = smooth(src, bx, bz), sh = smooth(src, bx - 24, bz - 24) - smooth(src, bx + 24, bz + 24);
            img.setRGB(x, y, colour(v, Grid.clamp(1 - sh / 90, 0.4, 1.4)));
        }
        ImageIO.write(img, "png", out);
        System.out.println("wrote " + out + " step " + step);
    }

    static double smooth(RiverScan.Source src, double bx, double bz) {
        double u = bx / CELL - 0.5, v = bz / CELL - 0.5;
        int i = (int) Math.floor(u), j = (int) Math.floor(v);
        double fx = u - i, fz = v - j;
        return (height(src, i, j) * (1 - fx) + height(src, i + 1, j) * fx) * (1 - fz) + (height(src, i, j + 1) * (1 - fx) + height(src, i + 1, j + 1) * fx) * fz;
    }

    static int colour(double v, double shade) {
        double r, g, b;
        if (v <= 0) { double d = Grid.clamp(-v / 60, 0, 1); r = 90 - 60 * d; g = 160 - 90 * d; b = 215 - 70 * d; shade = 1; }
        else if (v < 200) { double t = v / 200; r = 95 + 70 * t; g = 155 - 5 * t; b = 75 + 15 * t; }
        else if (v < 600) { double t = (v - 200) / 400; r = 165 - 20 * t; g = 150 - 25 * t; b = 90 + 25 * t; }
        else { double t = Grid.clamp((v - 600) / 500, 0, 1); r = 145 + 100 * t; g = 125 + 120 * t; b = 115 + 135 * t; }
        return ((int) Grid.clamp(r * shade, 0, 255) << 16) | ((int) Grid.clamp(g * shade, 0, 255) << 8) | (int) Grid.clamp(b * shade, 0, 255);
    }

    /** Perspective view over real block heights (one column in {@code q} blocks), 70 degrees wide, eye 12 blocks over ground or water. */
    static void view(RiverScan.Source src, File out, String spec) throws Exception {
        int[] p = ints(spec);
        int size = p.length > 4 ? p[4] : 2400, q = 6, n = 2 * size / q, w = 512, hh = 300;
        short[] y = new short[n * n];
        int x0 = p[0] - size, z0 = p[1] - size;
        double dir = Math.atan2(p[3] - p[1], p[2] - p[0]), half = Math.toRadians(35);
        java.util.stream.IntStream.range(0, 24).parallel().forEach(t -> {
            ColumnSampler cs = new ColumnSampler(src);
            ColumnSampler.Column c = new ColumnSampler.Column();
            for (int j = n * t / 24; j < n * (t + 1) / 24; j++) for (int i = 0; i < n; i++) {
                double dx = (i - n / 2) * q, dz = (j - n / 2) * q, da = Math.abs(Math.IEEEremainder(Math.atan2(dz, dx) - dir, 2 * Math.PI));
                if (da > half + 0.05 && Math.hypot(dx, dz) > 60) continue; // out of sight
                cs.sample(x0 + i * q, z0 + j * q, c);
                y[j * n + i] = (short) (c.waterTop > c.surfaceY ? -1 : Math.max(0, c.surfaceY - 63));
            }
        });
        double eye = Math.max(0, y[(n / 2) * n + n / 2]) + 12, f = w / 2.0 / Math.tan(half);
        BufferedImage img = new BufferedImage(w, hh, BufferedImage.TYPE_INT_RGB);
        for (int px = 0; px < w; px++) {
            double an = dir + Math.atan((px - w / 2.0) / f), cos = Math.cos(an - dir);
            int top = hh;
            for (int r = 0; r < hh; r++) img.setRGB(px, r, 0xBFD6EA);
            for (double d = 12; d < size - 2 * q && top > 0; d += Math.max(3, d / 300)) {
                int i = (int) ((p[0] + d * Math.cos(an) - x0) / q), j = (int) ((p[1] + d * Math.sin(an) - z0) / q);
                int k = j * n + i;
                double v = Math.max(0, y[k]);
                int row = (int) (hh * 0.8 - (v - eye) / (d * cos) * f);
                if (row >= top) continue;
                double sh = y[k - n - 1] - y[k + n + 1], fog = Grid.clamp(d / size * 0.45, 0, 1);
                int col = colour(y[k] < 0 ? -20 : v + 1, Grid.clamp(1 - sh / 30, 0.45, 1.35));
                int rr = (int) (((col >> 16) & 255) * (1 - fog) + 0xBF * fog), gg = (int) (((col >> 8) & 255) * (1 - fog) + 0xD6 * fog), bb = (int) ((col & 255) * (1 - fog) + 0xEA * fog);
                for (int r = Math.max(0, row); r < top; r++) img.setRGB(px, r, (rr << 16) | (gg << 8) | bb);
                top = Math.max(0, row);
            }
        }
        ImageIO.write(img, "png", out);
        System.out.println("wrote " + out + ", eye " + eye + " over the sea");
    }
}
