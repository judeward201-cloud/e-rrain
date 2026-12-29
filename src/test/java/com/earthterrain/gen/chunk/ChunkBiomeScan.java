package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.BiomeId;
import com.earthterrain.gen.core.Biomes;
import com.earthterrain.gen.core.RegionSource;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.IntStream;

/**
 * What the column check ({@link ColumnSampler#surfaceBiomeAt}) changes in the biomes chunks store, against the drawn map biome they
 * stored before G1.4.13, on the 4-block grid of the world's biomes.
 * "count seed [x,z]": 100 windows of 512 blocks over 24 x 24 km round the point. "map seed out.png x,z,size": before and after, x,z is the middle.
 * gradlew runBiomeAudit -PauditMain=com.earthterrain.gen.chunk.ChunkBiomeScan --args="count 42"
 */
public final class ChunkBiomeScan {
    static final int W = 128;

    /** Biomes of w x w quarts: what chunks stored before, what they store now, and the water. */
    static final class Window {
        final int w, x0, z0;
        final BiomeId[] old, now;
        /** 0 dry, 1 sea, 2 river, 3 lake or pond. */
        final byte[] wet;
        final int[] y;
        final Map<String, int[]> kinds = new TreeMap<>(), pairs = new TreeMap<>();
        final Map<String, String> at = new TreeMap<>();

        Window(RegionSource src, int x0, int z0, int w) {
            this.w = w; this.x0 = x0; this.z0 = z0;
            old = new BiomeId[w * w]; now = new BiomeId[w * w]; wet = new byte[w * w]; y = new int[w * w];
            ColumnSampler cs = new ColumnSampler(src);
            ColumnSampler.Column c = new ColumnSampler.Column();
            cs.prepareRivers(x0, z0, x0 + 4 * w - 1, z0 + 4 * w - 1);
            for (int k = 0; k < w * w; k++) {
                int x = x0 + k % w * 4 + 2, z = z0 + k / w * 4 + 2;
                now[k] = cs.surfaceBiomeAt(x, z);
                boolean worn = cs.wornToSea(x, z);
                int sy = y[k] = cs.surfaceYAt(x, z);
                old[k] = worn ? now[k] : cs.biomeAt(x, z);
                cs.sampleCore(x, z, c);
                boolean water = c.waterTop > c.surfaceY || worn;
                wet[k] = (byte) (!water ? 0 : c.river ? 2 : c.lake ? 3 : 1);
                if (old[k] == now[k]) continue;
                BiomeId o = old[k], n = now[k];
                String kind = n == BiomeId.SWAMP || n == BiomeId.MANGROVE_SWAMP || n == BiomeId.BOREAL_BOG ? "floodplain swamp"
                        : o == BiomeId.RIVER ? "river biome on dry ground"
                        : o.isOcean() ? sy <= 70 ? "sea biome on low dry ground" : "sea biome on high dry ground"
                        : n.isOcean() ? "shore under water" : Biomes.isLand(n) && sy > Biomes.BEACH_MAX_Y && (o == BiomeId.BEACH || o == BiomeId.SALT_MARSH) ? "beach too high" : "peak too low";
                kinds.computeIfAbsent(kind, q -> new int[1])[0]++;
                pairs.computeIfAbsent(kind + ": " + o + " -> " + n, q -> new int[1])[0]++;
                at.putIfAbsent(kind + ": " + o + " -> " + n, x + "," + z + " y" + sy);
            }
        }

        /** Patches of at most 3 quarts, by biome. */
        Map<BiomeId, int[]> specks(BiomeId[] b, Map<BiomeId, String> where) {
            Map<BiomeId, int[]> out = new TreeMap<>();
            boolean[] seen = new boolean[w * w];
            int[] q = new int[w * w];
            for (int s = 0; s < w * w; s++) {
                if (seen[s]) continue;
                int n = 0, m = 0;
                boolean edge = false;
                q[n++] = s; seen[s] = true;
                while (m < n) {
                    int k = q[m++], i = k % w, j = k / w;
                    if (i == 0 || j == 0 || i == w - 1 || j == w - 1) edge = true;
                    for (int d = 0; d < 9; d++) {
                        int a = i + d % 3 - 1, e = j + d / 3 - 1;
                        if (a < 0 || e < 0 || a >= w || e >= w || seen[e * w + a] || b[e * w + a] != b[s]) continue;
                        seen[e * w + a] = true; q[n++] = e * w + a;
                    }
                }
                if (n > 3 || edge) continue;
                out.computeIfAbsent(b[s], t -> new int[1])[0]++;
                where.putIfAbsent(b[s], (x0 + s % w * 4 + 2) + "," + (z0 + s / w * 4 + 2));
            }
            return out;
        }
    }

