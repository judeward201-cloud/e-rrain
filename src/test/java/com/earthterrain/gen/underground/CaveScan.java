package com.earthterrain.gen.underground;

import com.earthterrain.gen.chunk.ColumnSampler;
import com.earthterrain.gen.core.RegionSource;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/** Tool: cave statistics, speed and cross-section pictures without the game. Args: seed, then x,z of a 16-chunk square per area. */
public final class CaveScan {
    static CaveField.Mask[] field(CaveField f, int x0, int z0, int top) {
        return new CaveField.Mask[]{f.fill(x0, z0, 256, -508, top)};
    }

    public static void main(String[] a) throws Exception {
        long seed = Long.parseLong(a[0]);
        CaveField f = new CaveField(seed);
        new File("build/caves").mkdirs();
        for (int q = 1; q < a.length; q++) {
            int x0 = Integer.parseInt(a[q].split(",")[0]), z0 = Integer.parseInt(a[q].split(",")[1]);
            int top = 400, h = top + 509;
            CaveField.Mask m = f.fill(x0, z0, 256, -508, top);
            int n = 256 * 256 * h;
            byte[] open = new byte[n];
            long count = 0;
            for (int i = 0; i < n; i++) if ((m.bits[i >> 6] >>> (i & 63) & 1) != 0) { open[i] = 1; count++; }
            // Connected pieces.
            int[] stack = new int[n];
            java.util.List<Integer> sizes = new java.util.ArrayList<>();
            for (int i = 0; i < n; i++) {
                if (open[i] != 1) continue;
                int sp = 0, sz = 0;
                stack[sp++] = i; open[i] = 2;
                while (sp > 0) {
                    int c = stack[--sp], x = c & 255, z = c >> 8 & 255, y = c >> 16;
                    sz++;
                    int[] nb = {x > 0 ? c - 1 : -1, x < 255 ? c + 1 : -1, z > 0 ? c - 256 : -1, z < 255 ? c + 256 : -1, y > 0 ? c - 65536 : -1, y < h - 1 ? c + 65536 : -1};
                    for (int o : nb) if (o >= 0 && open[o] == 1) { open[o] = 2; stack[sp++] = o; }
                }
                sizes.add(sz);
            }
            sizes.sort(java.util.Comparator.reverseOrder());
            long t0 = System.nanoTime();
            int r = 5;
            for (int k = 0; k < r; k++) for (int cz = 0; cz < 16; cz++) for (int cx = 0; cx < 16; cx++) f.fill(x0 + cx * 16, z0 + cz * 16, 16, -508, 100);
            double us = (System.nanoTime() - t0) / 1e3 / r / 256;
            System.out.printf("%d,%d: %.2f%% open, %d pieces, biggest %s, small(<60) %d, field %.0f us/chunk to y100%n", x0, z0, 100.0 * count / n, sizes.size(),
                    sizes.subList(0, Math.min(6, sizes.size())), sizes.stream().filter(s -> s < 60).count(), us);
            BufferedImage im = new BufferedImage(256 * 2 + 4, h, BufferedImage.TYPE_INT_RGB);
            for (int y = 0; y < h; y++) for (int x = 0; x < 256; x++) {
                im.setRGB(x, h - 1 - y, m.get(x, y - 508, 128) ? 0xFFFFFF : 0x303840);
                im.setRGB(260 + x, h - 1 - y, m.get(128, y - 508, x) ? 0xFFFFFF : 0x303840);
            }
            ImageIO.write(im, "png", new File("build/caves/slice_" + seed + "_" + x0 + "_" + z0 + ".png"));
            // Seen from above: how many open blocks between -60 and 60.
            BufferedImage pl = new BufferedImage(512, 512, BufferedImage.TYPE_INT_RGB);
            for (int z = 0; z < 256; z++) for (int x = 0; x < 256; x++) {
                int c = 0;
                for (int y = -60; y < 60; y++) if (m.get(x, y, z)) c++;
                int v = Math.min(255, c * 14), rgb = c == 0 ? 0x202428 : 0x400000 + (v << 8) + v;
                for (int k = 0; k < 4; k++) pl.setRGB(x * 2 + (k & 1), z * 2 + (k >> 1), rgb);
            }
            ImageIO.write(pl, "png", new File("build/caves/plan_" + seed + "_" + x0 + "_" + z0 + ".png"));
        }
        // How much of the land has caves, from a coarse grid of chunks.
        int some = 0, all = 0; long open = 0;
        for (int z = -8; z < 8; z++) for (int x = -8; x < 8; x++) {
            CaveField.Mask m = f.fill(x * 640, z * 640, 16, -508, 60);
            all++;
            if (m.any) some++;
            for (long b : m.bits) open += Long.bitCount(b);
        }
        System.out.printf("chunks with caves %d of %d, %.2f%% of the rock below y 60%n", some, all, 100.0 * open / (all * 256L * 569));
    }
}
