package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.BiomeId;
import com.earthterrain.gen.core.Biomes;
import java.util.*;

/**
 * Dense biome audit (G1.4.7.6): what a player sees walking around. Samples the world biome every {@code step} blocks
 * (default 16) and reports (1) stray patches: connected areas of a land biome smaller than {@link #STRAY} blocks² that
 * don't touch the scan edge, and (2) hot-dry biomes (desert, badlands, savanna) touching spruce or snow biomes. Each hit
 * is tagged with its cause: map (the region map has it), refine (dry river/shore replaced), blend (other region's map at
 * a region border), between (in-between biome at a clashing region border).
 * Run: gradlew runBiomeAudit -PauditMain=com.earthterrain.gen.chunk.BiomePatchAudit --args="seed [half] [step]"
 */
public final class BiomePatchAudit {
    // Groups and never-touch pairs from vault/Reference/Biomes/biome-rules.json (G1.4.8); windswept forest counts as
    // spruce here because it shows spruce trees in game.
    static final Set<BiomeId> HOT_DRY = EnumSet.of(BiomeId.DESERT, BiomeId.BADLANDS, BiomeId.SAVANNA, BiomeId.MEDITERRANEAN_SCRUB);
    static final Set<BiomeId> TROPICAL = EnumSet.of(BiomeId.JUNGLE, BiomeId.SPARSE_JUNGLE, BiomeId.MANGROVE_SWAMP, BiomeId.CLOUD_FOREST);
    static final Set<BiomeId> SPRUCE = EnumSet.of(BiomeId.TAIGA, BiomeId.SNOWY_TAIGA, BiomeId.GROVE, BiomeId.WINDSWEPT_FOREST,
            BiomeId.BOREAL_BOG, BiomeId.COLD_STEPPE, BiomeId.SNOWY_PLAINS, BiomeId.SNOWY_SLOPES, BiomeId.FROZEN_PEAKS,
            BiomeId.JAGGED_PEAKS, BiomeId.ALPINE_TUNDRA);
    /** Azonal or belt biomes: smaller patches are fine (rules: error below 8 cells; zonal biomes below 49). */
    static final Set<BiomeId> BELT = EnumSet.of(BiomeId.FLOODPLAIN_FOREST, BiomeId.SWAMP, BiomeId.MANGROVE_SWAMP, BiomeId.BOREAL_BOG,
            BiomeId.SALT_MARSH, BiomeId.MEADOW, BiomeId.GROVE, BiomeId.ALPINE_TUNDRA, BiomeId.CLOUD_FOREST, BiomeId.WINDSWEPT_HILLS,
            BiomeId.WINDSWEPT_FOREST, BiomeId.SNOWY_SLOPES);
    static final String[] HOW = {"map", "blend", "between"};

    public record Result(Map<String, Integer> counts, Map<String, String> examples, int samples) {}

    public static void main(String[] a) {
      for (String sd : (a.length > 0 ? a[0] : "42,12345,8675309,777").split(",")) {
        long seed = Long.parseLong(sd);
        int half = a.length > 1 ? Integer.parseInt(a[1]) : 6000, step = a.length > 2 ? Integer.parseInt(a[2]) : 16;
        int cx = a.length > 4 ? Integer.parseInt(a[3]) : 0, cz = a.length > 4 ? Integer.parseInt(a[4]) : 0;
        Result r = run(seed, cx - half, cz - half, cx + half, cz + half, step);
        System.out.println("== seed " + seed + " area " + (2 * half) + " step " + step + " samples " + r.samples);
        r.counts.forEach((k, n) -> System.out.println("  " + n + "  " + k + "  e.g. " + r.examples.get(k)));
        int hot = r.counts.entrySet().stream().filter(e -> !e.getKey().startsWith("stray")).mapToInt(Map.Entry::getValue).sum();
        int stray = r.counts.entrySet().stream().filter(e -> e.getKey().startsWith("stray")).mapToInt(Map.Entry::getValue).sum();
        hot -= r.counts.entrySet().stream().filter(e -> e.getKey().startsWith("islet")).mapToInt(Map.Entry::getValue).sum();
        System.out.println("  TOTAL neverTouch " + hot + " stray " + stray);
      }
    }

