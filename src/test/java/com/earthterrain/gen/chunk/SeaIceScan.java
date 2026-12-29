package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.BiomeId;
import com.earthterrain.gen.core.RegionMaps;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.IntStream;

/**
 * How far frozen sea lies from warmer water (G4.1.1.3's batch): per square of drawn biomes, sampled every 32 blocks.
 * gradlew runBiomeAudit -PauditMain=com.earthterrain.gen.chunk.SeaIceScan --args="seed out.png x0,z0,size ..."; without a square
 * it takes 48 x 48 km around 0,0. The picture has the biomes left and the temperature at sea level right (blue 0, white 0.22, red 1).
 */
public final class SeaIceScan {
    /** Sea this warm (about 12 C) has no ice within a day's walk. */
    static final double MILD = 0.55;

    public static void main(String[] a) throws Exception {
        long seed = Long.parseLong(a[0]);
        var src = new BiomePairProbe.Fresh(new RiverScan.Source(seed, Path.of("build/probe")), new java.util.concurrent.ConcurrentHashMap<>());
        List<String> areas = new ArrayList<>(Arrays.asList(a).subList(2, a.length));
        if (areas.isEmpty()) areas.add("-24576,-24576,49152");
        int k = 0;
        for (String s : areas) {
            int[] p = Arrays.stream(s.split(",")).mapToInt(Integer::parseInt).toArray();
            scan(src, p[0], p[1], p[2], k++ == 0 ? a[1] : null);
        }
    }

    static void scan(BiomePairProbe.Fresh src, int x0, int z0, int size, String png) throws Exception {
        int step = 32, w = size / step;
        BiomeId[] b = new BiomeId[w * w];
        float[] t = new float[w * w], sun = new float[w * w];
        IntStream.range(0, w).parallel().forEach(j -> {
            ColumnSampler cs = new ColumnSampler(src);
            for (int i = 0; i < w; i++) {
                int x = x0 + i * step + 16, z = z0 + j * step + 16;
                b[j * w + i] = cs.biomeAt(x, z);
                int[] o = cs.ownerRegion(x, z);
                RegionMaps m = src.region(o[0], o[1]);
                int q = m.index(Math.floorDiv(x, 32), Math.floorDiv(z, 32));
                t[j * w + i] = m.tsl[q]; sun[j * w + i] = m.sun[q];
            }
        });
        int sea = 0, ice = 0, warm = 0, lone = 0, steep = 0;
        int[] near = new int[5], blue = new int[5], reach = {2, 4, 8, 16, 32};
        String worst = "";
        double jump = 0;
        for (int c = 0; c < w * w; c++) {
            int i = c % w, j = c / w;
            if (i > 0 && j > 0) {
                double g = Math.max(Math.abs(t[c] - t[c - 1]), Math.abs(t[c] - t[c - w]));
                if (g > jump) { jump = g; worst = (x0 + i * step) + "," + (z0 + j * step); }
                if (g > 0.02) steep++;
            }
            if (!b[c].isOcean()) continue;
            sea++;
            if (b[c] == BiomeId.WARM_OCEAN || b[c] == BiomeId.CORAL_SHELF) warm++;
            if (b[c] != BiomeId.FROZEN_OCEAN) continue;
            ice++;
            double best = 1e9, other = 1e9;
            for (int dj = -32; dj <= 32; dj++) for (int di = -32; di <= 32; di++) {
                int ii = i + di, jj = j + dj;
                if (ii < 0 || jj < 0 || ii >= w || jj >= w) continue;
                int o = jj * w + ii;
                if (b[o].isOcean() && t[o] > MILD) best = Math.min(best, Math.hypot(di, dj));
                if (b[o].isOcean() && b[o] != BiomeId.FROZEN_OCEAN && b[o] != BiomeId.KELP_SHELF && !b[o].name().contains("COLD")) other = Math.min(other, Math.hypot(di, dj));
            }
            for (int q = 0; q < near.length; q++) if (other <= reach[q]) blue[q]++;
            for (int q = 0; q < near.length; q++) if (best <= reach[q]) near[q]++;
        }
        // Patches of frozen sea, by size.
        boolean[] seen = new boolean[w * w];
        int[] queue = new int[w * w];
        int patches = 0, small = 0;
        for (int s = 0; s < w * w; s++) {
            if (seen[s] || b[s] != BiomeId.FROZEN_OCEAN) continue;
            int head = 0, tail = 0;
            queue[tail++] = s; seen[s] = true;
            while (head < tail) {
                int c = queue[head++], i = c % w, j = c / w;
                for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                    int ii = i + d[0], jj = j + d[1], o = jj * w + ii;
                    if (ii < 0 || jj < 0 || ii >= w || jj >= w || seen[o] || b[o] != BiomeId.FROZEN_OCEAN) continue;
                    seen[o] = true; queue[tail++] = o;
                }
            }
            patches++;
            if (tail < 49) small++;
        }
        System.out.printf(Locale.ROOT, "seed %d %d,%d +%d: sea %d, frozen %d in %d patches (%d under 49 cells), warm %d; frozen within 64/128/256/512/1024 blocks of temperate or warm sea biomes: %s, of sea over %.2f: %s; steepest temperature %.3f per 32 blocks at %s, over 0.02 in %d cells%n",
                src.seed(), x0, z0, size, sea, ice, patches, small, warm, Arrays.toString(blue), MILD, Arrays.toString(near), jump, worst, steep);
        if (png == null) return;
        var img = new java.awt.image.BufferedImage(3 * w + 16, w, java.awt.image.BufferedImage.TYPE_INT_RGB);
        for (int c = 0; c < w * w; c++) {
            img.setRGB(c % w, c / w, b[c].color);
            img.setRGB(w + 8 + c % w, c / w, heat(t[c]));
            img.setRGB(2 * w + 16 + c % w, c / w, heat(sun[c]));
        }
        javax.imageio.ImageIO.write(img, "png", Path.of(png).toFile());
    }

    private static int heat(double t) {
        double k = t < 0.22 ? Math.max(0, t / 0.22) : Math.max(0, 1 - (t - 0.22) / 0.78);
        int lo = (int) (255 * k);
        return t < 0.22 ? lo << 16 | lo << 8 | 255 : 255 << 16 | lo << 8 | lo;
    }
}
