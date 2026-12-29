package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.BiomeId;
import com.earthterrain.gen.core.Biomes;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.IntStream;

/**
 * Biomes, ice and rock lips on and round the bars of wide rivers (G1.7.1.1 with G1.4.15 and G1.9.34), block for block with the biomes
 * a chunk stores: "seed rx0,rz0,rx1,rz1". Ice contacts: water blocks side by side of which only one freezes, with bars and without.
 * gradlew runBiomeAudit -PauditMain=com.earthterrain.gen.chunk.BarBiomeScan --args="42 -2,-2,1,1"
 */
public final class BarBiomeScan {
    private static final int T = 128;

    static boolean cold(BiomeId b) { return Biomes.snowy(b) || b == BiomeId.FROZEN_RIVER || b == BiomeId.FROZEN_OCEAN; }

    private static String kind(BiomeId b) {
        return b.isOcean() ? "sea" : b == BiomeId.RIVER ? "river" : b == BiomeId.FROZEN_RIVER ? "frozen river" : Biomes.shore(b) ? "shore" : cold(b) ? "snowy land" : "land";
    }

    /** Counts over the tile at x0, z0, and where each was first seen. */
    static Map<String, long[]> tile(RiverScan.Source src, int x0, int z0) {
        Map<String, long[]> n = new TreeMap<>();
        ColumnSampler cs = new ColumnSampler(src), stored = new ColumnSampler(src);
        ColumnSampler.Column c = new ColumnSampler.Column();
        cs.prepareRivers(x0, z0, x0 + T - 1, z0 + T - 1);
        stored.prepareRivers(x0, z0, x0 + T - 1, z0 + T - 1);
        BiomeId[] quart = new BiomeId[T / 4 * T / 4];
        for (int k = 0; k < quart.length; k++) quart[k] = stored.surfaceBiomeAt(x0 + k % (T / 4) * 4 + 2, z0 + k / (T / 4) * 4 + 2);
        int[] ice = new int[T * T]; // 0 no river or lake water, 1 open, 2 freezes
        boolean[] lip = new boolean[T * T], bar = new boolean[T * T];
        for (int k = 0; k < T * T; k++) {
            int x = x0 + k % T, z = z0 + k / T;
            cs.sample(x, z, c);
            boolean wet = c.waterTop > c.surfaceY;
            BiomeId q = quart[(k / T / 4) * (T / 4) + k % T / 4];
            if (wet && (c.river || c.lake)) {
                ice[k] = cold(q) ? 2 : 1;
                if (cold(q) != cold(c.biome)) add(n, "water, freezes otherwise than its own column", x, z);
            }
            lip[k] = c.lip > 0 || c.roofLo != Integer.MIN_VALUE;
            bar[k] = c.bar;
            if (wet && lip[k]) add(n, "lip over water", x, z);
            if (!c.bar) continue;
            String s = wet ? "shoal, " : "dry bar, ";
            add(n, s + "column " + kind(c.biome), x, z);
            if (!wet) add(n, s + "stored " + kind(q), x, z);
            if (lip[k]) add(n, s + "under or in a lip", x, z);
        }
        for (int k = 0; k < T * T; k++) for (int o : new int[] {k % T < T - 1 ? k + 1 : -1, k + T < T * T ? k + T : -1}) {
            if (o < 0) continue;
            if (ice[k] > 0 && ice[o] > 0) add(n, ice[k] == ice[o] ? "water pairs alike" : "ice contacts", x0 + k % T, z0 + k / T);
            if (bar[k] != bar[o] && (lip[k] || lip[o])) add(n, "lip beside a bar", x0 + k % T, z0 + k / T);
        }
        return n;
    }

    private static void add(Map<String, long[]> n, String s, int x, int z) { n.computeIfAbsent(s, t -> new long[] {0, x, z})[0]++; }

    public static void main(String[] a) {
        long seed = Long.parseLong(a[0]);
        int[] r = Arrays.stream(a[1].split(",")).mapToInt(Integer::parseInt).toArray();
        RiverScan.Source src = new RiverScan.Source(seed, Path.of("build/scan-regions-" + seed));
        int rb = src.settings().regionSize(), w = (r[2] - r[0] + 1) * rb / T, h = (r[3] - r[1] + 1) * rb / T;
        int[] tiles = IntStream.range(0, w * h).parallel().filter(q -> {
            int x0 = r[0] * rb + q % w * T, z0 = r[1] * rb + q / w * T;
            ColumnSampler cs = new ColumnSampler(src);
            cs.prepareRivers(x0, z0, x0 + T - 1, z0 + T - 1);
            return cs.barValues().stream().anyMatch(v -> v[5] >= x0 && v[5] < x0 + T && v[6] >= z0 && v[6] < z0 + T && (Math.abs(v[0]) > 0.4 || v[1] > 0.4));
        }).toArray();
        System.out.println("== seed " + seed + ": " + tiles.length + " tiles of " + T + " with bars");
        for (boolean on : new boolean[] {true, false}) {
            RiverBars.ENABLED = on;
            Map<String, long[]> sum = new TreeMap<>();
            Arrays.stream(tiles).parallel().mapToObj(q -> tile(src, r[0] * rb + q % w * T, r[1] * rb + q / w * T)).forEach(m -> {
                synchronized (sum) { m.forEach((s, v) -> { long[] t = sum.computeIfAbsent(s, u -> new long[] {0, v[1], v[2]}); t[0] += v[0]; }); }
            });
            System.out.println(on ? " with bars" : " without");
            sum.forEach((s, v) -> System.out.println("  " + s + ": " + v[0] + "  (" + v[1] + "," + v[2] + ")"));
        }
    }
}
