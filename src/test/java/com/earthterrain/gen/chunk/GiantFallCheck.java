package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.ContinentalPlan;
import com.earthterrain.gen.core.GiantFalls;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

/**
 * The giant falls (G1.9.15.2.5) as drawn: can a player walk from the pool to the river above, does any water stand over its bank, are there
 * steps in the water beside the fall itself. Args: seed label [out.png or -] [x,z ...: only the falls nearest those]. Maps are kept in
 * build/giant-label: take a new label after a change to the region maps.
 */
public final class GiantFallCheck {
    /** Half the side of the square looked at. */
    static final int R = 230;
    static boolean WHERE;

    /** walk: blocks walked from the pool's bank to the river above, -1: no way. */
    record Result(GiantFalls.Face face, int walk, int spills, int steps, int fallColumns, int tallest, int width) {
        @Override public String toString() {
            return String.format("(%.0f,%.0f) y %.0f -> %.0f, %.0f high, %d wide: walk %d, spills %d, water steps %d, falling columns %d (up to %d high)", face.x(), face.z(), 62 + face.top(), 62 + face.foot(), face.drop(), width, walk, spills, steps, fallColumns, tallest);
        }
    }

    static List<GiantFalls.Face> faces(ContinentalPlan p) {
        List<GiantFalls.Face> out = new ArrayList<>();
        for (var g : p.segments) if (g.fall() != null) out.add(g.fall());
        return out;
    }

    static ColumnSampler.Column[] sample(com.earthterrain.gen.core.RegionSource src, int x0, int z0, int n) {
        ColumnSampler.Column[] col = new ColumnSampler.Column[n * n];
        int tile = 50, tiles = (n + tile - 1) / tile;
        IntStream.range(0, tiles * tiles).parallel().forEach(t -> {
            ColumnSampler cs = new ColumnSampler(src);
            int ax = t % tiles * tile, az = t / tiles * tile, bx = Math.min(n, ax + tile), bz = Math.min(n, az + tile);
            cs.prepareRivers(x0 + ax, z0 + az, x0 + bx - 1, z0 + bz - 1);
            for (int z = az; z < bz; z++) for (int x = ax; x < bx; x++) cs.sample(x0 + x, z0 + z, col[z * n + x] = new ColumnSampler.Column());
        });
        return col;
    }

    private static final int[][] NB = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    /** The river's own water, rapids included, from right above (-1) or below (1) the fall. */
    private static boolean[] river(ColumnSampler.Column[] col, int n, GiantFalls.Face f, int side) {
        boolean[] in = new boolean[n * n];
        int at = (int) (R + 0.5 + side * 14 * f.uz()) * n + (int) (R + 0.5 + side * 14 * f.ux()), level = 62 + (int) Math.floor(side < 0 ? f.top() : f.foot());
        ArrayDeque<Integer> open = new ArrayDeque<>(List.of(at));
        in[at] = Math.abs(col[at].waterTop - level) <= 4;
        if (!in[at]) return in;
        while (!open.isEmpty()) {
            int i = open.poll();
            if (i % n < 1 || i / n < 1 || i % n > n - 2 || i / n > n - 2) continue;
            for (int[] d : NB) {
                int j = i + d[1] * n + d[0];
                if (in[j] || col[j].waterTop <= col[j].surfaceY || Math.abs(col[j].waterTop - level) > 6 || Math.abs(col[j].waterTop - col[i].waterTop) > 1) continue; // rapids too
                in[j] = true;
                open.add(j);
            }
        }
        return in;
    }

