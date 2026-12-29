package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.*;

/** Numbers for rock types (G1.9.9). Args: shares, or: seed x0 z0 size out.png (hillshade with rock colours, rocks off left, on right, and a cut below). */
public final class RockPeek {
    static final int[] RGB = {0x5a6472, 0xd9a441, 0x8fae5d, 0xb03030, 0xe07a3c, 0xffffff};

    public static void main(String[] a) throws Exception {
        if (a[0].equals("shares")) { shares(); return; }
        int x0 = Integer.parseInt(a[1]), z0 = Integer.parseInt(a[2]), n = Integer.parseInt(a[3]), cut = 260;
        var img = new java.awt.image.BufferedImage(2 * n + 8, n + cut + 8, 1);
        for (int v = 0; v < 2; v++) {
            RockField.ENABLED = v == 1;
            RiverScan.Source src = new RiverScan.Source(Long.parseLong(a[0]), null);
            ColumnSampler cs = new ColumnSampler(src);
            RockField rf = new RockField(src.wn);
            cs.prepareRivers(x0, z0, x0 + n, z0 + n);
            cs.sample(x0, z0, new ColumnSampler.Column());
            int[][] h = new int[n][n];
            ColumnSampler.Column c = new ColumnSampler.Column();
            int[] faces = new int[5];
            long t = System.nanoTime();
            for (int j = 0; j < n; j++) for (int i = 0; i < n; i++) {
                cs.sample(x0 + i, z0 + j, c);
                h[j][i] = c.waterTop > c.surfaceY ? -c.waterTop : c.surfaceY;
            }
            double ms = (System.nanoTime() - t) / 1e6 / (n * n / 256.0);
            int lo = 9999, hi = 0;
            for (int j = 1; j < n; j++) for (int i = 1; i < n; i++) {
                int y = Math.abs(h[j][i]);
                lo = Math.min(lo, y); hi = Math.max(hi, y);
                int d = y - Math.abs(h[j - 1][i - 1]);
                int step = Math.max(Math.abs(y - Math.abs(h[j - 1][i])), Math.abs(y - Math.abs(h[j][i - 1])));
                if (step >= 3) faces[step >= 12 ? 4 : step >= 8 ? 3 : step >= 5 ? 2 : 1]++;
                rf.column(x0 + i, z0 + j);
                int rgb = h[j][i] < 0 ? 0x2a60e0 : StrataPeek.shade(v == 0 ? 0x8a9a70 : RGB[rf.rock(y)], 0.8 + 0.12 * d);
                img.setRGB(v * (n + 8) + i, j, rgb);
            }
            for (int i = 0; i < n; i++) {
                int y = Math.abs(h[n / 2][i]);
                rf.column(x0 + i, z0 + n / 2);
                for (int k = 0; k < cut && k < y - lo + 10; k++) img.setRGB(v * (n + 8) + i, n + cut + 7 - k, RGB[rf.rock(lo - 10 + k)]);
            }
            System.out.printf("rocks %d: %.2f ms per chunk, heights %d..%d, steps of 3-4: %d, 5-7: %d, 8-11: %d, 12+: %d%n", v, ms, lo, hi, faces[1], faces[2], faces[3], faces[4]);
        }
        javax.imageio.ImageIO.write(img, "png", new java.io.File(a[4]));
    }

    private static void shares() {
        double base = 0, all = 0;
        for (long seed : new long[]{8675309L, 42L, 12345L, 7L}) for (int r = 0; r < 3; r++) {
            WorldNoise wn = new WorldNoise(seed, GenSettings.DEFAULT);
            RegionMaps m = RegionPipeline.generate(wn, GenSettings.DEFAULT, r, -r);
            RockField rf = new RockField(wn);
            double b = 0, n = 0;
            for (int k = 0; k < m.height.length; k++) {
                BiomeId id = BiomeId.byId(m.biome[k]);
                if (!id.isAlpine() && !id.vanillaName().contains("windswept") && !id.vanillaName().contains("grove")) continue;
                rf.column(m.globalI(k) * m.cellSize + 16, m.globalJ(k) * m.cellSize + 16);
                for (int y = 0; y < 63 + m.height[k]; y += 50) { n++; if (rf.rock(y) == RockField.BASEMENT) b++; }
            }
            System.out.printf("seed %d region %d,%d: basement %.2f of %.0f, ms %s%n", seed, r, -r, b / n, n, m.stageMs);
            base += b; all += n;
        }
        System.out.printf("basement under mountain biomes %.2f%n", base / all);
    }
}
