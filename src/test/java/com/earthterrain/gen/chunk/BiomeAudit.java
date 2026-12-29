package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.BiomeId;
import com.earthterrain.gen.core.Biomes;
import java.util.*;

/**
 * Headless biome audit (G1.4): biome against climate, ground and water, and neighbours every 64 blocks, then the rules
 * of biome-rules.json ({@link BiomeRules}) every 32. Run: gradlew runBiomeAudit.
 */
public final class BiomeAudit {
    public static void main(String[] a) throws java.io.IOException {
        BiomeRules rules = BiomeRules.load();
        long[] seeds = a.length > 0 ? Arrays.stream(a).mapToLong(Long::parseLong).toArray() : new long[]{42, 12345, 8675309, 777};
        for (long seed : seeds) {
            ColumnSampler cs = new ColumnSampler(new RiverScan.Source(seed, null));
            Map<String, int[]> cnt = new TreeMap<>();
            Map<String, String> ex = new HashMap<>();
            Map<BiomeId, Integer> tot = new EnumMap<>(BiomeId.class);
            ColumnSampler.Column c = new ColumnSampler.Column();
            int step = 32, half = 12000, w = 2 * half / step + 1, at = 0;
            BiomeRules.Grid g = new BiomeRules.Grid(new BiomeId[w * w], new int[w * w], new boolean[w * w], w, -half, -half, step);
            for (int z = -half; z <= half; z += step) for (int x = -half; x <= half; x += step) {
                cs.sample(x, z, c);
                BiomeId b = c.biome;
                g.b()[at] = b;
                g.y()[at] = c.surfaceY;
                g.water()[at++] = b == BiomeId.RIVER || b == BiomeId.FROZEN_RIVER || b.isOcean() || c.waterTop != Integer.MIN_VALUE && c.waterTop > c.surfaceY;
                if ((x + half) % 64 != 0 || (z + half) % 64 != 0) continue;
                tot.merge(b, 1, Integer::sum);
                boolean wet = c.waterTop != Integer.MIN_VALUE && c.waterTop > c.surfaceY;
                List<String> bad = new ArrayList<>();
                int[] k = Biomes.climateClass(b);
                if (k != null && !Biomes.snowy(b) && b != BiomeId.ALPINE_TUNDRA && b != BiomeId.MEADOW) {
                    int tb = c.temp < 0.2 ? 0 : c.temp < 0.38 ? 1 : c.temp < 0.58 ? 2 : c.temp < 0.72 ? 3 : 4;
                    int rb = c.rain < 0.18 ? 0 : c.rain < 0.33 ? 1 : c.rain < 0.5 ? 2 : c.rain < 0.7 ? 3 : 4;
                    if (Math.abs(tb - k[0]) >= 2) bad.add("temp" + tb + ":" + b);
                    if (Math.abs(rb - k[1]) >= 3) bad.add("rain" + rb + ":" + b);
                }
                if (Biomes.snowy(b) && c.temp > 0.45 && c.surfaceY < 140) bad.add("warmSnow:" + b);
                if ((b == BiomeId.JUNGLE || b == BiomeId.DESERT || b == BiomeId.SAVANNA) && c.temp < 0.3) bad.add("coldHot:" + b);
                boolean oceanB = b.name().contains("OCEAN") || b == BiomeId.KELP_SHELF || b == BiomeId.CORAL_SHELF;
                if (oceanB && !wet) bad.add("dryOcean");
                if (!oceanB && b != BiomeId.RIVER && b != BiomeId.FROZEN_RIVER && wet && c.waterTop <= 62 && c.surfaceY < 50 && !c.river && !c.lake) bad.add("deepSeaLand:" + b);
                if ((b == BiomeId.BEACH) && c.surfaceY > 75) bad.add("highBeach");
                if ((b == BiomeId.FROZEN_PEAKS || b == BiomeId.JAGGED_PEAKS || b == BiomeId.STONY_PEAKS) && c.surfaceY < 110) bad.add("lowPeak:" + b);
                if (c.surfaceY > 200 && (k != null && !Biomes.snowy(b)) && b != BiomeId.ALPINE_TUNDRA) bad.add("highLowland:" + b);
                if ((b == BiomeId.RIVER || b == BiomeId.FROZEN_RIVER) && !c.river && !wet) bad.add("dryRiver");
                for (int dx = 0; dx < 2; dx++) {
                    BiomeId n = cs.biomeAt(x + (dx == 0 ? 16 : 0), z + (dx == 1 ? 16 : 0));
                    if (Biomes.incompatible(b, n)) bad.add("clash:" + b + "|" + n);
                    if ((Biomes.snowy(b) && (n == BiomeId.DESERT || n == BiomeId.JUNGLE || n == BiomeId.BADLANDS))) bad.add("snowBy:" + n);
                }
                for (String s : bad) { cnt.computeIfAbsent(s, q -> new int[1])[0]++; ex.putIfAbsent(s, "(" + x + "," + z + ") y" + c.surfaceY + String.format(" t%.2f r%.2f", c.temp, c.rain)); }
            }
            System.out.println("== seed " + seed + " samples " + tot.values().stream().mapToInt(i -> i).sum() + " biomes " + tot);
            cnt.forEach((s, n) -> System.out.println("  " + n[0] + "  " + s + "  e.g. " + ex.get(s)));
            System.out.println("  -- biome-rules.json, every " + step + " blocks (number = rule in How to check biomes)");
            rules.shareTable(g).forEach((s, v) -> System.out.printf(Locale.ROOT, "  share %s %.1f%% (target %.0f-%.0f)%n", s, v[0], v[1], v[2]));
            rules.check(g).forEach(q -> System.out.println("  " + q));
        }
    }
}
