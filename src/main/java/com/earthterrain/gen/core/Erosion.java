package com.earthterrain.gen.core;

/** The erosion loop: rockfall, climate, drainage, infill, river incision, glacial carving, diffusion. */
public final class Erosion {
    private Erosion() {}

    public static void rockfall(float[] h, float[] tv, int n, int cellSize, double rockStrength, int iterations) {
        rockfall(h, tv, n, cellSize, rockStrength, iterations, 0, null);
    }

    /** As above; the outer {@code ring} cells take part in only every fourth step, {@code idle} ones in none. */
    static void rockfall(float[] h, float[] tv, int n, int cellSize, double rockStrength, int iterations, int ring, boolean[] idle) {
        double steepest = 1.15 * rockStrength * cellSize;
        for (int it = 0; it < iterations; it++) {
            int out = it % 4 == 0 ? 0 : ring;
            for (int j = out; j < n - out; j++) {
                for (int i = out; i < n - out; i++) {
                    int c = j * n + i;
                    if (h[c] <= 0 || idle != null && idle[c]) continue;
                    double talus = steepest * tv[c];
                    if (i > 0 && j > 0 && i < n - 1 && j < n - 1) { // most cells: no neighbour lies that much lower, however far it is
                        float low = Math.min(Math.min(Math.min(h[c - 1], h[c + 1]), Math.min(h[c - n], h[c + n])),
                                Math.min(Math.min(h[c - n - 1], h[c - n + 1]), Math.min(h[c + n - 1], h[c + n + 1])));
                        if (h[c] - low <= talus) continue;
                    }
                    double best = 0, bestDist = 1;
                    int bn = -1;
                    for (int q = 0; q < 8; q++) {
                        int ni = i + Grid.DX8[q], nj = j + Grid.DZ8[q];
                        if (ni < 0 || nj < 0 || ni >= n || nj >= n) continue;
                        int nc = nj * n + ni;
                        double drop = (h[c] - h[nc]) / Grid.DIST8[q];
                        if (drop > best) { best = drop; bn = nc; bestDist = Grid.DIST8[q]; }
                    }
                    if (bn < 0) continue;
                    if (best > talus) {
                        float move = (float) ((best - talus) * bestDist * 0.4);
                        h[c] -= move;
                        h[bn] += move;
                    }
                }
            }
        }
    }

    /** How much faster than hardness 1 rivers cut: hardness to this power. */
    public static double CARVE_POWER = 1.5;

    private static double carving(double[] hard, int c) {
        return hard == null ? 1 : Math.pow(hard[c], -CARVE_POWER);
    }

    /** Hardness of the rock each cell's ground stands in now; also sets how steep its slopes hold ({@code m.rock}). */
    static double[] hardness(RegionMaps m, RockField rf, double[] columns) {
        if (rf == null) return null;
        double[] out = m.work().doubles();
        for (int c = 0; c < out.length; c++) {
            if (m.idle != null && m.idle[c]) {
                out[c] = 1;
                continue;
            }
            rf.load(columns, c);
            out[c] = rf.hardness(m.height[c]);
            m.rock[c] = (float) (0.55 + 0.5 * out[c]);
        }
        return out;
    }

    /** One full pass. */
    public static void pass(RegionMaps m, GenSettings s, WorldNoise wn, Trunk trunk, RockField rf, double[] rockColumns) {
        pass(m, s, wn, trunk, rf, rockColumns, null);
    }

