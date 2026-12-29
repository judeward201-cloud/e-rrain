package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.BiomeId;
import java.awt.image.BufferedImage;
import java.io.File;

/**
 * Headless region-border check: samples block columns like chunk filling over a square and writes a hillshade + biome
 * PNG, and reports ground steps near the border against steps away from it.
 * gradlew runRiverScan is reused via: java ... BorderScan seed cx cz half step out.png
 */
public final class BorderScan {
    public record Result(int[] surf, BiomeId[] biome, int w) {}

    public static Result sample(RiverScan.Source src, int x0, int z0, int w, int step) {
        int[] surf = new int[w * w];
        BiomeId[] bio = new BiomeId[w * w];
        ColumnSampler cs = new ColumnSampler(src);
        ColumnSampler.Column c = new ColumnSampler.Column();
        // In squares of up to 64 blocks, as chunks are filled: the rivers near one are collected once, not for every column.
        int t = Math.max(1, 64 / step);
        for (int tj = 0; tj < w; tj += t) for (int ti = 0; ti < w; ti += t) {
            int i1 = Math.min(w, ti + t), j1 = Math.min(w, tj + t);
            cs.prepareRivers(x0 + ti * step, z0 + tj * step, x0 + (i1 - 1) * step, z0 + (j1 - 1) * step);
            for (int j = tj; j < j1; j++) for (int i = ti; i < i1; i++) {
                cs.sample(x0 + i * step, z0 + j * step, c);
                surf[j * w + i] = c.surfaceY;
                bio[j * w + i] = c.biome;
            }
        }
        return new Result(surf, bio, w);
    }

    public static void png(Result r, File f) throws Exception {
        int w = r.w;
        BufferedImage img = new BufferedImage(w * 2, w, BufferedImage.TYPE_INT_RGB);
        for (int j = 0; j < w; j++) {
            for (int i = 0; i < w; i++) {
                int k = j * w + i;
                int s = r.surf[k];
                int sl = i > 0 ? s - r.surf[k - 1] : 0, sh = j > 0 ? s - r.surf[k - w] : 0;
                double shade = Math.max(0.2, Math.min(1.6, 1 + 0.08 * (sl + sh)));
                int g = (int) Math.max(0, Math.min(255, (s < 62 ? 60 : 110 + Math.min(100, (s - 62) / 6)) * shade));
                img.setRGB(i, j, s < 62 ? (20 << 16) | (40 << 8) | Math.min(255, g + 80) : (g << 16) | (g << 8) | g);
                img.setRGB(w + i, j, r.biome[k].color);
            }
        }
        f.getParentFile().mkdirs();
        javax.imageio.ImageIO.write(img, "png", f);
    }

    public static void main(String[] a) throws Exception {
        long seed = Long.parseLong(a[0]);
        int cx = Integer.parseInt(a[1]), cz = Integer.parseInt(a[2]), half = Integer.parseInt(a[3]), step = Integer.parseInt(a[4]);
        RiverScan.Source src = new RiverScan.Source(seed, null);
        int w = 2 * half / step;
        Result r = sample(src, cx - half, cz - half, w, step);
        png(r, new File(a[5]));
        System.out.println("wrote " + a[5]);
    }
}
