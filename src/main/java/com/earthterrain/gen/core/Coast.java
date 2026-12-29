package com.earthterrain.gen.core;

/**
 * Wave erosion of the coast (G1.7.3). Every pass, land cells touching the sea are worn down by the waves, faster
 * where much open sea lies in front of them (exposure) and much faster in soft rock (hardness^-3). Soft coasts
 * retreat into bays, which shelter themselves as they deepen; hard rock is left standing as headlands with steep
 * faces. Nothing is placed: the shapes come from the rock map and the sea around it.
 */
public final class Coast {
    private Coast() {}

    /** Debug switch and strength (GenTool --coasts 0 switches it off); 1 in game. */
    public static volatile double STRENGTH = 1;
    /** Blocks worn off a fully exposed shore cell of hardness 1 per step. */
    static final double RATE = 2.5;
    /** Steps per erosion pass. */
    static final int STEPS = 2;
    /** Radius in cells over which open sea counts as exposure. */
    static final int REACH = 5;
    /** Height a worn-through cell gets: shallow sea. */
    static final float SHALLOW = -2f;

    static void waves(RegionMaps m, double[] hard, Trunk trunk) {
        if (STRENGTH <= 0) return;
        int n = m.n;
        float[] h = m.height;
        double scale = m.cellSize / 32.0;
        for (int step = 0; step < STEPS; step++) {
            float[] cut = m.work().floats();
            for (int j = 0; j < n; j++) for (int i = 0; i < n; i++) {
                int c = j * n + i;
                if (h[c] <= 0 || trunk != null && trunk.is(c) || !touchesSea(h, n, i, j)) continue;
                double e = exposure(h, n, i, j);
                if (e < 0.25) continue; // sheltered: bay heads and lagoons keep their beaches
                double hd = hard == null ? 1 : hard[c];
                cut[c] = (float) (STRENGTH * RATE * scale * (e - 0.25) / 0.75 / (hd * hd * hd));
            }
            for (int c = 0; c < h.length; c++) {
                if (cut[c] <= 0) continue;
                float nh = h[c] - cut[c];
                h[c] = nh < 1 ? SHALLOW : nh;
            }
            m.work().give(cut);
        }
    }

    static boolean touchesSea(float[] h, int n, int i, int j) {
        for (int q = 0; q < 8; q++) {
            int ni = i + Grid.DX8[q], nj = j + Grid.DZ8[q];
            if (ni >= 0 && nj >= 0 && ni < n && nj < n && h[nj * n + ni] <= 0) return true;
        }
        return false;
    }

    /** Share of the cells within {@link #REACH} that are sea: 0 inland or in a closed bay, near 0.5 on a straight coast, more on a point. */
    public static double exposure(float[] h, int n, int i, int j) {
        int sea = 0, all = 0;
        for (int dj = -REACH; dj <= REACH; dj++) for (int di = -REACH; di <= REACH; di++) {
            if (di * di + dj * dj > REACH * REACH) continue;
            int ni = Math.max(0, Math.min(n - 1, i + di)), nj = Math.max(0, Math.min(n - 1, j + dj));
            all++;
            if (h[nj * n + ni] <= 0) sea++;
        }
        return (double) sea / all;
    }
}
