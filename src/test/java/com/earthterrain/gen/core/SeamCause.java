package com.earthterrain.gen.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.IntStream;

/**
 * Diagnostic (G1.9.12): why neighbouring regions disagree on the eroded height in the blend band.
 * Args: seed regions (3 = regions 0..2 both ways) [margin=768] [rivers=1] [ice=1] [passes=4]. Rivers and ice are factors on the
 * settings; a larger margin shows what the cut at the region's edge does. Prints a line per border and what the cells that differ share.
 */
public final class SeamCause {
    /** Heights after the start and after each erosion pass; flow and receivers of the last drainage. */
    record Run(RegionMaps m, float[][] steps, float[] flow, int[] receiver) {}

    static Run run(WorldNoise wn, GenSettings s, int rx, int rz, int margin) {
        RegionMaps m = new RegionMaps(rx, rz, s.cellsPerRegion(), margin / s.cellSize(), s.cellSize());
        Terrain.base(m, s, wn);
        RockField rf = new RockField(wn);
        double[] rocks = RockField.columns(m, rf);
        RockField.wear(m, rf, rocks);
        double ext = (double) m.n * m.cellSize;
        ContinentalPlan.carve(ContinentalPlan.segmentsNear(wn::plan, m.originX, m.originZ, m.originX + ext, m.originZ + ext),
                m.height, m.n, m.originX, m.originZ, m.cellSize, rf, rocks);
        Trunk trunk = Trunk.of(m, wn, rf, rocks);
        Volcanoes.Wear wear = wn.volcanoes.wear(m);
        int sinks = wear == null || wear.sunk() == null ? 0 : s.erosionPasses() - 1;
        if (sinks > 0) for (int c = 0; c < wear.sunk().length; c++) m.height[c] += wear.sunk()[c];
        float[][] steps = new float[s.erosionPasses() + 1][];
        steps[0] = m.height.clone();
        for (int p = 0; p < s.erosionPasses(); p++) {
            if (sinks > 0 && p > 0) for (int c = 0; c < wear.sunk().length; c++) m.height[c] -= wear.sunk()[c] / sinks;
            Erosion.pass(m, s, wn, trunk, rf, rocks, wear);
            steps[p + 1] = m.height.clone();
        }
        Drainage d = Drainage.compute(m.height, m.n, trunk);
        return new Run(m, steps, d.flow(m.height, m.rain, m.cellSize), d.receiver);
    }

    private static float q(float[] v, double p) {
        float[] s = v.clone();
        Arrays.sort(s);
        return s.length == 0 ? 0 : s[(int) Math.min(s.length - 1, p * s.length)];
    }

    private static float[] pick(float[] v, java.util.function.IntPredicate keep) {
        float[] out = new float[v.length];
        int k = 0;
        for (int i = 0; i < v.length; i++) if (keep.test(i)) out[k++] = v[i];
        return Arrays.copyOf(out, k);
    }

