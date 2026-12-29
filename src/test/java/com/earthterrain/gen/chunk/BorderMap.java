package com.earthterrain.gen.chunk;

import java.awt.image.BufferedImage;
import java.io.File;
import java.util.stream.IntStream;

/** Biomes as they are drawn in the game, water in blue, shaded by height (G1.4.12). Run: gradlew runBiomeAudit -PauditMain=com.earthterrain.gen.chunk.BorderMap --args="seed step out.png x0,z0,size ..." (areas side by side) */
public final class BorderMap {
    public static void main(String[] a) throws Exception {
        int step = Integer.parseInt(a[1]), areas = a.length - 3;
        var src = new RiverScan.Source(Long.parseLong(a[0]), null);
        BufferedImage img = null;
        for (int k = 0; k < areas; k++) {
            String[] q = a[3 + k].split(",");
            int x0 = Integer.parseInt(q[0]), z0 = Integer.parseInt(q[1]), n = Integer.parseInt(q[2]) / step;
            if (img == null) img = new BufferedImage(areas * (n + 8) - 8, n, BufferedImage.TYPE_INT_RGB);
            int[] rgb = new int[n * n], top = new int[n * n];
            ThreadLocal<ColumnSampler> cs = ThreadLocal.withInitial(() -> new ColumnSampler(src));
            int block = Math.max(1, 64 / step);
            IntStream.range(0, (n + block - 1) / block).parallel().forEach(bj -> {
                ColumnSampler s = cs.get();
                ColumnSampler.Column c = new ColumnSampler.Column();
                for (int bi = 0; bi < n; bi += block) {
                    s.prepareRivers(x0 + bi * step, z0 + bj * block * step, x0 + (bi + block) * step - 1, z0 + (bj + 1) * block * step - 1);
                    for (int j = bj * block; j < Math.min(n, (bj + 1) * block); j++) for (int i = bi; i < Math.min(n, bi + block); i++) {
                        s.sample(x0 + i * step, z0 + j * step, c);
                        top[j * n + i] = Math.max(c.surfaceY, c.waterTop);
                        rgb[j * n + i] = c.waterTop > c.surfaceY ? 0x3060c0 : c.biome.color;
                    }
                }
            });
            for (int j = 0; j < n; j++) for (int i = 0; i < n; i++) {
                double sh = Math.max(0.6, Math.min(1.25, 1 + (top[Math.max(0, j - 1) * n + Math.max(0, i - 1)] - top[j * n + i]) * -0.5 / step));
                int v = rgb[j * n + i], out = 0;
                for (int b = 16; b >= 0; b -= 8) out |= Math.min(255, (int) ((v >> b & 255) * sh)) << b;
                img.setRGB(k * (n + 8) + i, j, out);
            }
        }
        javax.imageio.ImageIO.write(img, "png", new File(a[2]));
    }
}
