package com.earthterrain.gen.core;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * G1.5.3, spec "Testing": adjacent regions agree within the overlap, and big rivers cross region borders at the
 * points fixed by the continental plan. Compares the maps of two neighbouring regions cell by cell where they overlap
 * the blend band (320 blocks each side of the square border), which is the only part the chunk sampler mixes.
 */
@Tag("slow")
class RegionSeamTest {
    static final long SEED = 8675309L;
    static final WorldNoise WN = new WorldNoise(SEED, GenSettings.DEFAULT);

    static RegionMaps gen(int rx, int rz) {
        return RegionPipeline.generate(WN, GenSettings.DEFAULT, rx, rz);
    }

    /** Sorted absolute differences of a field between two regions over global cells in the blend band. */
    static float[] diffs(RegionMaps a, RegionMaps b, float[] fa, float[] fb, boolean alongX) {
        int cs = a.cellSize, band = 320 / cs;
        int border = alongX ? b.rx * b.inner : b.rz * b.inner;
        int lo = Math.max(alongX ? a.rz * a.inner : a.rx * a.inner, alongX ? b.rz * b.inner : b.rx * b.inner);
        int hi = lo + a.inner;
        float[] d = new float[2 * band * a.inner];
        int k = 0;
        for (int along = lo; along < hi; along++) {
            for (int across = border - band; across < border + band; across++) {
                int gi = alongX ? across : along, gj = alongX ? along : across;
                d[k++] = Math.abs(fa[a.index(gi, gj)] - fb[b.index(gi, gj)]);
            }
        }
        Arrays.sort(d, 0, k);
        return Arrays.copyOf(d, k);
    }

    static float q(float[] s, double p) {
        return s[(int) Math.min(s.length - 1, Math.floor(p * s.length))];
    }

    static String report(String name, float[] s) {
        return String.format("%s: median %.3f q90 %.3f q99 %.3f max %.3f", name, q(s, 0.5), q(s, 0.9), q(s, 0.99), s[s.length - 1]);
    }

    @Test
    void neighboursAgreeInTheBlendBand() {
        RegionMaps a = gen(0, 0), east = gen(1, 0), south = gen(0, 1);
        StringBuilder msg = new StringBuilder();
        boolean ok = true;
        for (Object[] pair : new Object[][]{{east, true, "east"}, {south, false, "south"}}) {
            RegionMaps b = (RegionMaps) pair[0];
            boolean x = (Boolean) pair[1];
            float[] pre = diffs(a, b, a.preHeight, b.preHeight, x), h = diffs(a, b, a.height, b.height, x);
            float[] t = diffs(a, b, a.temp, b.temp, x), r = diffs(a, b, a.rain, b.rain, x);
            // Seed 8675309, 2026-12-09: preHeight identical; eroded height median 0.2-0.8, q99 11-15 blocks. Climate runs
            // on a grid reaching 3000 blocks past each region (G1.5.3.1): temp q99 0.06-0.07 (was 0.11-0.29), rain q90
            // 0.12-0.24 (was 0.24-0.88); rain q99 up to ~0.65 is the full-resolution windward term on eroded slopes.
            if (pre[pre.length - 1] != 0) ok = false;
            // G1.9.1 long ranges (2026-12-13): south q99 29.9-30.5. Why (G1.9.12, SeamCause, gen 47: median 0.00, south q99 26.4): a
            // region doesn't see rain and ice from beyond its 768-block margin, so valleys whose basin reaches over the edge are cut
            // less than in the neighbour. Steep, icy ranges cut deepest. Since G1.5.5.36 regions are
            // eroded on a grid that reaches 1536 blocks past them, roughly in the outer half: q99 0.2 east, 6.1 south (limit was 40).
            if (q(h, 0.5) > 2 || q(h, 0.99) > 12) ok = false;
            if (q(t, 0.99) > 0.12 || q(r, 0.9) > 0.35) ok = false;
            msg.append(pair[2]).append('\n').append(report(" preHeight", pre)).append('\n').append(report(" height", h))
                    .append('\n').append(report(" temp", t)).append('\n').append(report(" rain", r)).append('\n');
        }
        System.out.print(msg);
        assertTrue(ok, msg.toString());
    }

