package com.earthterrain.gen.core;

import java.util.Arrays;
import java.util.Locale;

/**
 * Diagnostic (G1.5.5.36): how well neighbouring regions agree on rivers and ground at their borders.
 * Args: reach coarse|fine seed,rx0,rz0,size ... ({@link RegionPipeline#REACH}; 768 is without the wider grid).
 */
public final class InflowScan {
    public static void main(String[] args) {
        RegionPipeline.REACH = Integer.parseInt(args[0]);
        RegionPipeline.COARSE_RING = !args[1].equals("fine");
        if (args[2].equals("time")) {
            time(args);
            return;
        }
        if (args[2].equals("change")) {
            change(Integer.parseInt(args[0]));
            return;
        }
        for (int k = 2; k < args.length; k++) {
            String[] p = args[k].split(",");
            scan(Long.parseLong(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3]));
        }
    }

    /**
     * CPU ms per region of each reach (args from the fourth on; "f" behind it: fine ring), turn by turn in one process, the tiles they share already made.
     * Run with {@code -Dearth_terrain.helpers=0}: only this thread is measured.
     */
    private static void time(String[] args) {
        var cpu = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
        int kinds = args.length - 3, reps = 5;
        double[] sum = new double[kinds], mb = new double[kinds];
        java.util.List<java.util.Map<String, Double>> stages = new java.util.ArrayList<>();
        for (int v = 0; v < kinds; v++) stages.add(new java.util.TreeMap<>());
        for (long seed : new long[]{42, 777, 8675309}) {
            WorldNoise wn = new WorldNoise(seed, GenSettings.DEFAULT);
            for (int r = 0; r < 4; r++) {
                double[][] ms = new double[kinds][reps];
                for (int rep = -1; rep < reps; rep++) for (int v = 0; v < kinds; v++) {
                    String a = args[v + 3];
                    RegionPipeline.COARSE_RING = !a.endsWith("f");
                    RegionPipeline.REACH = Integer.parseInt(a.replace("f", ""));
                    long t = cpu.getCurrentThreadCpuTime();
                    long bytes = cpu.getCurrentThreadAllocatedBytes();
                    RegionMaps m = RegionPipeline.generate(wn, GenSettings.DEFAULT, r % 2, r / 2);
                    if (rep < 0) continue;
                    ms[v][rep] = (cpu.getCurrentThreadCpuTime() - t) / 1e6;
                    mb[v] += (cpu.getCurrentThreadAllocatedBytes() - bytes) / 1048576.0 / (12 * reps);
                    for (var e : m.stageMs.entrySet()) stages.get(v).merge(e.getKey(), e.getValue() / (12.0 * reps), Double::sum);
                }
                for (int v = 0; v < kinds; v++) {
                    Arrays.sort(ms[v]);
                    sum[v] += ms[v][reps / 2] / 12;
                }
            }
        }
        for (int v = 0; v < kinds; v++) {
            System.out.printf(Locale.ROOT, "reach %-6s %.0f ms CPU (%+.1f%%), %.0f MB made, wall by stage", args[v + 3], sum[v], (sum[v] / sum[0] - 1) * 100, mb[v]);
            stages.get(v).forEach((k, x) -> System.out.printf(Locale.ROOT, " %s %.0f", k, x));
            System.out.println();
        }
    }

    /** What this reach changes in a region's own cells against 768, 25 regions per seed. */
    private static void change(int reach) {
        for (long seed : new long[]{42, 777, 8675309}) {
            WorldNoise wn = new WorldNoise(seed, GenSettings.DEFAULT);
            RegionMaps[][] all = new RegionMaps[2][25];
            for (int v = 0; v < 2; v++) {
                RegionPipeline.REACH = v == 0 ? 768 : reach;
                RegionMaps[] to = all[v];
                java.util.stream.IntStream.range(0, 25).parallel().forEach(k -> to[k] = RegionPipeline.generate(wn, GenSettings.DEFAULT, k % 5 - 2, k / 5 - 2));
            }
            for (int far = 0; far < 2; far++) {
                int land = 0, one = 0, five = 0, fifteen = 0, river = 0, moved = 0, lake = 0, biome = 0;
                for (int k = 0; k < 25; k++) {
                    RegionMaps a = all[0][k], b = all[1][k];
                    for (int j = 0; j < a.inner; j++) for (int i = 0; i < a.inner; i++) {
                        int edge = Math.min(Math.min(i, j), Math.min(a.inner - 1 - i, a.inner - 1 - j)), c = (j + a.margin) * a.n + i + a.margin;
                        if ((edge >= 24) != (far == 1) || a.height[c] <= 0 && b.height[c] <= 0) continue;
                        land++;
                        double e = Math.abs(a.height[c] - b.height[c]);
                        if (e > 1) one++;
                        if (e > 5) five++;
                        if (e > 15) fifteen++;
                        if (a.river[c] != 0) river++;
                        if (a.river[c] != 0 != (b.river[c] != 0)) moved++;
                        if (a.isLake(c) != b.isLake(c)) lake++;
                        if (a.biome[c] != b.biome[c]) biome++;
                    }
                }
                System.out.printf(Locale.ROOT, "seed %d, %s 768 blocks of a border: %d land cells, height differs over 1: %.2f%%, over 5: %.2f%%, over 15: %.2f%%; river cells %d, changed %d; lake changed %.2f%%; biome changed %.2f%%%n",
                        seed, far == 1 ? "beyond" : "within", land, 100.0 * one / land, 100.0 * five / land, 100.0 * fifteen / land, river, moved, 100.0 * lake / land, 100.0 * biome / land);
            }
        }
    }

    static void scan(long seed, int x0, int z0, int size) {
        WorldNoise wn = new WorldNoise(seed, GenSettings.DEFAULT);
        RegionMaps[] all = new RegionMaps[size * size];
        java.util.stream.IntStream.range(0, all.length).parallel().forEach(k -> all[k] = RegionPipeline.generate(wn, GenSettings.DEFAULT, x0 + k % size, z0 + k / size));
        System.out.printf(Locale.ROOT, "seed %d, reach %d, ring %s%n", seed, RegionPipeline.REACH, RegionPipeline.COARSE_RING ? "coarse" : "fine");
        borders(all, size, wn);
        if (seed == 42 && x0 <= 0 && z0 <= 0) spot(all[-z0 * size - x0], all[-z0 * size - x0 + 1]);
    }

    /** The river of the task, seed 42 (8198,8036): along the border, ground and flow in both regions. */
    private static void spot(RegionMaps a, RegionMaps b) {
        for (int gi = 254; gi <= 257; gi++) {
            StringBuilder l = new StringBuilder("  x " + gi * 32 + ", z 7872..8192:");
            for (int gj = 246; gj <= 256; gj++) {
                int p = a.index(gi, gj), q = b.index(gi, gj);
                l.append(String.format(Locale.ROOT, " %.0f/%.0f(%.0f/%.0f)", a.height[p], b.height[q], a.flow[p], b.flow[q]));
            }
            System.out.println(l);
        }
    }

    /** In the 10 cells each side of a border: rivers one region has and the other hasn't, and the difference in height. */
    private static void borders(RegionMaps[] all, int size, WorldNoise wn) {
        int rivers = 0, differ = 0, step5 = 0, step15 = 0, count = 0;
        float[] dh = new float[all.length * 2 * 20 * 256];
        java.util.List<String> worst = new java.util.ArrayList<>();
        for (int k = 0; k < all.length; k++) for (int side = 0; side < 2; side++) {
            if (side == 0 ? k % size + 1 >= size : k / size + 1 >= size) continue;
            RegionMaps a = all[k], b = all[side == 0 ? k + 1 : k + size];
            Trunk trunk = Trunk.of(a, wn);
            double top = 0;
            String at = "";
            for (int v = 0; v < a.inner; v++) for (int u = -10; u < 10; u++) {
                int ai = a.margin + (side == 0 ? a.inner + u : v), aj = a.margin + (side == 0 ? v : a.inner + u);
                int bi = b.margin + (side == 0 ? u : v), bj = b.margin + (side == 0 ? v : u);
                int ca = aj * a.n + ai, cb = bj * b.n + bi;
                if (a.height[ca] <= 0 && b.height[cb] <= 0) continue;
                double e = Math.abs(a.height[ca] - b.height[cb]);
                dh[count++] = (float) e;
                double hi = Math.max(a.flow[ca], b.flow[cb]), lo = Math.min(a.flow[ca], b.flow[cb]);
                if (hi < 100 || trunk.is(ca)) continue;
                rivers++;
                if (lo < hi / 2) differ++;
                if (e > 5) step5++;
                if (e > 15) step15++;
                if (e > top) { top = e; at = String.format(Locale.ROOT, "%5.1f at (%d,%d) heights %.0f %.0f flows %.0f %.0f", e, a.globalI(ca) * 32, a.globalJ(ca) * 32, a.height[ca], b.height[cb], a.flow[ca], b.flow[cb]); }
            }
            if (top > 5) worst.add(at);
        }
        dh = Arrays.copyOf(dh, count);
        Arrays.sort(dh);
        System.out.printf(Locale.ROOT, "  river cells at borders (flow 100+, not plan) %d: flow differs over 2x %d, height over 5 %d, over 15 %d%n", rivers, differ, step5, step15);
        System.out.printf(Locale.ROOT, "  height difference of all %d cells: median %.2f q90 %.2f q99 %.2f q99.9 %.1f max %.1f%n", count, dh[count / 2], dh[count * 9 / 10], dh[(int) (count * 0.99)], dh[(int) (count * 0.999)], dh[count - 1]);
        worst.sort(java.util.Comparator.reverseOrder());
        for (String w : worst.subList(0, Math.min(8, worst.size()))) System.out.println("    " + w);
    }
}