    static <K> void add(Map<K, int[]> to, Map<K, int[]> from) {
        from.forEach((k, v) -> to.computeIfAbsent(k, q -> new int[1])[0] += v[0]);
    }

    static <K> String list(Map<K, int[]> m, int most) {
        StringBuilder s = new StringBuilder();
        m.entrySet().stream().sorted(Comparator.comparingInt(e -> -e.getValue()[0])).limit(most).forEach(e -> s.append(' ').append(e.getKey()).append(' ').append(e.getValue()[0]).append(','));
        return s.toString();
    }

    public static void main(String[] a) throws Exception {
        long seed = Long.parseLong(a[1]);
        RiverScan.Source src = new RiverScan.Source(seed, Path.of("build/scan-regions-" + seed));
        if (a[0].equals("map")) { map(src, a); return; }
        int[] p = a.length > 2 ? Arrays.stream(a[2].split(",")).mapToInt(Integer::parseInt).toArray() : new int[2];
        Map<String, int[]> kinds = new TreeMap<>(), pairs = new TreeMap<>(), water = new TreeMap<>();
        Map<String, String> at = new TreeMap<>();
        Map<BiomeId, int[]> before = new TreeMap<>(), after = new TreeMap<>();
        Map<BiomeId, String> wa = new TreeMap<>(), wb = new TreeMap<>();
        IntStream.range(0, 100).parallel().forEach(k -> {
            Window v = new Window(src, p[0] + (k % 10 - 5) * 2400 + 1024, p[1] + (k / 10 - 5) * 2400 + 1024, W);
            synchronized (kinds) {
                add(kinds, v.kinds); add(pairs, v.pairs); v.at.forEach(at::putIfAbsent);
                add(before, v.specks(v.old, wb)); add(after, v.specks(v.now, wa));
                for (int i = 0; i < W * W; i++) for (int s = 0; s < 2; s++) {
                    BiomeId b = (s == 0 ? v.old : v.now)[i];
                    String t = b.isOcean() ? "sea" : b == BiomeId.RIVER ? "river" : b == BiomeId.FROZEN_RIVER ? "frozen river" : Biomes.snowy(b) ? "snowy" : Biomes.isLand(b) ? "land" : Biomes.shore(b) ? "shore" : "peak";
                    water.computeIfAbsent((v.wet[i] == 0 ? "dry" : v.wet[i] == 1 ? "sea" : v.wet[i] == 2 ? "river" : "lake") + " column, " + t + " biome " + (s == 0 ? "before" : "after"), q -> new int[1])[0]++;
                }
            }
        });
        int all = 100 * W * W, diff = kinds.values().stream().mapToInt(v -> v[0]).sum();
        System.out.printf(Locale.ROOT, "seed %d: %d of %d columns differ (%.2f%%)%n", seed, diff, all, 100.0 * diff / all);
        System.out.println(" kinds:" + list(kinds, 20));
        pairs.entrySet().stream().sorted(Comparator.comparingInt(e -> -e.getValue()[0])).limit(40).forEach(e -> System.out.println("  " + e.getKey() + " " + e.getValue()[0] + " (" + at.get(e.getKey()) + ")"));
        water.forEach((k, v) -> System.out.println(" " + k + " " + v[0]));
        System.out.println(" specks before " + before.values().stream().mapToInt(v -> v[0]).sum() + ":" + list(before, 12));
        System.out.println(" specks after " + after.values().stream().mapToInt(v -> v[0]).sum() + ":" + list(after, 12));
        System.out.println(" " + wa);
    }

    private static void map(RegionSource src, String[] a) throws Exception {
        int[] p = Arrays.stream(a[3].split(",")).mapToInt(Integer::parseInt).toArray();
        int w = p[2] / 4, px = 2;
        Window v = new Window(src, Math.floorDiv(p[0] - p[2] / 2, 4) * 4, Math.floorDiv(p[1] - p[2] / 2, 4) * 4, w);
        BufferedImage img = new BufferedImage(2 * w * px + 8, w * px, BufferedImage.TYPE_INT_RGB);
        for (int k = 0; k < w * w; k++) for (int s = 0; s < 2; s++) {
            int rgb = (s == 0 ? v.old : v.now)[k].color;
            if (v.wet[k] != 0) rgb = (rgb >> 1 & 0x7f7f7f) + 0x10; // water: darker
            for (int d = 0; d < px * px; d++) img.setRGB(s * (w * px + 8) + k % w * px + d % px, k / w * px + d / px, rgb);
        }
        javax.imageio.ImageIO.write(img, "png", new java.io.File(a[2]));
        System.out.println(a[3] + ":" + list(v.pairs, 12));
    }
}