    static Result check(com.earthterrain.gen.core.RegionSource src, GiantFalls.Face f, BufferedImage img, int left) {
        int n = 2 * R + 1, x0 = (int) f.x() - R, z0 = (int) f.z() - R;
        ColumnSampler.Column[] col = sample(src, x0, z0, n);
        int[] from = new int[n * n];
        java.util.Arrays.fill(from, -2);
        ArrayDeque<Integer> open = new ArrayDeque<>();
        boolean[] goal = new boolean[n * n];
        boolean[] high = river(col, n, f, -1), low = river(col, n, f, 1);
        int spills = 0, steps = 0, falling = 0, tallest = 0, minB = 0, maxB = 0;
        for (int z = 1; z < n - 1; z++) for (int x = 1; x < n - 1; x++) {
            int i = z * n + x;
            ColumnSampler.Column c = col[i];
            double al = f.along(x0 + x + 0.5, z0 + z + 0.5), ac = f.across(x0 + x + 0.5, z0 + z + 0.5);
            boolean wet = c.waterTop > c.surfaceY;
            if (c.fallTop != Integer.MIN_VALUE) {
                falling++;
                tallest = Math.max(tallest, c.fallTop - c.waterTop);
                if (c.fallTop - c.waterTop > f.drop() / 2) { minB = Math.min(minB, (int) ac); maxB = Math.max(maxB, (int) ac); }
            }
            for (int[] d : NB) {
                ColumnSampler.Column o = col[i + d[1] * n + d[0]];
                boolean oWet = o.waterTop > o.surfaceY;
                if (wet && !oWet && c.waterTop > o.surfaceY && o.fallTop == Integer.MIN_VALUE) spills++;
                if (wet && oWet && c.waterTop - o.waterTop >= 2 && o.fallTop == Integer.MIN_VALUE) { steps++; if (WHERE && steps < 6) System.out.printf("  step %d -> %d at (%d,%d), along %.0f across %.0f%n", c.waterTop, o.waterTop, x0 + x, z0 + z, al, ac); }
                if (wet || !oWet || c.surfaceY - o.waterTop > 1 || Math.hypot(al, ac) > 220) continue;
                if (low[i + d[1] * n + d[0]] && from[i] == -2) { from[i] = -1; open.add(i); }
                if (high[i + d[1] * n + d[0]]) goal[i] = true;
            }
        }
        int end = -1;
        while (!open.isEmpty() && end < 0) {
            int i = open.poll();
            if (goal[i]) { end = i; break; }
            int x = i % n, z = i / n;
            if (x < 1 || z < 1 || x > n - 2 || z > n - 2) continue;
            for (int[] d : NB) {
                int j = i + d[1] * n + d[0];
                ColumnSampler.Column o = col[j];
                if (from[j] != -2 || o.waterTop > o.surfaceY || o.roofLo != Integer.MIN_VALUE || Math.abs(o.surfaceY - col[i].surfaceY) > 1) continue;
                from[j] = i;
                open.add(j);
            }
        }
        if (WHERE && end < 0) { // profile along the way a player would try: straight out from the pool, then over the face
            for (int out = (int) f.halfWidth(); out < R - 20; out += 12) {
                StringBuilder b = new StringBuilder(String.format("  across %d:", out));
                for (int al = 60; al >= -30; al -= 6) {
                    int x = (int) (f.x() + f.ux() * al - f.uz() * f.way() * out) - x0, z = (int) (f.z() + f.uz() * al + f.ux() * f.way() * out) - z0;
                    if (x < 0 || z < 0 || x >= n || z >= n) continue;
                    ColumnSampler.Column c = col[z * n + x];
                    b.append(c.waterTop > c.surfaceY ? " ~" : " ").append(Math.max(c.surfaceY, c.waterTop) - 62 - (int) f.foot()).append(from[z * n + x] != -2 ? "*" : "");
                }
                System.out.println(b);
            }
        }
        int walk = end < 0 ? -1 : 0;
        List<Integer> way = new ArrayList<>();
        for (int i = end; i >= 0; i = from[i]) { way.add(i); walk++; }
        if (img != null) {
            for (int z = 1; z < n - 1; z++) for (int x = 1; x < n - 1; x++) {
                ColumnSampler.Column c = col[z * n + x];
                boolean wet = c.waterTop > c.surfaceY;
                int y = wet ? c.waterTop : c.surfaceY, west = Math.max(col[z * n + x - 1].surfaceY, col[z * n + x - 1].waterTop), north = Math.max(col[z * n + x - n].surfaceY, col[z * n + x - n].waterTop);
                double light = Math.max(0.25, Math.min(1.5, 1 + 0.16 * (y - west) + 0.16 * (y - north)));
                double t = Math.max(0, Math.min(1, (y - 62 - f.foot() + 10) / (2 * f.drop() + 20)));
                int r = (int) (light * (90 + 110 * t)), g = (int) (light * (120 + 50 * t)), b = (int) (light * (70 + 80 * t));
                if (wet) { r = (int) (40 + 30 * t); g = (int) (90 + 70 * t); b = (int) (light * (170 + 60 * t)); }
                if (c.fallTop != Integer.MIN_VALUE) r = g = b = 255;
                img.setRGB(left + x, z, Math.min(255, r) << 16 | Math.min(255, g) << 8 | Math.min(255, b));
            }
            for (int i : way) img.setRGB(left + i % n, i / n, 0xFF2020);
        }
        return new Result(f, walk, spills, steps, falling, tallest, maxB - minB);
    }

    public static void main(String[] a) throws Exception {
        WHERE = true;
        long seed = Long.parseLong(a[0]);
        var src = new RiverScan.Source(seed, Path.of("build/giant-" + a[1] + "-" + seed));
        List<GiantFalls.Face> all = new ArrayList<>();
        for (int tz = -1; tz <= 0; tz++) for (int tx = -1; tx <= 0; tx++) all.addAll(faces(src.noise().plan(tx, tz)));
        List<GiantFalls.Face> pick = new ArrayList<>(a.length > 3 ? List.of() : all);
        for (int i = 3; i < a.length; i++) {
            String[] p = a[i].split(",");
            all.stream().min(java.util.Comparator.comparingDouble(f -> Math.hypot(f.x() - Integer.parseInt(p[0]), f.z() - Integer.parseInt(p[1])))).ifPresent(pick::add);
        }
        boolean draw = a.length > 2 && !a[2].equals("-");
        BufferedImage img = draw ? new BufferedImage(pick.size() * (2 * R + 5), 2 * R + 1, BufferedImage.TYPE_INT_RGB) : null;
        for (int i = 0; i < pick.size(); i++) {
            long t0 = System.nanoTime();
            System.out.println("seed " + seed + " " + check(src, pick.get(i), img, i * (2 * R + 5)) + String.format(", %.0f s", (System.nanoTime() - t0) / 1e9));
        }
        if (draw) javax.imageio.ImageIO.write(img, "png", new File(a[2]));
    }
}
