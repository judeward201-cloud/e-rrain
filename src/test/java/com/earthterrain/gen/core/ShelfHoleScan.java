package com.earthterrain.gen.core;

import java.util.List;

/**
 * Holes the shelf leaves (G1.9.39): sea floor it would have raised by 20+ blocks if there were no troughs ({@link Shelf#troughs}), for several
 * values of {@link Shelf#INLAND} (0: as before G1.9.39), on finished regions (49 x 49 km). "Fjord": a fjord of the plan within 700 blocks.
 * gradlew runBiomeAudit -PauditMain=com.earthterrain.gen.core.ShelfHoleScan --args="42 777"; "seed@rx,rz" does one region.
 */
public final class ShelfHoleScan {
    static final int[] RULES = {0, 2, 3, 4, 5, 6};

    public static void main(String[] a) {
        Shelf.NOTCHES = !Boolean.getBoolean("oldNotches"); // -DoldNotches=true: before G1.9.42
        for (String spec : a) {
            String[] p = spec.split("@");
            long seed = Long.parseLong(p[0]);
            GenSettings s = GenSettings.DEFAULT;
            WorldNoise wn = new WorldNoise(seed, s);
            int[] sum = new int[70];
            StringBuilder worst = new StringBuilder();
            if (p.length > 1) region(wn, s, Integer.parseInt(p[1].split(",")[0]), Integer.parseInt(p[1].split(",")[1]), sum, worst);
            else for (int rz = -3; rz <= 2; rz++) for (int rx = -3; rx <= 2; rx++) region(wn, s, rx, rz, sum, worst);
            System.out.printf("seed %d: sunk land cells by distance (cells) from the old sea, away from fjords 1: %d 2: %d 3: %d 4: %d 5: %d 6+: %d; at fjords 1: %d 2: %d 3: %d 4: %d 5: %d 6+: %d%n", seed,
                    sum[1], sum[2], sum[3], sum[4], sum[5], sum[6], sum[11], sum[12], sum[13], sum[14], sum[15], sum[16]);
            for (int r = 0; r < RULES.length; r++) System.out.printf("  inland %d: trough cells away %d, at fjords %d; floor left 20+ lower away %d, at fjords %d; 60+ lower away %d, at fjords %d%n",
                    RULES[r], sum[20 + r * 6], sum[21 + r * 6], sum[22 + r * 6], sum[23 + r * 6], sum[24 + r * 6], sum[25 + r * 6]);
            System.out.printf("  notches (sea cells beside land 20+ / 40+ / 60+ below the sea floor 3 cells round), away from fjords: inland 0: %d / %d / %d, inland %d: %d / %d / %d; sea cells beside land %d%n",
                    sum[62], sum[63], sum[64], RULES[1], sum[66], sum[67], sum[68], sum[61]);
            System.out.print(worst);
        }
    }