    public static Result run(long seed, int x0, int z0, int x1, int z1, int step) {
        ColumnSampler cs = new ColumnSampler(new RiverScan.Source(seed, null));
        int w = (x1 - x0) / step + 1, h = (z1 - z0) / step + 1;
        BiomeId[] b = new BiomeId[w * h];
        String[] cause = new String[w * h];
        int[] ys = new int[w * h];
        ColumnSampler.Column c = new ColumnSampler.Column();
        for (int j = 0; j < h; j++) for (int i = 0; i < w; i++) {
            cs.sample(x0 + i * step, z0 + j * step, c);
            int k = j * w + i;
            b[k] = c.biome;
            ys[k] = c.surfaceY;
            cause[k] = c.biome != c.mapBiome ? "refine" : HOW[c.how];
        }
        Map<String, Integer> cnt = new TreeMap<>();
        Map<String, String> ex = new HashMap<>();
        // Hot-dry touching spruce or snow (8 neighbours).
        for (int j = 1; j < h - 1; j++) for (int i = 1; i < w - 1; i++) {
            int k = j * w + i;
            if (!HOT_DRY.contains(b[k]) && !TROPICAL.contains(b[k])) continue;
            for (int dj = -1; dj <= 1; dj++) for (int di = -1; di <= 1; di++) {
                int o = k + dj * w + di;
                if (!SPRUCE.contains(b[o])) continue;
                String key = (HOT_DRY.contains(b[k]) ? "hotBySpruce:" : "tropicBySpruce:") + b[k] + "|" + b[o] + " (" + cause[k] + "/" + cause[o] + ")";
                cnt.merge(key, 1, Integer::sum);
                ex.putIfAbsent(key, at(x0 + i * step, z0 + j * step, ys[k]));
                dj = 2; di = 2;
            }
        }
        // Stray patches of land biomes.
        int[] comp = new int[w * h];
        Arrays.fill(comp, -1);
        int[] q = new int[w * h];
        int id = 0;
        for (int s = 0; s < w * h; s++) {
            if (comp[s] >= 0 || !Biomes.isLand(b[s])) continue;
            int head = 0, tail = 0;
            q[tail++] = s; comp[s] = id;
            boolean edge = false;
            int landNb = 0, waterNb = 0;
            Map<String, Integer> causes = new HashMap<>();
            while (head < tail) {
                int k = q[head++], i = k % w, j = k / w;
                causes.merge(cause[k], 1, Integer::sum);
                if (i == 0 || j == 0 || i == w - 1 || j == h - 1) edge = true;
                for (int dj = -1; dj <= 1; dj++) for (int di = -1; di <= 1; di++) { // 8-connected: dither specks on a diagonal edge are not patches
                    if (i + di < 0 || j + dj < 0 || i + di >= w || j + dj >= h) continue;
                    int o = k + dj * w + di;
                    if (comp[o] < 0 && b[o] == b[s]) { comp[o] = id; q[tail++] = o; }
                    else if (b[o] != b[s]) { if (Biomes.isLand(b[o])) landNb++; else waterNb++; }
                }
            }
            id++;
            long cells = (long) tail * step * step / 1024;
            if (edge || cells >= (BELT.contains(b[s]) ? 8 : 49)) continue;
            String main = causes.entrySet().stream().max(Map.Entry.comparingByValue()).get().getKey();
            // Mostly bordered by water, shore or peaks: a small island or a strip between river and shore, not a stray.
            String key = (waterNb > landNb ? "islet:" : "stray:") + b[s] + " (" + main + ")";
            cnt.merge(key, 1, Integer::sum);
            ex.putIfAbsent(key, at(x0 + (s % w) * step, z0 + (s / w) * step, ys[s]) + " size " + tail * step * step);
        }
        return new Result(cnt, ex, w * h);
    }

    static String at(int x, int z, int y) { return "(" + x + "," + z + ") y" + y; }
}