    /** Segments of plan rivers whose path crosses the square border x = border between z0 and z1 (land side). */
    static java.util.List<ContinentalPlan.Segment> crossing(int border, double z0, double z1) {
        java.util.List<ContinentalPlan.Segment> out = new java.util.ArrayList<>();
        for (ContinentalPlan.Segment sg : ContinentalPlan.segmentsNear(WN::plan, border - 320, z0, border + 320, z1)) {
            double[] p = sg.path();
            for (int k = 0; k < ContinentalPlan.PIECES; k++) {
                double x = p[2 * k], z = p[2 * k + 1];
                if (z >= z0 && z < z1 && (p[2 * k + 2] - border) * (x - border) <= 0 && sg.ha() > 5) { out.add(sg); break; }
            }
        }
        return out;
    }

    @Test
    void planRiversCrossAtTheSamePlace() {
        GenSettings gs = GenSettings.DEFAULT;
        int cs = gs.cellSize(), inner = gs.cellsPerRegion();
        // Find a region border a plan river crosses (from the plan alone, cheap), then build only those two regions.
        int rxB = 0, rzB = 0;
        search:
        for (int rz = 0; rz < 6; rz++) for (int rx = 1; rx < 6; rx++) {
            if (!crossing(rx * inner * cs, rz * (double) inner * cs, (rz + 1) * (double) inner * cs).isEmpty()) { rxB = rx; rzB = rz; break search; }
        }
        assertTrue(rxB > 0, "no plan river crosses any border searched");
        RegionMaps a = gen(rxB - 1, rzB), b = gen(rxB, rzB);
        int border = b.rx * b.inner * cs;
        double z0 = b.rz * (double) inner * cs, z1 = z0 + (double) inner * cs;
        java.util.List<ContinentalPlan.Segment> segs = crossing(border, z0, z1);
        java.util.List<Float> dAB = new java.util.ArrayList<>(), above = new java.util.ArrayList<>();
        int crossings = 0;
        for (ContinentalPlan.Segment sg : segs) {
            double[] p = sg.path();
            for (int k = 0; k < ContinentalPlan.PIECES; k++) {
                double x = p[2 * k], z = p[2 * k + 1];
                if (Math.abs(x - border) > 320 || z < z0 || z >= z1) continue;
                int gi = (int) Math.floor(x / cs), gj = (int) Math.floor(z / cs);
                float ha = a.height[a.index(gi, gj)], hb = b.height[b.index(gi, gj)];
                if (ha <= 0 && hb <= 0) continue;
                int kc = k / ContinentalPlan.CARVE_STEP;
                double t = (k % ContinentalPlan.CARVE_STEP) / (double) ContinentalPlan.CARVE_STEP;
                double floor = Math.max(0, sg.carveLevel()[kc] + (sg.carveLevel()[kc + 1] - sg.carveLevel()[kc]) * t) + 2;
                dAB.add(Math.abs(ha - hb));
                above.add((float) (Math.max(ha, hb) - floor));
            }
            crossings++;
        }
        float[] d = new float[dAB.size()], u = new float[above.size()];
        for (int i = 0; i < d.length; i++) { d[i] = dAB.get(i); u[i] = above.get(i); }
        Arrays.sort(d);
        Arrays.sort(u);
        String msg = crossings + " plan rivers cross x=" + border + ", " + d.length + " path points in the band\n"
                + report(" |height A - B| on the river", d) + "\n" + report(" height above the carved floor", u);
        System.out.println(msg);
        assertTrue(crossings > 0 && d.length > 0, "no plan river crosses this border\n" + msg);
        // Both regions carve the same valley floor where a big river crosses (measured: <= 0.4 above, A-B q90 3.1).
        assertTrue(u[u.length - 1] < 2, "a region didn't carve the plan valley at the border\n" + msg);
        assertTrue(q(d, 0.9) < 6, "regions disagree on the river's height at the border\n" + msg);
    }
}
