package com.earthterrain.gen.core;

import java.util.List;

/**
 * Fjords (G1.9.15.1): where an ice stream follows a plan river's valley between mountains to the sea, it cuts the valley
 * floor below sea level and the sea fills it; the river ends at the head. Worked out on the continental plan, not in the
 * regions: the ice of a whole valley is known there, and every region gets the same fjord. Nothing is placed: the length
 * is as far inland as the ice can cut through the valley floor, so steep coasts get short ones and warm ones none.
 */
public final class Fjords {
    /** Debug switch (GenTool --fjords 0). */
    public static volatile boolean ENABLED = true;
    /** Deepest a big ice stream between high walls cuts into its valley floor, and the deepest floor below the sea (blocks). */
    static final double CUT = 500, DEPTH = 90;
    /** Ice flux (32-block cells of full snow, as in {@link Erosion#glacial}) of a full-strength ice stream. */
    static final double FULL_ICE = 3000;
    /** How much colder it was when the ice cut the fjords (temperature units of 50 C: 3 C). */
    static final double ICE_AGE = 0.06;
    /**
     * Temperature today of the sea at the mouth (4.5 C, 7.5 C) up to which the ice reached it whole, and above which it melted
     * before it. The plan's coarse climate is about 2 C colder there than the regions' (so 6.5 C and 9.5 C on the maps, mostly;
     * in a few narrow bays it is 6-9 C too cold): Norway-like coasts get fjords where the mountains behind feed enough ice
     * (G1.9.15.6). It was 9 C: remnants 12-31 deep were left on coasts of 10 C and more (G1.9.15.8).
     */
    static final double COAST_COLD = 0.39, COAST_MILD = 0.45;
    /** Ground this much above the floor on both sides holds no ice together (it spreads out), or all of it. */
    static final double WALL_LO = 40, WALL_HI = 200;
    /** Half-width at the waterline under the least and the most ice. */
    static final double NARROW = 80, WIDE = 190;
    /** Rise per block of the sides above the water in soft rock; hard rock: {@link ContinentalPlan#CANYON_RISE}. */
    static final double SOFT_SIDE = 0.6;
    /** Shallowest floor that counts as cut. */
    private static final double LEAST = 6;

    /** Per carve point: the floor (below 0; 0: no fjord) and the half-width at the waterline. */
    final double[] bed, trough;

    private final WorldNoise wn;
    private final GenSettings s;
    private final Drainage d;
    private final float[] h;
    private final int tx, tz;
    private final List<Integer> cellOf;
    private final int[] edgeOf, next;
    private final boolean[] atSea;
    private final double[][] paths;
    private final double[] len;

    Fjords(WorldNoise wn, GenSettings s, Drainage d, float[] h, int tx, int tz, List<Integer> cellOf, int[] edgeOf, int[] next, boolean[] atSea, double[][] paths, double[] len) {
        this.wn = wn; this.s = s; this.d = d; this.h = h; this.tx = tx; this.tz = tz;
        this.cellOf = cellOf; this.edgeOf = edgeOf; this.next = next; this.atSea = atSea; this.paths = paths; this.len = len;
        bed = new double[next.length * (ContinentalPlan.CARVE_PIECES + 1)];
        trough = new double[bed.length];
    }

    /**
     * Height limit at a distance from a fjord's middle: a U-shaped floor up to the waterline, then sides as steep as the
     * rock stands ({@link RockField#stands}, 0 soft to 1 hard) that steepen upward.
     */
    static double profile(double dist, double bed, double half, double hard) {
        double u = dist / half;
        if (u < 1) return Math.min(-1, bed * (1 - u * u * u));
        double out = dist - half;
        return 0.5 + out * Grid.lerp(SOFT_SIDE, ContinentalPlan.CANYON_RISE, hard) + out * out / 600;
    }

    /** Ice flux per plan cell ({@code sea}: gets the temperature at sea level): the region's rule (Erosion.glacial) on the plan's drainage. */
    private float[] ice(float[] sea) {
        int n = ContinentalPlan.GRID;
        // The regions' own climate model, on a coarse map of the whole tile.
        RegionMaps m = new RegionMaps(tx, tz, ContinentalPlan.TILE_CELLS, 1, ContinentalPlan.CELL);
        System.arraycopy(h, 0, m.height, 0, n * n);
        ClimateModel.plan(m, s, wn);
        System.arraycopy(m.tsl, 0, sea, 0, sea.length);
        float[] ice = new float[n * n];
        double area = Math.pow(ContinentalPlan.CELL / 32.0, 2);
        for (int k = n * n - 1; k >= 0; k--) { // upstream first
            int c = d.order[k], r = d.receiver[c];
            if (h[c] <= 0) continue;
            double t = m.temp[c] - ICE_AGE;
            if (t < 0.32) ice[c] += (float) (Math.min(1, (0.32 - t) / 0.25) * area);
            else ice[c] = (float) Math.max(0, ice[c] - 6 * (t - 0.32) / 0.1 * area);
            if (r >= 0 && h[r] > 0) ice[r] += ice[c];
        }
        return ice;
    }