    public static void main(String[] a) {
        Map<String, Double> o = new HashMap<>(Map.of("margin", 768.0, "rivers", 1.0, "ice", 1.0, "passes", 4.0));
        for (int i = 2; i < a.length; i++) o.put(a[i].split("=")[0], Double.parseDouble(a[i].split("=")[1]));
        long seed = Long.parseLong(a[0]);
        int k = Integer.parseInt(a[1]), margin = o.get("margin").intValue();
        GenSettings def = GenSettings.DEFAULT;
        Map<String, Double> set = def.toMap();
        set.put("riverCarving", def.riverCarving() * o.get("rivers"));
        set.put("glacierCarving", def.glacierCarving() * o.get("ice"));
        set.put("erosionPasses", o.get("passes"));
        GenSettings s = GenSettings.fromMap(set);
        WorldNoise wn = new WorldNoise(seed, s);
        Run[] runs = new Run[k * k];
        IntStream.range(0, k * k).parallel().forEach(i -> runs[i] = run(wn, s, i % k, i / k, margin));
        System.out.printf(Locale.ROOT, "SEAM seed %d %s%n", seed, new java.util.TreeMap<>(o));
        List<float[]> all = new ArrayList<>(); // per land cell: |dh|, slope before erosion, flow ratio, cold, other receiver, blocks to the nearer grid edge, flow
        for (int i = 0; i < k * k; i++) for (int dir = 0; dir < 2; dir++) {
            int x = i % k, z = i / k;
            if (dir == 0 && x + 1 >= k || dir == 1 && z + 1 >= k) continue;
            List<float[]> cells = border(runs[i], runs[dir == 0 ? i + 1 : i + k], dir == 0);
            all.addAll(cells);
            int ps = s.erosionPasses();
            StringBuilder b = new StringBuilder();
            for (int p = 0; p <= ps; p++) {
                int f = 7 + p;
                b.append(String.format(Locale.ROOT, " %.1f", q(col(cells, f), 0.99)));
            }
            float[] h = col(cells, 0);
            System.out.printf(Locale.ROOT, "  %d,%d %-5s land %5d slope %.3f median %.2f q90 %.1f q99 %.1f max %.0f | q99 per pass%s%n",
                    x, z, dir == 0 ? "east" : "south", cells.size(), mean(col(cells, 1)), q(h, 0.5), q(h, 0.9), q(h, 0.99), q(h, 1), b);
        }
        float[] h = col(all, 0), sl = col(all, 1), fr = col(all, 2), cold = col(all, 3), rec = col(all, 4), edge = col(all, 5);
        System.out.printf(Locale.ROOT, "  ALL land %d median %.2f q90 %.1f q99 %.1f max %.0f%n", h.length, q(h, 0.5), q(h, 0.9), q(h, 0.99), q(h, 1));
        double[] cut = {0, 0.1, 0.2, 0.4, 0.7, 99};
        for (int b = 0; b < 5; b++) { int bb = b; group("slope before erosion " + cut[b] + "-" + cut[b + 1], h, i -> sl[i] >= cut[bb] && sl[i] < cut[bb + 1]); }
        group("same flow (within 5%), same receiver", h, i -> fr[i] < 1.05 && rec[i] == 0);
        group("same flow, other receiver", h, i -> fr[i] < 1.05 && rec[i] == 1);
        group("flow differs 5-100%", h, i -> fr[i] >= 1.05 && fr[i] < 2);
        group("flow differs over 2 times", h, i -> fr[i] >= 2);
        group("ice (temp < 0.32)", h, i -> cold[i] == 1);
        group("no ice", h, i -> cold[i] == 0);
        for (int e = 448; e < 768; e += 64) { int ee = e; group("blocks to the nearer grid edge " + e, h, i -> edge[i] >= ee + margin - 768 && edge[i] < ee + 64 + margin - 768); }
    }

    private static void group(String name, float[] h, java.util.function.IntPredicate keep) {
        float[] g = pick(h, keep), big = pick(g, i -> g[i] > 15);
        System.out.printf(Locale.ROOT, "    %-42s %6d cells, over 15: %5d, median %.2f q90 %.1f q99 %.1f%n", name, g.length, big.length, q(g, 0.5), q(g, 0.9), q(g, 0.99));
    }

    private static double mean(float[] v) {
        double t = 0;
        for (float f : v) t += f;
        return t / Math.max(1, v.length);
    }

    private static float[] col(List<float[]> r, int f) {
        float[] v = new float[r.size()];
        for (int i = 0; i < v.length; i++) v[i] = r.get(i)[f];
        return v;
    }

    private static List<float[]> border(Run a, Run b, boolean alongX) {
        RegionMaps ma = a.m, mb = b.m;
        int in = ma.inner, cs = ma.cellSize, band = 320 / cs, border = (alongX ? mb.rx : mb.rz) * in, lo = (alongX ? ma.rz : ma.rx) * in;
        List<float[]> out = new ArrayList<>();
        for (int al = lo; al < lo + in; al++) for (int ac = border - band; ac < border + band; ac++) {
            int gi = alongX ? ac : al, gj = alongX ? al : ac, p = ma.index(gi, gj), r = mb.index(gi, gj), n = ma.n;
            if (ma.height[p] <= 0 && mb.height[r] <= 0) continue;
            float[] h0 = a.steps[0];
            float[] c = new float[7 + a.steps.length];
            c[0] = Math.abs(ma.height[p] - mb.height[r]);
            c[1] = (float) (Math.hypot(h0[p + 1] - h0[p - 1], h0[p + n] - h0[p - n]) / (2 * cs));
            float fa = a.flow[p] + 1e-3f, fb = b.flow[r] + 1e-3f;
            c[2] = Math.max(fa, fb) / Math.min(fa, fb);
            c[3] = ma.temp[p] < 0.32 || mb.temp[r] < 0.32 ? 1 : 0;
            int ra = a.receiver[p], rb = b.receiver[r];
            c[4] = ra < 0 != rb < 0 || ra >= 0 && ra - p != rb - r ? 1 : 0;
            c[5] = (ma.margin - Math.max(ac - border, border - 1 - ac) - 1) * cs;
            c[6] = Math.max(fa, fb);
            for (int q = 0; q < a.steps.length; q++) c[7 + q] = Math.abs(a.steps[q][p] - b.steps[q][r]);
            out.add(c);
        }
        return out;
    }
}
