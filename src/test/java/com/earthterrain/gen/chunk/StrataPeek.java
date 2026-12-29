package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.Strata;
import com.earthterrain.gen.core.WorldNoise;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/**
 * Draws the rock layers (G1.9.2): args seed x0 z0 size outPrefix, or: seed peaks, or: seed time. Writes a map of the rock under the soil with a
 * hillshade, and a west-east cut through the middle; each has the old flat layers above the folded ones.
 */
public final class StrataPeek {
    static final int[] RGB = {0x7d7d7d, 0xa9a9ad, 0x55584f, 0xe6e8e0};
    static final int[] OLD = {0, 0, 1, 0, 2, 0, 1, 3};

    static int old(WorldNoise wn, int x, int y, int z) {
        int o = (int) Math.round(14 * wn.strata.noise(x / 300.0, z / 300.0) + 5 * wn.strata.noise(x / 37.0, z / 37.0));
        return OLD[Math.floorMod(Math.floorDiv(y + o, 9), OLD.length)];
    }

    static int shade(int rgb, double f) {
        f = Math.max(0.25, Math.min(1.25, f));
        int r = (int) Math.min(255, (rgb >> 16 & 255) * f), g = (int) Math.min(255, (rgb >> 8 & 255) * f), b = (int) Math.min(255, (rgb & 255) * f);
        return r << 16 | g << 8 | b;
    }

    public static void main(String[] a) throws Exception {
        RiverScan.Source src = new RiverScan.Source(Long.parseLong(a[0]), null);
        if (a[1].equals("peaks")) { // seed peaks: the highest ground within 20 km, before erosion, at least 4 km apart
            java.util.List<double[]> l = new java.util.ArrayList<>();
            for (int z = -20000; z <= 20000; z += 400) for (int x = -20000; x <= 20000; x += 400)
                l.add(new double[]{com.earthterrain.gen.core.Terrain.heightAt(src.wn, src.s, x, z, 0), x, z});
            l.sort((p, q) -> Double.compare(q[0], p[0]));
            java.util.List<double[]> top = new java.util.ArrayList<>();
            for (double[] p : l) if (top.size() < 6 && top.stream().allMatch(q -> Math.hypot(p[1] - q[1], p[2] - q[2]) > 4000)) top.add(p);
            for (double[] p : top) System.out.printf("%.0f at %.0f,%.0f%n", p[0], p[1], p[2]);
            return;
        }
        if (a[1].equals("time")) { // seed time: ms per chunk of 256 columns with 80 blocks of rock each, old and new
            for (int round = 0; round < 4; round++) {
                long t0 = System.nanoTime();
                int sum = 0;
                for (int ch = 0; ch < 1000; ch++) for (int i = 0; i < 256; i++) {
                    int x = ch * 16 + (i & 15), z = i >> 4, o = old(src.wn, x, 0, z);
                    for (int y = 1; y < 81; y++) sum += OLD[Math.floorMod(Math.floorDiv(y + o, 9), OLD.length)];
                }
                long t1 = System.nanoTime();
                for (int ch = 0; ch < 1000; ch++) {
                    Strata s = new Strata(src.wn);
                    for (int i = 0; i < 256; i++) { s.column(ch * 16 + (i & 15), i >> 4); for (int y = 300; y < 380; y++) sum += s.rock(y); }
                }
                System.out.printf("old %.3f ms, new %.3f ms per chunk (%d)%n", (t1 - t0) / 1e9, (System.nanoTime() - t1) / 1e9, sum & 1);
            }
            return;
        }
        int x0 = Integer.parseInt(a[1]), z0 = Integer.parseInt(a[2]), n = Integer.parseInt(a[3]);
        ColumnSampler cs = new ColumnSampler(src);
        Strata st = new Strata(src.wn);
        int[] h = new int[n * n];
        int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE;
        ColumnSampler.Column c = new ColumnSampler.Column();
        for (int z = 0; z < n; z++) for (int x = 0; x < n; x++) {
            cs.sample(x0 + x, z0 + z, c);
            h[z * n + x] = c.surfaceY;
            if (z == n / 2) { lo = Math.min(lo, c.surfaceY); hi = Math.max(hi, c.surfaceY); }
        }
        BufferedImage map = new BufferedImage(n, 2 * n + 4, BufferedImage.TYPE_INT_RGB);
        for (int z = 0; z < n; z++) for (int x = 0; x < n; x++) {
            int y = h[z * n + x];
            double f = 0.9 + 0.22 * (y - h[Math.max(0, z - 1) * n + Math.max(0, x - 1)]);
            st.column(x0 + x, z0 + z);
            map.setRGB(x, z, shade(RGB[old(src.wn, x0 + x, y, z0 + z)], f));
            map.setRGB(x, z + n + 4, shade(RGB[st.rock(y)], f));
        }
        File dir = new File(a[4]).getAbsoluteFile().getParentFile();
        dir.mkdirs();
        ImageIO.write(map, "png", new File(a[4] + "_map.png"));
        int bottom = Math.max(0, lo - 40), ht = hi - bottom + 10, mz = n / 2;
        BufferedImage cut = new BufferedImage(n, 2 * ht + 4, BufferedImage.TYPE_INT_RGB);
        for (int x = 0; x < n; x++) {
            st.column(x0 + x, z0 + mz);
            for (int y = bottom; y < bottom + ht; y++) {
                boolean air = y > h[mz * n + x];
                int row = ht - 1 - (y - bottom);
                cut.setRGB(x, row, air ? 0x9cc4ff : RGB[old(src.wn, x0 + x, y, z0 + mz)]);
                cut.setRGB(x, row + ht + 4, air ? 0x9cc4ff : RGB[st.rock(y)]);
            }
        }
        ImageIO.write(cut, "png", new File(a[4] + "_cut.png"));
        System.out.println("heights on the cut " + lo + ".." + hi);
    }
}
