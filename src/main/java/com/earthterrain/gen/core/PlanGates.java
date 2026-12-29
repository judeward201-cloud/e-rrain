package com.earthterrain.gen.core;

import java.util.Arrays;
import java.util.stream.IntStream;

/**
 * Where water crosses the borders of a plan tile (G1.5.5.30). Each tile's drainage is computed on its own, and used to run
 * out over every one of its edges: a river leaving one tile met the next tile's own rivers coming the other way, and the two
 * region rows along the border eroded towards different valleys. Now both tiles look at the same strip of land around their
 * shared border ({@link #DEPTH} cells to each side) and read from its drainage which way the water goes over each border
 * cell, how much of it there is and how high it stands. A tile's rivers leave only where the strip has a river leaving,
 * and rivers coming in start with the strip's flow and level. Depends only on the ground and the border, never on which tile
 * is built first.
 */
final class PlanGates {
    /** Plan cells the shared strip reaches into each of the two tiles, and past the border's ends. */
    static final int DEPTH = 48;
    /**
     * Flow (plan cells) in the strip from which a crossing carries a plan river on into the next tile. Smaller ones are
     * closed: open to the tile's drainage, a big river could leave over one the next tile knows no river at (1 in 8 did).
     */
    static final double GATE_FLOW = ContinentalPlan.MAJOR_FLOW * 2 / 3;
    /** Height of border cells no water leaves over, for the tile's drainage: above all ground, small enough for float steps of 0.01. */
    static final float CLOSED = 10_000;

    private static final int T = ContinentalPlan.TILE_CELLS, N = ContinentalPlan.GRID, WIDE = 2 * DEPTH, LONG = T + 2 * DEPTH;

    /** Ground of the tile and a ring of one cell around it ({@link ContinentalPlan#GRID}). */
    final float[] height = new float[N * N];
    /** The same with the ring as the tile's outlets: the strip's water height where water leaves, {@link #CLOSED} elsewhere. */
    final float[] outlets;
    /** Per ring cell: the level a plan river leaving over it ends at; NaN: none goes on there. */
    final double[] out = new double[N * N];
    /** Per cell on the tile's edge: flow and level of the plan river coming in; 0 and NaN: none. */
    final double[] inFlow = new double[N * N], in = new double[N * N];

    PlanGates(WorldNoise wn, GenSettings s, int tx, int tz) {
        Arrays.fill(out, Double.NaN);
        Arrays.fill(in, Double.NaN);
        float[] g = new float[LONG * LONG];
        double ox = (double) tx * ContinentalPlan.TILE_BLOCKS, oz = (double) tz * ContinentalPlan.TILE_BLOCKS;
        IntStream.range(0, LONG).parallel().forEach(j -> {
            for (int i = 0; i < LONG; i++) {
                g[j * LONG + i] = (float) Terrain.heightAt(wn, s, ox + (i - DEPTH + 0.5) * ContinentalPlan.CELL, oz + (j - DEPTH + 0.5) * ContinentalPlan.CELL, 0);
            }
        });
        for (int j = 0; j < N; j++) System.arraycopy(g, (j + DEPTH - 1) * LONG + DEPTH - 1, height, j * N, N);
        outlets = height.clone();
        boolean open = false;
        for (int c = 0; c < N * N; c++) {
            if (height[c] <= 0) open = true;
            else if (ring(c)) outlets[c] = CLOSED;
        }
        Strip[] strips = new Strip[4];
        IntStream.range(0, 4).parallel().forEach(side -> strips[side] = strip(s, g, side));
        for (int side = 0; side < 4; side++) open |= border(strips[side], side);
        // Land all round that only takes water in: a basin deeper than the strips see. Its water leaves over the lowest edge.
        if (!open) for (int c = 0; c < N * N; c++) if (ring(c)) outlets[c] = height[c];
    }

    static boolean ring(int c) {
        int i = c % N, j = c / N;
        return i == 0 || j == 0 || i == N - 1 || j == N - 1;
    }

    /** The strip along one border (0 low x, 1 high x, 2 low z, 3 high z). */
    private static Strip strip(GenSettings s, float[] g, int side) {
        boolean high = (side & 1) == 1, alongZ = side < 2;
        float[] h = new float[WIDE * LONG];
        for (int v = 0; v < LONG; v++) for (int u = 0; u < WIDE; u++) {
            int across = u + (high ? T : 0);
            h[v * WIDE + u] = alongZ ? g[v * LONG + across] : g[across * LONG + v];
        }
        return new Strip(s, h, WIDE, LONG);
    }