    /** Smallest sea (plan cells) an ice stream cuts a fjord from: from a small hollow below sea level it was a closed ditch. */
    private static final int SEA_CELLS = 30;

    /** Sea cells joined to at least {@link #SEA_CELLS} of them (over gaps of one cell: narrow straits don't show at 256 blocks), or to the tile's edge, behind which there may be more. */
    private boolean[] openSea() {
        int n = ContinentalPlan.GRID;
        boolean[] seen = new boolean[n * n], open = new boolean[n * n];
        int[] q = new int[n * n];
        for (int from = 0; from < n * n; from++) {
            if (seen[from] || h[from] > 0) continue;
            int tail = 0;
            boolean edge = false;
            q[tail++] = from;
            seen[from] = true;
            for (int head = 0; head < tail; head++) {
                int i = q[head] % n, j = q[head] / n;
                edge |= i == 0 || j == 0 || i == n - 1 || j == n - 1;
                for (int k = 0; k < 25; k++) {
                    int ni = i + k % 5 - 2, nj = j + k / 5 - 2, c = nj * n + ni;
                    if (ni < 0 || nj < 0 || ni >= n || nj >= n || seen[c] || h[c] > 0) continue;
                    seen[c] = true;
                    q[tail++] = c;
                }
            }
            if (edge || tail >= SEA_CELLS) for (int k = 0; k < tail; k++) open[q[k]] = true;
        }
        return open;
    }

    /** How much of its force the ice still has at a mouth this warm (temperature units of 50 C), 1 to 0. */
    static double reaches(double warmth) {
        return 1 - Grid.smoothstep(COAST_COLD, COAST_MILD, warmth);
    }

    private static double force(double gl, double ice, double cold) {
        return gl * Math.min(1, Math.sqrt(ice / FULL_ICE)) * cold;
    }

    /** Way (blocks) over which ice that has left its walls loses all their hold. */
    private static final double HOLD = 1000;

    /** Cuts the fjords: {@link #bed} and {@link #trough}, from the ground along the rivers and the rivers' worn levels. True if there is one. */
    boolean cut(double[] ground, double[] level) {
        double gl = s.glacierCarving();
        if (!ENABLED || gl <= 0) return false;
        int pieces = ContinentalPlan.CARVE_PIECES, kp = pieces + 1, edges = next.length;
        float[] warmth = new float[h.length], ice = ice(warmth);
        boolean[] open = new boolean[bed.length], sea = openSea();
        double[] toSea = new double[bed.length], cold = new double[edges]; // how well the ice lasts at the river's mouth, 0..1
        // Walls on both sides hold the ice together; it keeps its force for a while after leaving them. They are slow to measure
        // (a quarter of the time a tile took), so only where a fjord could be if they held it all, and as far above as counts there.
        boolean[] maybe = new boolean[edges]; // a fjord could still go on past the river's start
        double[] above = new double[edges], held = new double[bed.length]; // above: way from there down to the last place it could reach
        boolean some = false;
        for (int c : d.order) { // downstream first
            int e = edgeOf[c];
            if (e < 0) continue;
            if (next[e] >= 0) cold[e] = cold[next[e]];
            else if (atSea[e]) cold[e] = reaches(warmth[d.receiver[c]]);
            double most = CUT * force(gl, ice[c], cold[e]);
            boolean on = next[e] >= 0 ? maybe[next[e]] : atSea[e] && sea[d.receiver[c]];
            above[e] = next[e] >= 0 ? above[next[e]] : Double.POSITIVE_INFINITY;
            for (int k = pieces; k >= 0; k--) {
                if (k < pieces) above[e] += len[e * pieces + k];
                if (!on) continue;
                above[e] = 0;
                some = true;
                if (k == pieces && next[e] >= 0) continue; // the node is the next segment's
                on = level[e * kp + k] - most < -LEAST || ground[e * kp + k] <= 0;
            }
            maybe[e] = on;
        }
        if (!some) return false;
        for (int q = d.order.length - 1; q >= 0; q--) { // upstream first
            int e = edgeOf[d.order[q]];
            if (e < 0 || ice[d.order[q]] <= 0) continue;
            if ((next[e] >= 0 ? above[next[e]] : above[e]) > HOLD + 100) continue;
            for (int k = 0; k < kp; k++) {
                int i = e * kp + k;
                if (k > 0) held[i] = Math.max(held[i], held[i - 1] - len[e * pieces + k - 1] / HOLD);
                held[i] = Math.max(held[i], Grid.smoothstep(WALL_LO, WALL_HI, walls(e, k) - level[i]));
            }
            if (next[e] >= 0) held[next[e] * kp] = Math.max(held[next[e] * kp], held[e * kp + pieces]);
        }
        boolean any = false;
        for (int c : d.order) { // downstream first: a fjord only goes on from the sea
            int e = edgeOf[c];
            if (e < 0) continue;
            double force = force(gl, ice[c], cold[e]);
            for (int k = pieces; k >= 0; k--) {
                int i = e * kp + k;
                if (k == pieces) {
                    if (next[e] >= 0) { // the node is the next segment's
                        int o = next[e] * kp;
                        open[i] = open[o]; bed[i] = bed[o]; trough[i] = trough[o]; toSea[i] = toSea[o];
                        continue;
                    }
                    if (!atSea[e] || !sea[d.receiver[c]]) break;
                } else {
                    if (!open[i + 1]) break;
                    toSea[i] = toSea[i + 1] + len[e * pieces + k];
                }
                double floor = Math.max(-DEPTH * (0.4 + 0.6 * Math.min(1, force)), level[i] - CUT * force * held[i]);
                open[i] = floor < -LEAST || ground[i] <= 0;
                if (floor >= -LEAST) continue;
                bed[i] = floor;
                trough[i] = Grid.lerp(NARROW, WIDE, Math.min(1, force));
                any = true;
            }
        }
        if (!any) return false;
        // Shallower and narrower toward the head, and shallower over the sill at the mouth, where the ice floats and melts.
        double[] fromHead = new double[bed.length];
        for (int q = d.order.length - 1; q >= 0; q--) {
            int e = edgeOf[d.order[q]];
            if (e < 0) continue;
            for (int k = 1; k < kp; k++) {
                int i = e * kp + k;
                if (bed[i] < 0 && bed[i - 1] < 0) fromHead[i] = Math.max(fromHead[i], fromHead[i - 1] + len[e * pieces + k - 1]);
            }
            if (next[e] >= 0) fromHead[next[e] * kp] = Math.max(fromHead[next[e] * kp], fromHead[e * kp + pieces]);
        }
        for (int e = 0; e < edges; e++) for (int k = 0; k < kp; k++) {
            int i = e * kp + k;
            if (bed[i] >= 0) continue;
            double head = k == pieces && next[e] >= 0 ? fromHead[next[e] * kp] : fromHead[i];
            bed[i] = Math.min(-LEAST, bed[i] * Math.min(1, 0.25 + head / 600) * Math.min(1, 0.45 + toSea[i] / 1200));
            trough[i] *= Math.min(1, 0.6 + head / 1000);
        }
        return true;
    }

