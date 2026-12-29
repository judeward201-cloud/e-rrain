package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.BiomeId;
import com.earthterrain.gen.core.BiomeGaps;
import com.earthterrain.gen.core.Biomes;
import com.earthterrain.gen.core.GenSettings;
import com.earthterrain.gen.core.RegionMaps;
import com.earthterrain.gen.core.WorldNoise;
import com.earthterrain.gen.core.RegionSource;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.IntStream;

/**
 * Fast loop for biome rules (G1.4.8.3): keeps the regions on disk in build/probe, only picks the biomes again, and
 * prints the rule 2 distances of {@link BiomeRules} with where each too-close pair comes from. Delete build/probe when
 * anything before the biome step changes. An argument seed,x,z,name instead draws build/probe/name.png: 4x4 km around the
 * point without (left) and with the gaps. islands=0 switches the island merge off for what follows (G1.4.11), belts=0 the
 * belts (G1.4.8.4); a map then shows them off (left) and on (right). Run: gradlew runBiomeAudit -PauditMain=com.earthterrain.gen.chunk.BiomePairProbe.
 */
public final class BiomePairProbe {
    /** Regions from disk with their biomes picked by the current code. */
    record Fresh(RiverScan.Source raw, ConcurrentHashMap<Long, RegionMaps> done) implements RegionSource {
        @Override public long seed() { return raw.seed(); }
        @Override public GenSettings settings() { return raw.settings(); }
        @Override public WorldNoise noise() { return raw.noise(); }
        @Override public RegionMaps region(int rx, int rz) {
            return done.computeIfAbsent(((long) rx << 32) ^ (rz & 0xFFFFFFFFL), k -> {
                RegionMaps m = raw.region(rx, rz);
                Biomes.assign(m);
                return m;
            });
        }
    }

    static final String[][] PAIRS = {{"DESERT", "TAIGA", "512"}, {"BADLANDS", "TAIGA", "384"}, {"SAVANNA", "TAIGA", "384"},
            {"DESERT", "SNOWY", "768"}, {"JUNGLE", "SNOWY", "1024"}, {"JUNGLE", "DESERT", "512"}};

    static boolean is(BiomeId b, String name) {
        return name.equals("SNOWY") ? b.name().startsWith("SNOWY_") : b.name().equals(name);
    }

