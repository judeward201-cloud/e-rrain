package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.Deltas;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.stream.IntStream;
import javax.imageio.ImageIO;

/**
 * Map of real columns without (left) and with (right) deltas (G1.9.15.3), and the ponds in it: water of under 400 blocks² with land all round.
 * gradlew runBiomeAudit -PauditMain=com.earthterrain.gen.chunk.DeltaMap --args="seed step out.png x0,z0,size"
 */
public final class DeltaMap {
    public static void main(String[] a) throws Exception {
        long seed = Long.parseLong(a[0]);
        int step = Integer.parseInt(a[1]);
        String[] q = a[3].split(",");
        int x0 = Integer.parseInt(q[0]), z0 = Integer.parseInt(q[1]), n = Integer.parseInt(q[2]) / step;
        BufferedImage img = new BufferedImage(2 * n + 8, n, BufferedImage.TYPE_INT_RGB);
        for (int on = 0; on < 2; on++) {
            var src = new RiverScan.Source(seed, new File("build/deltamap/" + on).toPath());
            Deltas.ENABLED = true;
            var all = src.noise().deltas.near(x0, z0, x0 + n * step, z0 + n * step);
            Deltas.ENABLED = on == 1;
            int[] top = new int[n * n], col = new int[n * n];
            boolean[] wet = new boolean[n * n];
            int block = Math.max(1, 64 / step);
            ThreadLocal<ColumnSampler> cs = ThreadLocal.withInitial(() -> new ColumnSampler(src));
            IntStream.range(0, (n + block - 1) / block).parallel().forEach(bj -> {
                ColumnSampler s = cs.get();
                ColumnSampler.Column c = new ColumnSampler.Column();
                for (int bi = 0; bi < n; bi += block) {
                    s.prepareRivers(x0 + bi * step, z0 + bj * block * step, x0 + (bi + block) * step - 1, z0 + (bj + 1) * block * step - 1);
                    for (int j = bj * block; j < Math.min(n, (bj + 1) * block); j++) for (int i = bi; i < Math.min(n, bi + block); i++) {
                        s.sample(x0 + i * step, z0 + j * step, c);
                        int k = j * n + i;
                        wet[k] = c.waterTop > c.surfaceY;
                        top[k] = wet[k] ? c.waterTop : c.surfaceY;
                        int d = Math.min(120, (c.waterTop - c.surfaceY) * 5);
                        col[k] = wet[k] ? (70 - d / 2) << 16 | (170 - d) << 8 | (240 - d / 2) : switch (c.biome) {
                            case SWAMP -> 0x4c6b3a;
                            case MANGROVE_SWAMP -> 0x2f7a4a;
                            case SALT_MARSH -> 0x9aa860;
                            case BEACH -> 0xe6d79a;
                            case STONY_SHORE -> 0x909090;
                            case RIVER -> 0xc06040;
                            default -> 0x6faa50;
                        };
                    }
                }
            });
            for (int k = 0; k < n * n; k++) {
                int i = k % n, j = k / n, dz = top[Math.max(0, j - 1) * n + Math.max(0, i - 1)] - top[k];
                double sh = wet[k] ? 1 : Math.max(0.5, Math.min(1.3, 1 + dz * 0.8 / step));
                img.setRGB(i + on * (n + 8), j, Math.min(255, (int) ((col[k] >> 16 & 255) * sh)) << 16 | Math.min(255, (int) ((col[k] >> 8 & 255) * sh)) << 8 | Math.min(255, (int) ((col[k] & 255) * sh)));
            }
            boats(all, wet, top, n, step, x0, z0, on == 1 ? "with" : "without");
            ponds(all, wet, top, n, step, x0, z0, on == 1 ? "with" : "without");
        }
        File f = new File(a[2]);
        f.getAbsoluteFile().getParentFile().mkdirs();
        ImageIO.write(img, "png", f);
    }

    /** Can a boat go from the sea at the map's edge to each river over water at sea level (use step 2: a boat needs 2 blocks)? */
    private static void boats(java.util.List<Deltas.Delta> all, boolean[] wet, int[] top, int n, int step, int x0, int z0, String name) {
        boolean[] seen = new boolean[n * n];
        int[] queue = new int[n * n];
        int head = 0, tail = 0;
        for (int c = 0; c < n * n; c++) {
            int i = c % n, j = c / n;
            if ((i == 0 || j == 0 || i == n - 1 || j == n - 1) && wet[c] && top[c] == 62) { seen[c] = true; queue[tail++] = c; }
        }
        while (head < tail) {
            int c = queue[head++], i = c % n, j = c / n;
            for (int q = 0; q < 4; q++) {
                int ni = i + (q == 0 ? 1 : q == 1 ? -1 : 0), nj = j + (q == 2 ? 1 : q == 3 ? -1 : 0), o = nj * n + ni;
                if (ni < 0 || nj < 0 || ni >= n || nj >= n || seen[o] || !wet[o] || top[o] != 62) continue;
                seen[o] = true;
                queue[tail++] = o;
            }
        }
        for (Deltas.Delta d : all) {
            double[] s = d.start();
            int i = (int) (s[0] - x0) / step, j = (int) (s[1] - z0) / step;
            if (i < 0 || j < 0 || i >= n || j >= n) continue;
            System.out.printf("%s deltas: boat from the sea to the river at %.0f, %.0f: %s%n", name, s[0], s[1], seen[j * n + i] ? "yes" : "NO (" + (wet[j * n + i] ? "water " : "ground ") + top[j * n + i] + ")");
        }
    }

    private static void ponds(java.util.List<Deltas.Delta> all, boolean[] wet, int[] top, int n, int step, int x0, int z0, String name) {
        boolean[] seen = new boolean[n * n];
        int[] queue = new int[n * n];
        int count = 0;
        StringBuilder where = new StringBuilder();
        for (int s = 0; s < n * n; s++) {
            if (!wet[s] || seen[s]) continue;
            int head = 0, tail = 0;
            boolean edge = false;
            seen[s] = true;
            queue[tail++] = s;
            while (head < tail) {
                int c = queue[head++], i = c % n, j = c / n;
                if (i == 0 || j == 0 || i == n - 1 || j == n - 1) { edge = true; continue; }
                for (int dj = -1; dj <= 1; dj++) for (int di = -1; di <= 1; di++) {
                    int o = c + dj * n + di;
                    if (wet[o] && !seen[o]) { seen[o] = true; queue[tail++] = o; }
                }
            }
            int px = x0 + s % n * step, pz = z0 + s / n * step;
            if (edge || all.stream().noneMatch(d -> d.sediment(px, pz) > 0)) continue;
            if (tail * step * step >= 400 || top[s] > 62) {
                System.out.printf("%s deltas: lake of %d blocks at (%d,%d), top %d%n", name, tail * step * step, x0 + queue[tail / 2] % n * step, z0 + queue[tail / 2] / n * step, top[s]);
                continue;
            }
            if (count++ < 12) where.append(" (").append(x0 + s % n * step).append(',').append(z0 + s / n * step).append(')');
        }
        System.out.printf("%s deltas: %d small ponds at sea level%s%n", name, count, where);
    }
}
