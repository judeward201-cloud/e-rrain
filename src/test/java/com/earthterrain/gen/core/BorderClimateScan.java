package com.earthterrain.gen.core;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Diagnostic (G1.4.12, G1.5.5.33): how much neighbouring regions disagree on climate, biomes and dry plan rivers in the 320 blocks each side
 * of their border, the biome shares near borders and far from them, and the CPU time of a region. Args: seed,rx0,rz0,size ...
 * Run: gradlew runBiomeAudit -PauditMain=com.earthterrain.gen.core.BorderClimateScan --args="42,-2,-2,5"
 */
public final class BorderClimateScan {
    record Border(String name, float[] tsl, float[] rain, double biomes, int planCells, int dryDiffers, String worst) {}

    public static void main(String[] args) {
        for (String arg : args) {
            String[] p = arg.split(",");
            scan(Long.parseLong(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3]));
        }
    }

    static void scan(long seed, int x0, int z0, int size) {
        GenSettings s = GenSettings.DEFAULT;
        WorldNoise wn = new WorldNoise(seed, s);
        var os = (com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
        RegionMaps[] all = new RegionMaps[size * size];
        long t0 = os.getProcessCpuTime();
        java.util.concurrent.atomic.AtomicInteger next = new java.util.concurrent.atomic.AtomicInteger();
        Thread[] threads = new Thread[Integer.getInteger("scan.threads", 3)];
        for (int t = 0; t < threads.length; t++) (threads[t] = new Thread(() -> {
            for (int k; (k = next.getAndIncrement()) < all.length; ) all[k] = RegionPipeline.generate(wn, s, x0 + k % size, z0 + k / size);
        })).start();
        for (Thread t : threads) {
            try {
                t.join();
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        }
        double cpu = (os.getProcessCpuTime() - t0) / 1e6 / all.length;
        List<Border> borders = new ArrayList<>();
        for (int k = 0; k < all.length; k++) {
            if (k % size + 1 < size) borders.add(compare(all[k], all[k + 1], wn, true));
            if (k / size + 1 < size) borders.add(compare(all[k], all[k + size], wn, false));
        }
        float[] t = join(borders, true), r = join(borders, false);
        System.out.printf(Locale.ROOT, "seed %d: %d borders; CPU per region %.0f ms%n", seed, borders.size(), cpu);
        System.out.println("  " + RegionSeamTest.report("tsl", t) + "\n  " + RegionSeamTest.report("rain", r));
        System.out.printf(Locale.ROOT, "  borders with tsl differing over 0.02/0.05/0.1/0.2 somewhere: %d/%d/%d/%d; rain over 0.05/0.1/0.2: %d/%d/%d%n", over(borders, true, 0.02), over(borders, true, 0.05),
                over(borders, true, 0.1), over(borders, true, 0.2), over(borders, false, 0.05), over(borders, false, 0.1), over(borders, false, 0.2));
        System.out.printf(Locale.ROOT, "  biomes differ on %.2f%% of land cells at borders; plan river cells %d, dry in one region only %d%n", borders.stream().mapToDouble(Border::biomes).average().orElse(0) * 100,
                borders.stream().mapToInt(Border::planCells).sum(), borders.stream().mapToInt(Border::dryDiffers).sum());
        borders.sort((a, b) -> Float.compare(b.tsl[b.tsl.length - 1], a.tsl[a.tsl.length - 1]));
        for (Border b : borders.subList(0, Math.min(3, borders.size()))) System.out.println("  worst " + b.name + " " + b.worst);
        for (Border b : borders) if (b.dryDiffers > 0) System.out.println("  dry differs " + b.name + " " + b.dryDiffers + " cells");
        agreedRivers(all, size, x0, z0, wn);
        shares(all);
    }

    /** The same for the river network's water ({@link RiverNetwork#planFlow}), between regions whose neighbours are all here. */
    private static void agreedRivers(RegionMaps[] all, int size, int x0, int z0, WorldNoise wn) {
        RiverNetwork.Regions nb = (rx, rz) -> all[(rz - z0) * size + rx - x0];
        float[][] flow = new float[all.length][];
        Trunk[] trunk = new Trunk[all.length];
        for (int k = 0; k < all.length; k++) {
            if (k % size == 0 || k / size == 0 || k % size == size - 1 || k / size == size - 1) continue;
            flow[k] = RiverNetwork.planFlow(all[k], trunk[k] = Trunk.of(all[k], wn), nb);
        }
        int cells = 0, own = 0, agreed = 0, wide = 0;
        for (int k = 0; k < all.length; k++) for (int o : new int[]{k + 1, k + size}) {
            if (o >= all.length || flow[k] == null || flow[o] == null) continue;
            RegionMaps a = all[k], b = all[o];
            boolean[] dryA = trunk[k].dry(a), dryB = trunk[o].dry(b);
            for (int c : trunk[k].cells) {
                int i = a.globalI(c) - b.rx * b.inner + b.margin, j = a.globalJ(c) - b.rz * b.inner + b.margin;
                boolean x = o == k + 1;
                if (Math.abs((x ? i : j) - b.margin) > 320 / a.cellSize || (x ? j : i) < b.margin || (x ? j : i) >= b.margin + b.inner) continue;
                int q = j * b.n + i;
                float fa = flow[k][c], fb = flow[o][q];
                cells++;
                if (dryA[c] != dryB[q]) own++;
                if (fa >= Trunk.DRY_FLOW != fb >= Trunk.DRY_FLOW) agreed++;
                else if (fa >= Trunk.DRY_FLOW && Math.abs(Hydrology.riverWidth(fa) - Hydrology.riverWidth(fb)) > 8) wide++;
            }
        }
        System.out.printf(Locale.ROOT, "  plan river cells %d: dry in one region only by its own water %d, by the agreed water %d (%d more differ by over 8 blocks of width)%n", cells, own, agreed, wide);
    }

    static Border compare(RegionMaps a, RegionMaps b, WorldNoise wn, boolean alongX) {
        float[] t = RegionSeamTest.diffs(a, b, a.tsl, b.tsl, alongX), r = RegionSeamTest.diffs(a, b, a.rain, b.rain, alongX);
        Trunk ta = Trunk.of(a, wn);
        boolean[] dryA = ta.dry(a), dryB = Trunk.of(b, wn).dry(b);
        int band = 320 / a.cellSize, border = alongX ? b.rx * b.inner : b.rz * b.inner, lo = alongX ? a.rz * a.inner : a.rx * a.inner;
        int land = 0, biomes = 0, plan = 0, dry = 0;
        float most = -1;
        String worst = "";
        for (int along = lo; along < lo + a.inner; along++) for (int across = border - band; across < border + band; across++) {
            int gi = alongX ? across : along, gj = alongX ? along : across, ca = a.index(gi, gj), cb = b.index(gi, gj);
            float d = Math.abs(a.tsl[ca] - b.tsl[cb]);
            if (d > most) {
                most = d;
                worst = String.format(Locale.ROOT, "(%d,%d) tsl %.3f against %.3f, rain %.2f against %.2f", gi * a.cellSize, gj * a.cellSize, a.tsl[ca], b.tsl[cb], a.rain[ca], b.rain[cb]);
            }
            if (a.height[ca] > 0 && b.height[cb] > 0) { land++; if (a.biome[ca] != b.biome[cb]) biomes++; }
            if (ta.is(ca)) { plan++; if (dryA[ca] != dryB[cb]) dry++; }
        }
        return new Border(a.rx + "," + a.rz + (alongX ? " east" : " south"), t, r, land == 0 ? 0 : (double) biomes / land, plan, dry, worst);
    }

    private static float[] join(List<Border> bs, boolean tsl) {
        float[] out = new float[0];
        for (Border b : bs) {
            float[] f = tsl ? b.tsl : b.rain;
            int at = out.length;
            out = Arrays.copyOf(out, at + f.length);
            System.arraycopy(f, 0, out, at, f.length);
        }
        Arrays.sort(out);
        return out;
    }

    private static long over(List<Border> bs, boolean tsl, double limit) {
        return bs.stream().map(b -> tsl ? b.tsl : b.rain).filter(f -> f[f.length - 1] > limit).count();
    }

    /** Biome shares of the land, within 1000 blocks of a border and further in, and the mean climate there. */
    private static void shares(RegionMaps[] all) {
        int[][] count = new int[2][256];
        int[] land = new int[2];
        double[][] sum = new double[2][2];
        for (RegionMaps m : all) for (int c = 0; c < m.n * m.n; c++) {
            int i = c % m.n - m.margin, j = c / m.n - m.margin, e = Math.min(Math.min(i, j), Math.min(m.inner - 1 - i, m.inner - 1 - j));
            if (e < 0 || m.height[c] <= 0) continue;
            int w = e * m.cellSize < 1000 ? 0 : 1;
            count[w][m.biome[c] & 255]++;
            land[w]++;
            sum[w][0] += m.tsl[c];
            sum[w][1] += m.rain[c];
        }
        for (int w = 0; w < 2; w++) {
            StringBuilder b = new StringBuilder(String.format(Locale.ROOT, "  %s: tsl %.4f rain %.4f |", w == 0 ? "near borders" : "inside", sum[w][0] / land[w], sum[w][1] / land[w]));
            for (int k = 0; k < 256; k++) if (count[w][k] > 0) b.append(String.format(Locale.ROOT, " %s %.2f", BiomeId.byId((byte) k), 100.0 * count[w][k] / land[w]));
            System.out.println(b);
        }
    }
}