    /** As above; {@code wear} says how the volcanoes wear ({@link Volcanoes#wear}), or null without volcanoes. */
    static void pass(RegionMaps m, GenSettings s, WorldNoise wn, Trunk trunk, RockField rf, double[] rockColumns, Volcanoes.Wear wear) {
        float[] age = wear == null ? null : wear.age();
        int n = m.n, cs = m.cellSize, cells = n * n;
        Scratch work = m.work();
        float[] h = m.height;
        rockfall(h, m.rock, n, cs, s.rockStrength(), 10, m.ring, m.idle);
        ClimateModel.run(m, s, wn);
        double[] hard = hardness(m, rf, rockColumns);
        if (hard != null && wear != null && wear.strength() != null) for (int c = 0; c < cells; c++) hard[c] *= wear.strength()[c];
        if (trunk != null) trunk.hold(h);
        Drainage d = Drainage.compute(h, n, trunk, m.idle, work);
        if (m.idle == null) m.findIdle(d);
        float[] flow = d.flow(h, m.rain, cs, work.floats());

        // Sediment infill of depressions.
        for (int c = 0; c < cells; c++) {
            if (h[c] > 0 && d.filled[c] > h[c]) h[c] += (d.filled[c] - h[c]) * (m.temp[c] < 0.3 ? 0.08f : 0.4f) * (age == null ? 1 : Volcanoes.infill(age[c]));
        }

        // Implicit stream-power incision, downstream first.
        double k = s.riverCarving();
        for (int idx = 0; idx < d.order.length; idx++) {
            int c = d.order[idx], r = d.receiver[c];
            if (r < 0 || h[c] <= 0 || h[c] <= h[r] || trunk != null && trunk.is(c)) continue; // plan rivers have their level
            double f = k * carving(hard, c) * (age == null ? 1 : Volcanoes.carving(age[c])) * Math.sqrt(flow[c]) / (d.recvDist[c] * cs / 32.0);
            h[c] = (float) Math.max(0.5, (h[c] + f * h[r]) / (1 + f));
        }

        // Glacial carving along ice flow: troughs, U-walls, cirques, over-deepening.
        if (s.glacierCarving() > 0) glacial(m, d, s.glacierCarving(), trunk);

        // Waves wear the coast: soft rock retreats into bays, hard rock stands as headlands (G1.7.3).
        Coast.waves(m, hard, trunk);

        // Hillslope diffusion.
        double dCoef = Math.min(0.25, 0.12 * (32.0 / cs) * (32.0 / cs));
        boolean[] idle = m.idle;
        float[] copy = work.floats();
        System.arraycopy(h, 0, copy, 0, cells);
        for (int j = 0; j < n; j++) {
            for (int i = 0; i < n; i++) {
                int c = j * n + i;
                if (copy[c] <= 0 || idle != null && idle[c]) continue;
                double mean = (copy[j * n + Math.max(0, i - 1)] + copy[j * n + Math.min(n - 1, i + 1)]
                        + copy[Math.max(0, j - 1) * n + i] + copy[Math.min(n - 1, j + 1) * n + i]) / 4;
                h[c] = (float) (copy[c] + Math.min(0.25, dCoef / (hard == null ? 1 : hard[c])) * (mean - copy[c]));
            }
        }

        if (trunk != null) trunk.hold(h);
        work.give(d);
        work.give(flow, copy);
        work.give(hard);
    }

    /**
     * Glacial carving. Ice gathers on cold cells and flows down the drainage tree; where the ice flux is big
     * enough a glacier runs. The bed is cut along that line (floor lowered with the ice flux, allowed to dip
     * below the outlet: over-deepening), then the land on both sides is cut down to a parabola around the
     * nearest glacier cell (a U-shaped trough). Glacier heads get a wider, deeper bowl (cirque); where the
     * parabolas of two glaciers meet, the untouched ridge between them stays sharp (arete).
     */
    /** Deepest a fjord floor goes below sea level, and how far inland (blocks) it stays below. */
    static final double FJORD_DEPTH = 40, FJORD_REACH = 2500;

    /** Debug switch (LandmarkScan): false lets the region's ice carve beside plan rivers too. */
    static volatile boolean SPARE_RIVERS = true;

