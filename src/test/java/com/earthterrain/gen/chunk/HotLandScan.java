package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.BiomeId;
import com.earthterrain.gen.core.Biomes;
import com.earthterrain.gen.core.GenSettings;
import com.earthterrain.gen.core.RegionMaps;
import com.earthterrain.gen.core.RegionSource;
import com.earthterrain.gen.core.WorldNoise;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.IntStream;

/**
 * What a warmer start for desert and the other hot biomes changes (G1.4.8.2): 24x24 km, every 32 blocks like
 * {@link BiomeAudit}, for the present 14 C, for the whole hot band from 16 and 18 C, and for desert and badlands alone from
 * 16 and 18 C. Prints the shares of land, what takes the place of each hot biome, and the {@link BiomeRules} counts. The regions
 * are built once per seed: picking the biomes is their last step, so only that is done again.
 * "badlands" before the seeds: badlands from 150 (as before G1.4.14), 200 and 250 (now) blocks above the sea instead (G1.4.14), with the largest
 * deserts, the heights where desert meets badlands, and the 1 km squares that change most. "map <seed> <x> <z> <out.png> <height> <height>":
 * 4x4 km from (x, z), biomes over hillshade, with badlands from the first height (left) and the second (right), and a count of blocks of the
 * other biome in the top 24 of desert and badlands columns.
 * Run: gradlew runBiomeAudit -PauditMain=com.earthterrain.gen.chunk.HotLandScan --args="42 777".
 */
public final class HotLandScan {
    record Variant(String name, double hot, double desert, double high) {}

    static final List<Variant> VARIANTS = List.of(new Variant("now", 0.58, 0.58, 250), new Variant("all16", 0.62, 0.62, 250),
            new Variant("all18", 0.66, 0.66, 250), new Variant("des16", 0.58, 0.62, 250), new Variant("des18", 0.58, 0.66, 250));
    static final List<Variant> HEIGHTS = List.of(new Variant("h150", 0.58, 0.58, 150), new Variant("h200", 0.58, 0.58, 200), new Variant("h250", 0.58, 0.58, 250));
    static final int STEP = 32, HALF = 12000, W = 2 * HALF / STEP + 1;

    /** The regions of a source, with their biomes picked again under the present settings. */
    record Again(RegionSource raw, ConcurrentHashMap<Long, RegionMaps> done) implements RegionSource {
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

    static BiomeRules.Grid scan(RegionSource src) {
        BiomeRules.Grid g = new BiomeRules.Grid(new BiomeId[W * W], new int[W * W], new boolean[W * W], W, -HALF, -HALF, STEP);
        IntStream.range(0, W).parallel().forEach(j -> {
            ColumnSampler cs = new ColumnSampler(src);
            ColumnSampler.Column c = new ColumnSampler.Column();
            for (int i = 0; i < W; i++) {
                int at = j * W + i;
                cs.sample(-HALF + i * STEP, -HALF + j * STEP, c);
                g.b()[at] = c.biome;
                g.y()[at] = c.surfaceY;
                g.water()[at] = !land(c.biome) || c.waterTop != Integer.MIN_VALUE && c.waterTop > c.surfaceY;
            }
        });
        return g;
    }

    static boolean land(BiomeId b) {
        return !b.isOcean() && b != BiomeId.RIVER && b != BiomeId.FROZEN_RIVER;
    }

    public static void main(String[] a) throws java.io.IOException {
        BiomeRules rules = BiomeRules.load();
        double hot = Biomes.HOT, desert = Biomes.DESERT_MIN, high = Biomes.BADLANDS_MIN_H;
        if (a[0].equals("map")) { map(a); return; }
        boolean heights = a[0].equals("badlands");
        if (heights) a = Arrays.copyOfRange(a, 1, a.length);
        for (String s : a) {
            RiverScan.Source raw = new RiverScan.Source(Long.parseLong(s), null);
            BiomeId[] now = null;
            for (Variant v : heights ? HEIGHTS : VARIANTS) {
                Biomes.HOT = v.hot;
                Biomes.DESERT_MIN = v.desert;
                Biomes.BADLANDS_MIN_H = v.high;
                BiomeRules.Grid g;
                try {
                    g = scan(new Again(raw, new ConcurrentHashMap<>()));
                } finally {
                    Biomes.HOT = hot;
                    Biomes.DESERT_MIN = desert;
                    Biomes.BADLANDS_MIN_H = high;
                }
                if (now == null) now = g.b();
                print(s + " " + v.name, g, now, rules);
                if (heights) deserts(g, now);
            }
        }
    }

