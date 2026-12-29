package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.BiomeId;
import com.earthterrain.gen.core.Biomes;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.IntStream;

/**
 * Biomes of river and lake water without and with the rule of G1.4.15 ({@link ColumnSampler#RIVER_WATER}), and sea biomes on dry ground
 * (G1.4.16), on the 4-block grid of the world's biomes. "count seed": 100 windows of 512 blocks over 24 x 24 km.
 * "count seed mouth" compares without and with {@link ColumnSampler#MOUTH_WATER} (G1.4.17) instead.
 * "spot seed x,z": that comparison for the 512 blocks round one place.
 * "map seed out.png x,z,size": without (left) and with (right); ice is pink, open water blue, over the land's biomes.
 * gradlew runBiomeAudit -PauditMain=com.earthterrain.gen.chunk.RiverBiomeScan --args="count 42"
 */
public final class RiverBiomeScan {
    static final int W = 128;

    static boolean cold(BiomeId b) { return Biomes.snowy(b) || b == BiomeId.FROZEN_RIVER || b == BiomeId.FROZEN_OCEAN; }

    /** Quarts of a window: biome, water (0 dry, 1 sea, 2 river, 3 lake, 4 pond) and ground height. */
    record Window(int x0, int z0, int w, BiomeId[] b, byte[] wet, int[] y, boolean[] seaMap) {
        static Window of(RiverScan.Source src, int x0, int z0, int w) {
            Window v = new Window(x0, z0, w, new BiomeId[w * w], new byte[w * w], new int[w * w], new boolean[w * w]);
            ColumnSampler cs = new ColumnSampler(src);
            ColumnSampler.Column c = new ColumnSampler.Column();
            cs.prepareRivers(x0, z0, x0 + 4 * w - 1, z0 + 4 * w - 1);
            for (int k = 0; k < w * w; k++) {
                int x = x0 + k % w * 4 + 2, z = z0 + k / w * 4 + 2;
                v.b[k] = cs.surfaceBiomeAt(x, z);
                v.y[k] = cs.surfaceYAt(x, z);
                boolean worn = cs.wornToSea(x, z);
                cs.sampleCore(x, z, c);
                v.seaMap[k] = v.y[k] <= 64 && cs.biomeAt(x, z).isOcean();
                v.wet[k] = (byte) (worn ? 1 : c.waterTop <= c.surfaceY ? 0 : c.pond ? 4 : c.river ? 2 : c.lake ? 3 : 1);
            }
            return v;
        }

        /** Side-by-side quarts of river or lake water, one of which freezes and the other not; where the first is. */
        int switches(int[] at, int[] pairs) {
            int n = 0;
            for (int j = 0; j < w; j++) for (int i = 0; i < w; i++) for (int d = 0; d < 2; d++) {
                int a = i + 1 - d, e = j + d, k = j * w + i, o = e * w + a;
                if (a >= w || e >= w || wet[k] != 2 && wet[k] != 3 || wet[o] != 2 && wet[o] != 3) continue;
                pairs[0]++;
                if (cold(b[k]) != cold(b[o]) && n++ == 0) { at[0] = x0 + i * 4 + 2; at[1] = z0 + j * 4 + 2; }
            }
            return n;
        }
    }

