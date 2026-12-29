package com.earthterrain.gen.chunk;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Time to fill chunks full of river bars (G5.2.9), with the bars and without, in turns: --args="seed regions-dir rounds region-x region-z [x,z ...]".
 * The chunks: 6 x 6 round each point, and 3 x 3 round the strongest bars of the region, 512 blocks apart. A chunk counts with its fastest round, so
 * other jobs disturb little.
 */
public final class BarCost {
    public static void main(String[] a) {
        long seed = Long.parseLong(a[0]);
        int rounds = Integer.parseInt(a[2]), rx = Integer.parseInt(a[3]) * 8192, rz = Integer.parseInt(a[4]) * 8192;
        HeadlessChunks hc = new HeadlessChunks(seed, Path.of(a[1]));
        List<int[]> at = new ArrayList<>();
        for (int i = 5; i < a.length; i++) {
            String[] p = a[i].split(",");
            for (int k = 0; k < 36; k++) at.add(new int[] {(Integer.parseInt(p[0]) >> 4) + k % 6 - 3, (Integer.parseInt(p[1]) >> 4) + k / 6 - 3});
        }
        int given = at.size();
        ColumnSampler cs = new ColumnSampler(hc.generator().manager());
        List<double[]> all = new ArrayList<>();
        for (int z = rz; z < rz + 8192; z += 512) for (int x = rx; x < rx + 8192; x += 512) {
            cs.prepareRivers(x, z, x + 511, z + 511);
            for (double[] v : cs.barValues()) if (v[5] >= x && v[5] < x + 512 && v[6] >= z && v[6] < z + 512) all.add(v);
        }
        all.sort(Comparator.comparingDouble(v -> -Math.max(Math.abs(v[0]), v[1])));
        List<double[]> places = new ArrayList<>();
        for (double[] v : all) {
            if (places.size() == 16 || Math.max(Math.abs(v[0]), v[1]) < 0.3) break;
            if (places.stream().anyMatch(o -> Math.hypot(o[5] - v[5], o[6] - v[6]) < 512)) continue;
            places.add(v);
            for (int k = 0; k < 9; k++) at.add(new int[] {((int) v[5] >> 4) + k % 3 - 1, ((int) v[6] >> 4) + k / 3 - 1});
        }
        double[][] best = new double[4][at.size()]; // fill with bars, without; biome stage with, without
        for (double[] b : best) Arrays.fill(b, 1e9);
        try {
            for (int r = 0; r <= rounds; r++) for (int off = 0; off < 2; off++) {
                RiverBars.ENABLED = off == 0;
                System.out.println("round " + r + (off == 0 ? "" : " without bars"));
                for (int i = 0; i < at.size(); i++) {
                    long t0 = System.nanoTime();
                    hc.fill(at.get(i)[0], at.get(i)[1]);
                    long t1 = System.nanoTime();
                    hc.biomes(at.get(i)[0], at.get(i)[1]);
                    long t2 = System.nanoTime();
                    if (r == 0) continue; // warming up
                    best[off][i] = Math.min(best[off][i], (t1 - t0) / 1e6);
                    best[2 + off][i] = Math.min(best[2 + off][i], (t2 - t1) / 1e6);
                }
            }
        } finally {
            RiverBars.ENABLED = true;
        }
        for (int part = 0; part < 2; part++) {
            int from = part == 0 ? 0 : given, to = part == 0 ? given : at.size();
            if (from == to) continue;
            System.out.printf(Locale.ROOT, "seed %d, %d chunks %s: fill %.2f ms, without bars %.2f; biomes %.2f, without %.2f%n", seed, to - from, part == 0 ? "at the points" : "at bars",
                    mean(best[0], from, to), mean(best[1], from, to), mean(best[2], from, to), mean(best[3], from, to));
        }
        System.exit(0); // Minecraft's threads would keep it alive
    }

    private static double mean(double[] v, int from, int to) {
        return Arrays.stream(v, from, to).average().orElse(0);
    }
}