    static void glacial(RegionMaps m, Drainage d, double gl, Trunk trunk) {
        int n = m.n, cs = m.cellSize, cells = n * n;
        Scratch work = m.work();
        float[] h = m.height;
        double area = (cs / 32.0) * (cs / 32.0);
        // Keep the plan rivers' surroundings untouched so banks and lake shores stay level with the held water.
        boolean[] near = work.flags();
        if (trunk != null && SPARE_RIVERS) {
            int rad = Math.max(2, 96 / cs);
            for (int c = 0; c < cells; c++) {
                if (!trunk.is(c)) continue;
                int i = c % n, j = c / n;
                for (int dj = -rad; dj <= rad; dj++) for (int di = -rad; di <= rad; di++) {
                    int ni = i + di, nj = j + dj;
                    if (ni >= 0 && nj >= 0 && ni < n && nj < n) near[nj * n + ni] = true;
                }
            }
        }
        // Ice flux: accumulation on cold cells, melt on warm ones, summed downstream.
        float[] ice = work.floats();
        for (int c = 0; c < cells; c++) {
            if (h[c] <= 0) continue;
            double t = m.temp[c];
            ice[c] = (float) (t < 0.32 ? Math.min(1, (0.32 - t) / 0.25) * area : 0);
        }
        boolean[] fed = work.flags();
        for (int k = d.order.length - 1; k >= 0; k--) {
            int c = d.order[k], r = d.receiver[c];
            if (m.temp[c] >= 0.32) ice[c] = (float) Math.max(0, ice[c] - 6 * (m.temp[c] - 0.32) / 0.1 * area);
            if (r >= 0 && h[r] > 0) ice[r] += ice[c];
        }
        double minIce = 4 * area;
        for (int c = 0; c < cells; c++) {
            int r = d.receiver[c];
            if (r >= 0 && ice[c] >= minIce) fed[r] = true;
        }
        // Bed: carve along the ice line, downstream first, so the floor stays continuous.
        float[] floor = work.floats();
        float[] half = work.floats();
        float[] depth = work.floats();
        boolean any = false;
        // Cells along an ice line that ends in the sea, counted in cells from the sea (fjords, G1.7.3).
        int[] toSea = work.ints();
        for (int idx = 0; idx < d.order.length; idx++) {
            int c = d.order[idx], r = d.receiver[c];
            toSea[c] = r < 0 || ice[c] < minIce ? 0 : h[r] <= 0 ? 1 : toSea[r] > 0 ? toSea[r] + 1 : 0;
        }
        for (int idx = 0; idx < d.order.length; idx++) {
            int c = d.order[idx], r = d.receiver[c];
            if (ice[c] < minIce || h[c] <= 0 || r < 0 || near[c] || near[r]) continue;
            double q = Math.sqrt(ice[c] / minIce);
            boolean head = !fed[c];
            double thick = Math.min(220, gl * 28 * Math.pow(q, 0.8)) * (head ? 1.4 : 1);
            double slope = Math.max(0, (h[c] - h[r]) / (d.recvDist[c] * cs));
            double e = Math.min(60, gl * 6 * Math.pow(q, 0.6) * Math.min(1, slope + 0.15));
            double low = h[r] - 6 * gl * Math.min(1.5, Math.max(0, q - 3) / 3); // over-deepening grows with ice flux
            double nh = Math.max(h[c] - e, low);
            // A glacier that reaches the sea cuts its trough below sea level near the coast: a fjord.
            double bottom = toSea[c] > 0 ? -FJORD_DEPTH * gl * Math.min(1, q / 3) * Math.max(0, 1 - (toSea[c] - 1) * cs / FJORD_REACH) : 0;
            // Only the 0.5 floor goes down to the fjord bottom: the over-deepening limit (low, under the receiver) stays, so
            // the trough sinks below the sea step by step from the mouth. Dropping that limit let high ice cells up to
            // FJORD_REACH inland cut a full e under their receiver: new pits that differed between neighbouring regions.
            if (nh < h[c]) h[c] = (float) Math.max(bottom < 0 ? bottom : 0.5, nh);
            floor[c] = h[c];
            depth[c] = (float) thick;
            half[c] = (float) (cs * Math.min(6, 1.5 + 0.6 * q) * (head ? 1.6 : 1));
            any = true;
        }
        work.give(fed);
        work.give(toSea);
        work.give(ice);
        if (any) troughs(m, gl, near, floor, half, depth);
        work.give(near);
        work.give(floor, half, depth);
    }

    /** The land beside the glaciers: cut down to the parabola round the nearest cell of one. */
    private static void troughs(RegionMaps m, double gl, boolean[] near, float[] floor, float[] half, float[] depth) {
        int n = m.n, cs = m.cellSize, cells = n * n;
        Scratch work = m.work();
        float[] h = m.height;
        // Nearest glacier cell for every cell (two-pass chamfer).
        int[] src = work.ints();
        float[] dist = work.floats();
        for (int c = 0; c < cells; c++) {
            boolean g = depth[c] > 0;
            src[c] = g ? c : -1;
            dist[c] = g ? 0 : Float.MAX_VALUE;
        }
        for (int pass = 0; pass < 2; pass++) {
            for (int k = 0; k < cells; k++) {
                int c = pass == 0 ? k : cells - 1 - k, i = c % n, j = c / n;
                if (m.idle != null && m.idle[c]) continue;
                for (int q = 0; q < 8; q++) {
                    int ni = i + Grid.DX8[q], nj = j + Grid.DZ8[q];
                    if (ni < 0 || nj < 0 || ni >= n || nj >= n) continue;
                    int nc = nj * n + ni;
                    if (src[nc] < 0) continue;
                    float nd = (float) (dist[nc] + Grid.DIST8[q] * cs);
                    if (nd < dist[c]) { dist[c] = nd; src[c] = src[nc]; }
                }
            }
        }
        // Trough walls: pull land above the parabola bed down towards it.
        float rate = (float) (0.15 + 0.25 * gl);
        for (int c = 0; c < cells; c++) {
            int g = src[c];
            if (g < 0 || g == c || h[c] <= 0 || near[c]) continue;
            double u = dist[c] / half[g];
            if (u > 2) continue;
            double bed = floor[g] + depth[g] * u * u;
            if (h[c] > bed) h[c] -= rate * (float) (h[c] - bed) * (float) (u <= 1 ? 1 : 2 - u);
        }
        work.give(src);
        work.give(dist);
    }
}