    public static void main(String[] a) throws Exception {
        long seed = Long.parseLong(a[1]);
        RiverScan.Source src = new RiverScan.Source(seed, Path.of("build/scan-regions-" + seed));
        if (a[0].equals("map")) { map(src, a); return; }
        boolean mouth = a.length > 2, spot = a[0].equals("spot");
        int[] p0 = spot ? Arrays.stream(a[2].split(",")).mapToInt(Integer::parseInt).toArray() : null;
        for (int on = 0; on < 2; on++) {
            ColumnSampler.RIVER_WATER = mouth || on == 1;
            ColumnSampler.MOUTH_WATER = on == 1;
            Map<String, Integer> n = new TreeMap<>();
            Map<String, String> where = new TreeMap<>();
            List<int[]> worst = new ArrayList<>();
            int[] pairs = new int[1];
            IntStream.range(0, spot ? 1 : 100).parallel().forEach(q -> {
                Window v = spot ? Window.of(src, Math.floorDiv(p0[0], 4) * 4 - 2 * W, Math.floorDiv(p0[1], 4) * 4 - 2 * W, W) : Window.of(src, (q % 10 - 5) * 2400 + 1024, (q / 10 - 5) * 2400 + 1024, W);
                synchronized (n) {
                    int[] at = new int[2];
                    int s = v.switches(at, pairs);
                    n.merge("switches ice/water", s, Integer::sum);
                    if (s > 0) worst.add(new int[]{s, at[0], at[1]});
                    for (int k = 0; k < W * W; k++) {
                        BiomeId b = v.b[k];
                        String t = null;
                        if (v.wet[k] == 0) {
                            if (v.seaMap[k]) { n.merge("dry, sea biome on the map, y" + v.y[k], 1, Integer::sum); where.putIfAbsent("dry, sea biome on the map, y" + v.y[k], at(v, k)); }
                            if (b.isOcean()) t = "dry, sea biome, y" + (v.y[k] > 64 ? "65+" : v.y[k]);
                            else if (b == BiomeId.RIVER || b == BiomeId.FROZEN_RIVER) t = "dry, river biome";
                            else t = Biomes.shore(b) ? "dry, shore" : "dry, other";
                        } else if (v.wet[k] > 1) {
                            t = (v.wet[k] == 2 ? "river" : v.wet[k] == 3 ? "lake" : "pond") + " water, " + (b == BiomeId.RIVER ? "river" : b == BiomeId.FROZEN_RIVER ? "frozen river" : b.isOcean() ? "sea" : cold(b) ? "snowy" : "land or shore");
                            if (v.wet[k] < 4) {
                                boolean snow = false, green = false;
                                for (int d = 0; d < 49; d++) {
                                    int i = k % W + d % 7 - 3, j = k / W + d / 7 - 3;
                                    if (i < 0 || j < 0 || i >= W || j >= W || v.wet[j * W + i] != 0) continue;
                                    if (cold(v.b[j * W + i])) snow = true; else green = true;
                                }
                                if (snow && !green && !cold(b)) { n.merge("open water in snow", 1, Integer::sum); where.putIfAbsent("open water in snow", at(v, k)); }
                                if (green && !snow && cold(b)) { n.merge("ice in snowless land", 1, Integer::sum); where.putIfAbsent("ice in snowless land", at(v, k)); }
                            }
                        } else if (!b.isOcean()) t = "sea water, " + (b == BiomeId.RIVER || b == BiomeId.FROZEN_RIVER ? "river" : "land or shore");
                        else t = "sea water, sea";
                        n.merge(t, 1, Integer::sum);
                        where.putIfAbsent(t, at(v, k));
                    }
                }
            });
            System.out.println("== seed " + seed + (on == 1 ? " AFTER" : " BEFORE") + ", of " + (spot ? 1 : 100) * W * W + "; pairs of river or lake water " + pairs[0]);
            n.forEach((k, v) -> System.out.println("  " + k + ": " + v + "  " + where.getOrDefault(k, "")));
            worst.sort((p, q) -> q[0] - p[0]);
            StringBuilder s = new StringBuilder("  most switches (count x,z):");
            for (int[] p : worst.subList(0, Math.min(8, worst.size()))) s.append(" ").append(p[0]).append(" (").append(p[1]).append(',').append(p[2]).append(')');
            System.out.println(s);
        }
    }

    private static String at(Window v, int k) {
        return "(" + (v.x0 + k % v.w * 4 + 2) + "," + (v.z0 + k / v.w * 4 + 2) + ") y" + v.y[k];
    }

    private static void map(RiverScan.Source src, String[] a) throws Exception {
        int[] p = Arrays.stream(a[3].split(",")).mapToInt(Integer::parseInt).toArray();
        int w = p[2] / 4, px = Math.max(1, 480 / w);
        BufferedImage img = new BufferedImage(2 * w * px + 8, w * px, BufferedImage.TYPE_INT_RGB);
        for (int s = 0; s < 2; s++) {
            ColumnSampler.RIVER_WATER = s == 1;
            Window v = Window.of(src, Math.floorDiv(p[0] - p[2] / 2, 4) * 4, Math.floorDiv(p[1] - p[2] / 2, 4) * 4, w);
            for (int k = 0; k < w * w; k++) {
                // Land pale (its biome half mixed with grey), so ice and water stand out.
                int rgb = v.wet[k] == 0 ? (v.b[k].color >> 1 & 0x7f7f7f) + 0x404040 : cold(v.b[k]) ? 0xff40ff : 0x1030d0;
                for (int d = 0; d < px * px; d++) img.setRGB(s * (w * px + 8) + k % w * px + d % px, k / w * px + d / px, rgb);
            }
        }
        javax.imageio.ImageIO.write(img, "png", new java.io.File(a[2]));
    }
}
