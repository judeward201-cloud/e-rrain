package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.BiomeId;
import com.earthterrain.gen.core.Biomes;
import com.earthterrain.gen.core.RegionMaps;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.IntStream;

/**
 * Scraps of green or bare ground inside snowfields (G1.4.8.6): connected patches of drawn, snowless land whose edge is mostly snow,
 * sampled every 16 blocks, by size, with the biomes in them. Regions stay in build/probe; biomes are picked again.
 * gradlew runBiomeAudit -PauditMain=com.earthterrain.gen.chunk.SnowScrapScan --args="seed out.png x,z,size ..." (x,z is the middle; the first square is drawn).
 */
public final class SnowScrapScan {
    static final int STEP = 16;
    /** Patches under this many blocks squared are too small to read as a place. */
    static final int[] SIZES = {4096, 16384, 65536, 262144};

    static boolean snow(BiomeId b) {
        return Biomes.snowy(b);
    }

    public static void main(String[] a) throws Exception {
        long seed = Long.parseLong(a[0]);
        var src = new BiomePairProbe.Fresh(new RiverScan.Source(seed, Path.of("build/probe")), new ConcurrentHashMap<>());
        if (Boolean.getBoolean("old")) { ColumnSampler.SNOW_BORDER = false; Biomes.SCRAP_CELLS = 0; }
        for (int k = 2; k < a.length; k++) {
            int[] p = Arrays.stream(a[k].split(",")).mapToInt(Integer::parseInt).toArray();
            scan(src, p[0] - p[2] / 2, p[1] - p[2] / 2, p[2], k == 2 ? a[1] : null);
        }
    }

    static void scan(BiomePairProbe.Fresh src, int x0, int z0, int size, String png) throws Exception {
        int w = size / STEP;
        BiomeId[] b = new BiomeId[w * w];
        int[] y = new int[w * w];
        String[] about = new String[w * w];
        IntStream.range(0, w).parallel().forEach(j -> {
            ColumnSampler cs = new ColumnSampler(src);
            for (int i = 0; i < w; i++) {
                int x = x0 + i * STEP, z = z0 + j * STEP;
                b[j * w + i] = cs.surfaceBiomeAt(x, z);
                y[j * w + i] = cs.surfaceYAt(x, z);
                int[] o = cs.ownerRegion(x, z);
                RegionMaps m = src.region(o[0], o[1]);
                int q = m.index(Math.floorDiv(x, 32), Math.floorDiv(z, 32));
                about[j * w + i] = String.format(Locale.ROOT, "tsl%.2f t%.2f r%.2f slope%.2f map %s", m.tsl[q], m.temp[q], m.rain[q], m.slope[q], BiomeId.byId(m.biome[q]));
            }
        });
        int[] comp = new int[w * w], queue = new int[w * w];
        int[] count = new int[SIZES.length], area = new int[SIZES.length];
        List<Map<BiomeId, Integer>> kinds = new ArrayList<>();
        for (int s : SIZES) kinds.add(new TreeMap<>());
        List<String> examples = new ArrayList<>();
        int snowCells = 0, land = 0;
        for (BiomeId id : b) { if (snow(id)) snowCells++; if (!id.isOcean() && id != BiomeId.RIVER && id != BiomeId.FROZEN_RIVER) land++; }
        for (int s = 0; s < w * w; s++) {
            if (comp[s] != 0 || !Biomes.isLand(b[s]) || snow(b[s])) continue;
            int head = 0, tail = 0, white = 0, other = 0;
            boolean edge = false;
            Map<BiomeId, Integer> in = new TreeMap<>();
            queue[tail++] = s; comp[s] = 1;
            while (head < tail) {
                int c = queue[head++], i = c % w, j = c / w;
                in.merge(b[c], 1, Integer::sum);
                for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                    int ii = i + d[0], jj = j + d[1], o = jj * w + ii;
                    if (ii < 0 || jj < 0 || ii >= w || jj >= w) { edge = true; continue; }
                    if (Biomes.isLand(b[o]) && !snow(b[o])) { if (comp[o] == 0) { comp[o] = 1; queue[tail++] = o; } }
                    else if (snow(b[o])) white++;
                    else other++;
                }
            }
            if (edge || white < 2 * other || white == 0) continue;
            int blocks = tail * STEP * STEP;
            for (int q = 0; q < SIZES.length; q++) if (blocks < SIZES[q]) {
                count[q]++; area[q] += tail;
                int qq = q; in.forEach((id, n) -> kinds.get(qq).merge(id, n, Integer::sum));
                if (q > 0 && examples.size() < 14) examples.add("(" + (x0 + s % w * STEP) + "," + (z0 + s / w * STEP) + ") y" + y[s] + " " + tail + " samples " + in + " " + about[s]);
                break;
            }
        }
        System.out.printf(Locale.ROOT, "seed %d %d,%d +%d: snow %.2f%% of land; scraps in snow:%n", src.seed(), x0, z0, size, 100.0 * snowCells / Math.max(1, land));
        for (int q = 0; q < SIZES.length; q++) System.out.printf("  under %d blocks2: %d patches, %d samples %s%n", SIZES[q], count[q], area[q], kinds.get(q));
        examples.forEach(e -> System.out.println("    " + e));
        if (png == null) return;
        BufferedImage img = new BufferedImage(w, w, BufferedImage.TYPE_INT_RGB);
        for (int c = 0; c < w * w; c++) {
            int dy = c % w > 0 && c >= w ? 2 * y[c] - y[c - 1] - y[c - w] : 0;
            img.setRGB(c % w, c / w, StrataPeek.shade(b[c].color, Math.max(0.5, Math.min(1.3, 0.95 + dy * 0.02))));
        }
        javax.imageio.ImageIO.write(img, "png", Path.of(png).toFile());
    }
}