    private static void region(WorldNoise wn, GenSettings s, int rx, int rz, int[] sum, StringBuilder worst) {
        RegionMaps m = RegionPipeline.generate(wn, s, rx, rz);
        int n = m.n, cs = m.cellSize, lo = m.margin, hi = n - m.margin;
        float[] bare = m.bare.clone();
        boolean[] fjord = fjords(wn, m);
        for (int j = lo; j < hi; j++) for (int i = lo; i < hi; i++) {
            int c = j * n + i;
            if (bare[c] >= -10 || m.preHeight[c] <= 2) continue;
            int d = 6;
            for (int v = -5; v <= 5; v++) for (int u = -5; u <= 5; u++) if (m.preHeight[c + v * n + u] <= 0) d = Math.min(d, Math.max(Math.abs(u), Math.abs(v)));
            sum[d + (fjord[c] ? 10 : 0)]++;
        }
        float[] full = shelf(m, wn, bare, 1000);
        for (int r = 0; r < RULES.length; r++) {
            float[] h = shelf(m, wn, bare, RULES[r]);
            int[] t = Shelf.troughs(m, List.of());
            double most = 0;
            int at = 0, count = 0;
            for (int j = lo; j < hi; j++) for (int i = lo; i < hi; i++) {
                int c = j * n + i, k = 20 + r * 6 + (fjord[c] ? 1 : 0);
                double less = full[c] - h[c];
                if (t[c] >= 0) sum[k]++;
                if (less >= 20) sum[k + 2]++;
                if (less >= 60) sum[k + 4]++;
                if (!fjord[c] && less >= 20) count++;
                if (!fjord[c] && less > most) { most = less; at = c; }
            }
            if (r < 2) for (int j = lo; j < hi; j++) for (int i = lo; i < hi; i++) {
                int c = j * n + i, wet = 0;
                if (h[c] > -3 || fjord[c] || m.isLake(c)) continue;
                boolean beside = false;
                for (int v = -1; v <= 1; v++) for (int u = -1; u <= 1; u++) beside |= h[c + v * n + u] > 0;
                if (!beside) continue;
                double round = 0;
                for (int v = -3; v <= 3; v++) for (int u = -3; u <= 3; u++) if (Math.max(Math.abs(u), Math.abs(v)) == 3 && h[c + v * n + u] < -3) { round += h[c + v * n + u]; wet++; }
                if (r == 0) sum[61]++;
                double under = wet < 5 ? 0 : round / wet - h[c];
                for (int q = 0; q < 3; q++) if (under >= 20 * (q + 1)) sum[62 + r * 4 + q]++;
                if (r == 1 && under >= 60) worst.append(String.format("    notch at %d,%d: %.0f, floor round it %.0f%s%s%n", m.originX + i * cs + cs / 2, m.originZ + j * cs + cs / 2, h[c], round / wet, m.preHeight[c] > 2 ? " (slid off)" : "", why(m, wn, bare, c)));
            }
            if (count > 0) worst.append(String.format("    inland %d region %d,%d: %d cells away from fjords, worst %.0f lower at %d,%d (%.0f, with %.0f; %.1f C)%n", RULES[r], rx, rz, count, most,
                    m.originX + at % n * cs + cs / 2, m.originZ + at / n * cs + cs / 2, h[at], full[at], m.temp[at] * 50 - 15));
        }
    }

    /** What is near a notch: the nearest river, delta and fjord trough, in cells (up to 9). */
    private static String why(RegionMaps m, WorldNoise wn, float[] bare, int c) {
        float[] h = m.height.clone();
        System.arraycopy(bare, 0, m.height, 0, bare.length);
        int[] t = Shelf.troughs(m, List.of());
        System.arraycopy(h, 0, m.height, 0, h.length);
        int river = 10, delta = 10, trough = 10;
        for (int v = -9; v <= 9; v++) for (int u = -9; u <= 9; u++) {
            int i = c % m.n + u, j = c / m.n + v, q = j * m.n + i, d = Math.max(Math.abs(u), Math.abs(v));
            if (i < 0 || j < 0 || i >= m.n || j >= m.n) continue;
            if (m.river[q] != 0) river = Math.min(river, d);
            if (m.delta != null && m.delta[q] != 0) delta = Math.min(delta, d);
            if (t[q] >= 0) trough = Math.min(trough, d);
        }
        return String.format("; river %d, delta %d, trough %d cells off", river, delta, trough);
    }

    static float[] shelf(RegionMaps m, WorldNoise wn, float[] bare, int inland) {
        System.arraycopy(bare, 0, m.height, 0, bare.length);
        Shelf.INLAND = inland;
        Shelf.apply(m, wn, new RockField(wn));
        float[] h = m.height.clone();
        System.arraycopy(bare, 0, m.height, 0, bare.length); // troughs() reads the bare floor
        return h;
    }

    /** Cells within 700 blocks of a fjord of the plan. */
    static boolean[] fjords(WorldNoise wn, RegionMaps m) {
        int n = m.n, cs = m.cellSize, r = 700 / cs;
        boolean[] at = new boolean[n * n];
        double ext = (double) n * cs;
        for (ContinentalPlan.Segment g : ContinentalPlan.segmentsNear(wn::plan, m.originX, m.originZ, m.originX + ext, m.originZ + ext))
            for (int k = 0; k < ContinentalPlan.CARVE_PIECES; k++) if (g.fjord(k)) {
                int p = 2 * k * ContinentalPlan.CARVE_STEP, i = (int) Math.floor((g.path()[p] - m.originX) / cs), j = (int) Math.floor((g.path()[p + 1] - m.originZ) / cs);
                for (int v = Math.max(0, j - r); v <= Math.min(n - 1, j + r); v++) for (int u = Math.max(0, i - r); u <= Math.min(n - 1, i + r); u++)
                    if (Math.hypot(u - i, v - j) <= r) at[v * n + u] = true;
            }
        return at;
    }
}