    private static void print(String head, BiomeRules.Grid g, BiomeId[] now, BiomeRules rules) {
        double land = Arrays.stream(g.b()).filter(HotLandScan::land).count();
        Map<BiomeId, Integer> n = new EnumMap<>(BiomeId.class);
        Map<BiomeId, Map<BiomeId, Integer>> to = new EnumMap<>(BiomeId.class);
        int changed = 0;
        for (int k = 0; k < now.length; k++) {
            BiomeId b = g.b()[k];
            if (land(b)) n.merge(b, 1, Integer::sum);
            if (b == now[k]) continue;
            changed++;
            to.computeIfAbsent(now[k], q -> new EnumMap<>(BiomeId.class)).merge(b, 1, Integer::sum);
        }
        System.out.printf(Locale.ROOT, "== %s: changed %.2f%% of land%n  share", head, 100 * changed / land);
        n.forEach((b, c) -> System.out.printf(Locale.ROOT, " %s %.2f", b, 100 * c / land));
        System.out.println();
        to.forEach((b, m) -> {
            StringBuilder l = new StringBuilder("  was " + b + ":");
            m.entrySet().stream().sorted(Map.Entry.<BiomeId, Integer>comparingByValue().reversed()).limit(5)
                    .forEach(e -> l.append(String.format(Locale.ROOT, " %s %.2f", e.getKey(), 100 * e.getValue() / land)));
            System.out.println(l);
        });
        // Rule number -> {places with an error, places with a warning}
        Map<String, int[]> sum = new TreeMap<>();
        for (BiomeRules.Hit h : rules.check(g)) {
            String key = h.rule().contains(" island ") ? "4 island" : h.rule().contains(" patch ") ? "4 patch" : h.rule().substring(0, 1);
            sum.computeIfAbsent(key, q -> new int[2])[h.error() ? 0 : 1] += h.places();
        }
        StringBuilder l = new StringBuilder("  rules (errors/warnings)");
        sum.forEach((k, c) -> l.append("  ").append(k).append(": ").append(c[0]).append('/').append(c[1]));
        System.out.println(l);
        rules.shareTable(g).forEach((k, v) -> { if (v[0] < v[1] || v[0] > v[2]) System.out.printf(Locale.ROOT, "  off target %s %.1f (%.0f-%.0f)%n", k, v[0], v[1], v[2]); });
    }

    /** The largest deserts and badlands, the heights where the two meet, and the squares where most badlands became desert. */
    private static void deserts(BiomeRules.Grid g, BiomeId[] now) {
        for (BiomeId b : new BiomeId[]{BiomeId.DESERT, BiomeId.BADLANDS}) {
            List<int[]> size = new ArrayList<>(); // samples, first one, 1 if it goes on outside the scan
            boolean[] seen = new boolean[W * W];
            for (int s = 0; s < seen.length; s++) {
                if (seen[s] || g.b()[s] != b) continue;
                Deque<Integer> q = new ArrayDeque<>(List.of(s));
                seen[s] = true;
                int n = 0, edge = 0;
                while (!q.isEmpty()) {
                    int k = q.pop(), i = k % W, j = k / W;
                    n++;
                    for (int dj = -1; dj <= 1; dj++) for (int di = -1; di <= 1; di++) {
                        if (i + di < 0 || j + dj < 0 || i + di >= W || j + dj >= W) { edge = 1; continue; }
                        int o = k + dj * W + di;
                        if (!seen[o] && g.b()[o] == b) { seen[o] = true; q.push(o); }
                    }
                }
                size.add(new int[]{n, s, edge});
            }
            size.sort((x, y) -> y[0] - x[0]);
            System.out.printf(Locale.ROOT, "  %s: %d patches, %d of 0.25 km2 or more; largest", b, size.size(), size.stream().filter(x -> x[0] * STEP * STEP >= 250000).count());
            for (int[] x : size.subList(0, Math.min(3, size.size())))
                System.out.printf(Locale.ROOT, " %.2f km2%s %s", x[0] * STEP * STEP / 1e6, x[2] == 1 ? " (goes on outside)" : "", g.at(x[1]));
            System.out.println();
        }
        List<Integer> meet = new ArrayList<>();
        for (int k = 0; k < W * W; k++) for (int o : new int[]{k % W + 1 < W ? k + 1 : k, k + W < W * W ? k + W : k}) {
            BiomeId p = g.b()[k], q = g.b()[o];
            if (p == BiomeId.DESERT && q == BiomeId.BADLANDS || p == BiomeId.BADLANDS && q == BiomeId.DESERT) meet.add((g.y()[k] + g.y()[o]) / 2 - 63);
        }
        Collections.sort(meet);
        if (!meet.isEmpty()) System.out.printf("  desert meets badlands at %d places, height above the sea: 10%% %d, half %d, 90%% %d%n", meet.size(),
                meet.get(meet.size() / 10), meet.get(meet.size() / 2), meet.get(meet.size() * 9 / 10));
        int[] square = new int[24 * 24];
        for (int k = 0; k < W * W; k++) if (now[k] == BiomeId.BADLANDS && g.b()[k] == BiomeId.DESERT)
            square[Math.min(23, k / W * STEP / 1000) * 24 + Math.min(23, k % W * STEP / 1000)]++;
        StringBuilder l = new StringBuilder("  most badlands turned desert, from (x,z):");
        IntStream.range(0, square.length).boxed().sorted((x, y) -> square[y] - square[x]).limit(3).filter(k -> square[k] > 0)
                .forEach(k -> l.append(String.format(Locale.ROOT, " (%d,%d) %.2f km2", k % 24 * 1000 - HALF, k / 24 * 1000 - HALF, square[k] * STEP * STEP / 1e6)));
        System.out.println(l);
    }