    public static void main(String[] a) throws Exception {
        BiomeRules rules = BiomeRules.load();
        for (String s : a) {
            if (s.startsWith("islands=")) { Biomes.ISLAND_CELLS = Integer.parseInt(s.substring(8)); System.out.println(s); continue; }
            if (s.startsWith("belts=")) { BiomeGaps.BELTS = s.endsWith("1"); System.out.println(s); continue; }
            if (s.contains(",")) { map(s.split(",")); continue; }
            long seed = Long.parseLong(s);
            Fresh src = new Fresh(new RiverScan.Source(seed, Path.of("build/probe")), new ConcurrentHashMap<>());
            IntStream.range(0, 16).parallel().forEach(k -> src.region(k % 4 - 2, k / 4 - 2));
            int step = 32, half = 12000, w = 2 * half / step + 1;
            BiomeRules.Grid g = new BiomeRules.Grid(new BiomeId[w * w], new int[w * w], new boolean[w * w], w, -half, -half, step);
            int[] how = new int[w * w];
            int[][] own = new int[w * w][];
            float[] sea = new float[w * w], temp = new float[w * w], rain = new float[w * w];
            IntStream.range(0, w).parallel().forEach(j -> {
                ColumnSampler cs = new ColumnSampler(src);
                ColumnSampler.Column c = new ColumnSampler.Column();
                for (int i = 0; i < w; i++) {
                    int x = -half + i * step, z = -half + j * step, k = j * w + i;
                    cs.sample(x, z, c);
                    g.b()[k] = c.biome;
                    g.y()[k] = c.surfaceY;
                    g.water()[k] = c.biome == BiomeId.RIVER || c.biome == BiomeId.FROZEN_RIVER || c.biome.isOcean() || c.waterTop != Integer.MIN_VALUE && c.waterTop > c.surfaceY;
                    cs.biomeAt(x, z);
                    how[k] = cs.lastHow;
                    own[k] = cs.ownerRegion(x, z);
                    RegionMaps m = src.region(own[k][0], own[k][1]);
                    int q = m.index(Math.floorDiv(x, 32), Math.floorDiv(z, 32));
                    sea[k] = m.tsl[q]; temp[k] = m.temp[q]; rain[k] = m.rain[q];
                }
            });
            System.out.println("== seed " + seed);
            long land = Arrays.stream(g.b()).filter(Biomes::isLand).count(), tundra = Arrays.stream(g.b()).filter(b -> b == BiomeId.ALPINE_TUNDRA).count();
            System.out.printf(Locale.ROOT, "  alpine tundra %.2f%% of land%n", 100.0 * tundra / land);
            Map<BiomeId, Long> each = Arrays.stream(g.b()).filter(b -> !b.isOcean()).collect(java.util.stream.Collectors.groupingBy(b -> b, TreeMap::new, java.util.stream.Collectors.counting()));
            StringBuilder sb = new StringBuilder("  % of land:");
            each.forEach((b, c) -> sb.append(String.format(Locale.ROOT, " %s %.2f", b, 100.0 * c / land)));
            System.out.println(sb);
            rules.shareTable(g).forEach((n, v) -> System.out.printf(Locale.ROOT, "  share %s %.1f%%%n", n, v[0]));
            rules.check(g).stream().map(Object::toString).filter(t -> t.contains("distance") || t.contains("transition")
                    || t.startsWith("error") && t.contains(" 4 ")).forEach(t -> System.out.println("  " + t));
            for (String[] p : PAIRS) {
                int r = Integer.parseInt(p[2]) / step;
                Map<String, int[]> count = new TreeMap<>();
                Map<String, String> ex = new HashMap<>();
                for (int k = 0; k < w * w; k++) {
                    if (!is(g.b()[k], p[0])) continue;
                    int best = -1, bd = (r + 1) * (r + 1);
                    for (int dj = -r; dj <= r; dj++) for (int di = -r; di <= r; di++) {
                        int i = k % w + di, j = k / w + dj, d = di * di + dj * dj;
                        if (i >= 0 && j >= 0 && i < w && j < w && d < bd && is(g.b()[j * w + i], p[1])) { bd = d; best = j * w + i; }
                    }
                    if (best < 0) continue;
                    String key = p[0] + "|" + p[1] + " how " + how[k] + "," + how[best] + (Arrays.equals(own[k], own[best]) ? " same" : " other") + " region";
                    count.computeIfAbsent(key, q -> new int[1])[0]++;
                    ex.putIfAbsent(key, at(g, k, w) + tr(sea, temp, rain, k) + " / " + at(g, best, w) + tr(sea, temp, rain, best));
                }
                count.forEach((n, c) -> System.out.println("    " + c[0] + "  " + n + "  " + ex.get(n)));
            }
        }
    }

    private static void map(String[] a) throws Exception {
        int x0 = Integer.parseInt(a[1]) - 2048, z0 = Integer.parseInt(a[2]) - 2048, w = 512;
        Fresh src = new Fresh(new RiverScan.Source(Long.parseLong(a[0]), Path.of("build/probe")), new ConcurrentHashMap<>());
        var img = new java.awt.image.BufferedImage(2 * w + 8, w, java.awt.image.BufferedImage.TYPE_INT_RGB);
        boolean belts = BiomeGaps.BELTS;
        for (int side = 0; side < 2; side++) {
            if (belts) BiomeGaps.ENABLED = side == 1; else BiomeGaps.BELTS = side == 1;
            int at = side * (w + 8);
            IntStream.range(0, w).parallel().forEach(j -> {
                ColumnSampler cs = new ColumnSampler(src);
                for (int i = 0; i < w; i++) {
                    int rgb = cs.surfaceBiomeAt(x0 + i * 8, z0 + j * 8).color;
                    synchronized (img) { img.setRGB(at + i, j, rgb); }
                }
            });
        }
        BiomeGaps.ENABLED = true;
        BiomeGaps.BELTS = belts;
        javax.imageio.ImageIO.write(img, "png", Path.of("build/probe", a[3] + ".png").toFile());
    }

    private static String at(BiomeRules.Grid g, int k, int w) {
        return "(" + (-12000 + k % w * 32) + "," + (-12000 + k / w * 32) + ") y" + g.y()[k];
    }

    private static String tr(float[] sea, float[] t, float[] r, int k) {
        return String.format(Locale.ROOT, " tsl%.2f t%.2f r%.2f", sea[k], t[k], r[k]);
    }
}