    /** Where the fjords' water is: -1 inside a trough, its round head and its sides beyond the river's own line included, 1 elsewhere. */
    Rivers.Ground water() {
        int kp = ContinentalPlan.CARVE_PIECES + 1, step = 2 * ContinentalPlan.CARVE_STEP, n = 0;
        double[] at = new double[6 * bed.length];
        for (int e = 0; e < next.length; e++) for (int k = 0; k + 1 < kp; k++) {
            int i = e * kp + k;
            if (bed[i] >= 0 || bed[i + 1] >= 0) continue;
            for (int q = 0; q < 4; q++) at[n++] = paths[e][k * step + (q < 2 ? q : step + q - 2)];
            at[n++] = trough[i];
            at[n++] = trough[i + 1];
        }
        int size = n;
        return (x, z) -> {
            for (int o = 0; o < size; o += 6) {
                double dx = at[o + 2] - at[o], dz = at[o + 3] - at[o + 1], px = x - at[o], pz = z - at[o + 1], w = Math.max(at[o + 4], at[o + 5]);
                double len2 = dx * dx + dz * dz, far = w + Math.abs(dx) + Math.abs(dz);
                if (Math.abs(px) > far || Math.abs(pz) > far) continue;
                double t = len2 > 0 ? Grid.clamp((px * dx + pz * dz) / len2, 0, 1) : 0;
                if (Math.hypot(px - dx * t, pz - dz * t) < Grid.lerp(at[o + 4], at[o + 5], t)) return -1;
            }
            return 1;
        };
    }

    /** The lower of the highest grounds 200-500 blocks to the two sides of a river's carve point. */
    private double walls(int e, int k) {
        double[] p = paths[e];
        double x = p[2 * k * ContinentalPlan.CARVE_STEP], z = p[2 * k * ContinentalPlan.CARVE_STEP + 1];
        double dx = p[p.length - 2] - p[0], dz = p[p.length - 1] - p[1], l = Math.max(1, Math.hypot(dx, dz)), low = Double.MAX_VALUE;
        for (int side = -1; side <= 1; side += 2) {
            double high = 0;
            for (int t = 200; t <= 500; t += 100) high = Math.max(high, Terrain.heightAt(wn, s, x - dz / l * t * side, z + dx / l * t * side, 0));
            low = Math.min(low, high);
        }
        return low;
    }
}