    private static void map(String[] a) throws java.io.IOException {
        HeadlessChunks.boot();
        int x0 = Integer.parseInt(a[2]), z0 = Integer.parseInt(a[3]), n = 512, step = 8;
        double high = Biomes.BADLANDS_MIN_H;
        RiverScan.Source raw = new RiverScan.Source(Long.parseLong(a[1]), null);
        var img = new java.awt.image.BufferedImage(2 * n + 8, n, java.awt.image.BufferedImage.TYPE_INT_RGB);
        for (int side = 0; side < 2; side++) {
            int at = side * (n + 8);
            Biomes.BADLANDS_MIN_H = Double.parseDouble(a[5 + side]);
            RegionSource src = new Again(raw, new ConcurrentHashMap<>());
            int[] y = new int[n * n], color = new int[n * n];
            var red = new java.util.concurrent.atomic.AtomicIntegerArray(4); // desert columns, with red blocks; badlands columns, with sand
            IntStream.range(0, n).parallel().forEach(j -> {
                ColumnSampler cs = new ColumnSampler(src);
                Surface ground = new Surface(raw.noise());
                ColumnSampler.Column c = new ColumnSampler.Column();
                for (int i = 0; i < n; i++) {
                    int x = x0 + i * step, z = z0 + j * step;
                    cs.sample(x, z, c);
                    boolean wet = c.waterTop > c.surfaceY;
                    y[j * n + i] = wet ? c.waterTop : c.surfaceY;
                    color[j * n + i] = wet ? 0x3C6EC8 : c.biome.color;
                    if (wet || c.biome != BiomeId.DESERT && c.biome != BiomeId.BADLANDS) continue;
                    ground.begin(x, z, c);
                    boolean desert = c.biome == BiomeId.DESERT, other = false;
                    for (int d = 0; d < (desert ? 24 : 1); d++) {
                        var st = ground.at(c.surfaceY - d);
                        if (st == null) continue;
                        String name = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(st.getBlock()).getPath();
                        other |= desert ? name.contains("terracotta") || name.startsWith("red_sand") : name.equals("sand") || name.equals("sandstone");
                    }
                    red.incrementAndGet(desert ? 0 : 2);
                    if (other) red.incrementAndGet(desert ? 1 : 3);
                }
            });
            for (int j = 0; j < n; j++) for (int i = 0; i < n; i++) {
                double gx = (y[j * n + Math.min(n - 1, i + 1)] - y[j * n + Math.max(0, i - 1)]) / (2.0 * step);
                double gz = (y[Math.min(n - 1, j + 1) * n + i] - y[Math.max(0, j - 1) * n + i]) / (2.0 * step);
                double l = Math.max(0.35, Math.min(1.15, 1 + 0.8 * (gx + gz)));
                int c = color[j * n + i], rgb = 0;
                for (int q = 16; q >= 0; q -= 8) rgb = rgb << 8 | (int) Math.min(255, (c >> q & 255) * l);
                img.setRGB(at + i, j, rgb);
            }
            System.out.printf("badlands from %.0f: %d desert columns, %d with red blocks in the top 24; %d badlands columns, %d with sand on top%n",
                    Biomes.BADLANDS_MIN_H, red.get(0), red.get(1), red.get(2), red.get(3));
        }
        Biomes.BADLANDS_MIN_H = high;
        java.io.File out = new java.io.File(a[4]);
        out.getAbsoluteFile().getParentFile().mkdirs();
        javax.imageio.ImageIO.write(img, "png", out);
    }
}