    /** Reads one border from its strip; true if water leaves over it. */
    private boolean border(Strip strip, int side) {
        boolean high = (side & 1) == 1, alongZ = side < 2, leaves = false;
        float[] h = strip.h;
        int inner = high ? DEPTH - 1 : DEPTH, outer = high ? DEPTH : DEPTH - 1;
        for (int k = 0; k < T; k++) {
            int v = k + DEPTH, ri = high ? N - 1 : 0, ei = high ? N - 2 : 1;
            int ringCell = alongZ ? (k + 1) * N + ri : ri * N + k + 1, edgeCell = alongZ ? (k + 1) * N + ei : ei * N + k + 1;
            int b = v * WIDE + outer, a = v * WIDE + inner;
            double leaving = arriving(strip, b, inner), coming = arriving(strip, a, outer);
            if (leaving >= GATE_FLOW && h[b] > 0) {
                leaves = true;
                outlets[ringCell] = strip.filled[b];
                out[ringCell] = strip.level[b];
            }
            if (coming >= GATE_FLOW && h[a] > 0) {
                inFlow[edgeCell] = Math.max(ContinentalPlan.MAJOR_FLOW, coming);
                in[edgeCell] = strip.level[a];
            }
        }
        return leaves;
    }

    /** Flow a strip cell gets over the border from the cells in column u beside it, those past the border's ends left out. */
    private static double arriving(Strip st, int c, int u) {
        double sum = 0;
        for (int v = Math.max(DEPTH, c / WIDE - 1); v <= Math.min(DEPTH + T - 1, c / WIDE + 1); v++) {
            int o = v * WIDE + u;
            if (st.receiver[o] == c) sum += st.flow[o];
        }
        return sum;
    }

    /** Drainage and river levels of a strip of plan cells: Priority-Flood with outlets at the sea and all round. */
    static final class Strip {
        final float[] h, filled;
        final int[] receiver;
        final double[] flow, level;

        Strip(GenSettings s, float[] h, int w, int l) {
            int cells = w * l;
            this.h = h;
            filled = new float[cells];
            receiver = new int[cells];
            flow = new double[cells];
            level = new double[cells];
            int[] order = new int[cells];
            boolean[] seen = new boolean[cells];
            Drainage.MinHeap heap = new Drainage.MinHeap(cells);
            for (int c = 0; c < cells; c++) {
                int i = c % w, j = c / w;
                if (h[c] <= 0 || i == 0 || j == 0 || i == w - 1 || j == l - 1) {
                    seen[c] = true;
                    filled[c] = h[c];
                    heap.push(h[c], c);
                }
            }
            for (int k = 0; !heap.isEmpty(); k++) {
                int c = heap.pop(), i = c % w, j = c / w;
                order[k] = c;
                for (int q = 0; q < 8; q++) {
                    int ni = i + Grid.DX8[q], nj = j + Grid.DZ8[q], nc = nj * w + ni;
                    if (ni < 0 || nj < 0 || ni >= w || nj >= l || seen[nc]) continue;
                    seen[nc] = true;
                    filled[nc] = (float) Math.max(h[nc], filled[c] + 0.01 * Grid.DIST8[q]);
                    heap.push(filled[nc], nc);
                }
            }
            for (int c = 0; c < cells; c++) {
                int i = c % w, j = c / w;
                receiver[c] = -1;
                flow[c] = h[c] > 0 ? 1 : 0;
                level[c] = Math.max(0, h[c] - 1);
                if (h[c] <= 0 || i == 0 || j == 0 || i == w - 1 || j == l - 1) continue;
                double best = 0;
                for (int q = 0; q < 8; q++) {
                    int nc = c + Grid.DZ8[q] * w + Grid.DX8[q];
                    double drop = (filled[c] - filled[nc]) / Grid.DIST8[q];
                    if (drop > best) { best = drop; receiver[c] = nc; }
                }
            }
            for (int k = cells - 1; k >= 0; k--) { // upstream first
                int c = order[k], r = receiver[c];
                if (r < 0) continue;
                flow[r] += flow[c];
                level[r] = Math.min(level[r], level[c]);
            }
            // The plan's own wearing down (ContinentalPlan.wearDown), one step per cell.
            double carving = ContinentalPlan.PROFILE_CARVING * s.riverCarving();
            int falling = 0; // cells with a receiver, moved to the front of the order
            double[] f = new double[cells];
            for (int c : order) { // downstream first
                int r = receiver[c];
                if (r < 0) continue;
                order[falling++] = c;
                double len = ContinentalPlan.CELL * (r - c == 1 || c - r == 1 || r - c == w || c - r == w ? 1 : Math.sqrt(2));
                f[c] = ContinentalPlan.wear(carving, flow[c]) / len;
            }
            for (int pass = 0; pass < s.erosionPasses(); pass++) {
                for (int k = 0; k < falling; k++) {
                    int c = order[k], r = receiver[c];
                    if (level[c] > level[r]) level[c] = (level[c] + f[c] * level[r]) / (1 + f[c]);
                }
            }
            for (int c = 0; c < cells; c++) level[c] = ContinentalPlan.reach(level[c]);
        }
    }
}
