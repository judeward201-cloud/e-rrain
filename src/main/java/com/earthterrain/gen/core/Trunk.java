package com.earthterrain.gen.core;

import java.util.List;

/**
 * The continental-plan rivers as a chain of cells in one region's grid, so the region's own drainage knows them
 * (G1.5.5.2): a trunk cell flows into the next cell along the plan river's path, and the region's streams run into it
 * instead of finding a second valley beside it. Depends only on the plan and the grid, so neighbouring regions have the
 * same trunk cells where they overlap.
 */
public final class Trunk {
    /** Path samples per cell width: fine enough that consecutive cells of a path always touch. */
    private static final int SAMPLES = 8;

    public final List<ContinentalPlan.Segment> segments;
    /** Per cell: the plan segment (index in {@link #segments}) whose river owns it, or -1. */
    public final int[] segment;
    /** Per cell: the next trunk cell downstream, or -1 (not a trunk cell, or the river ends or leaves the grid here). */
    public final int[] next;
    /** Per trunk cell: its point on the river path, as a position along the segment (0..PIECES). */
    public final float[] at;
    /** Trunk cells, upstream first. */
    public final int[] cells;

    /** Per trunk cell: the plan river's water level there. */
    public final double[] level;
    /** Per cell: the lowest ground that keeps the plan rivers' water in (see {@link #hold}), or -infinity. */
    private final float[] floor;
    /** Per cell: the highest ground beside the plan rivers (a valley floor as wide as their channel, see {@link #hold}), or +infinity. */
    private final float[] ceil;

    /** Ground height before erosion at the centre of a cell (i, j) of this grid, also outside it; null: not known (see {@link Drainage#throughPockets}). */
    Rivers.Ground beyond;

    private Trunk(List<ContinentalPlan.Segment> segs, int[] segment, int[] next, float[] at, int[] cells, double[] level, float[][] bounds) {
        this.segments = segs;
        this.segment = segment;
        this.next = next;
        this.at = at;
        this.cells = cells;
        this.level = level;
        this.floor = bounds[0];
        this.ceil = bounds[1];
    }

    public boolean is(int cell) {
        return segment[cell] >= 0;
    }

    public double x(int cell) {
        return point(cell, 0);
    }

    public double z(int cell) {
        return point(cell, 1);
    }

    /** The plan river's drawn half-width at a trunk cell's point (the width {@link #hold} keeps a floor for). */
    public double halfWidth(int cell) {
        double[] w = segments.get(segment[cell]).halfWidth();
        int k = Math.min(ContinentalPlan.PIECES - 1, (int) at[cell]);
        return w[k] + (w[k + 1] - w[k]) * (at[cell] - k);
    }

    private double point(int cell, int axis) {
        double[] p = segments.get(segment[cell]).path();
        int k = Math.min(ContinentalPlan.PIECES - 1, (int) at[cell]);
        return p[2 * k + axis] + (p[2 * k + 2 + axis] - p[2 * k + axis]) * (at[cell] - k);
    }

    /** The trunk cells of a region's grid (margin included). */
    public static Trunk of(RegionMaps m, WorldNoise wn) {
        return of(m, wn, null, null);
    }

    /** With the region's rocks ({@link RockField#columns}): valley sides in hard rock may stand as canyon walls. */
    static Trunk of(RegionMaps m, WorldNoise wn, RockField rf, double[] rocks) {
        double ext = (double) m.n * m.cellSize;
        Trunk t = build(ContinentalPlan.segmentsNear(wn::plan, m.originX, m.originZ, m.originX + ext, m.originZ + ext),
                m.n, m.originX, m.originZ, m.cellSize, rf, rocks);
        t.beyond = (i, j) -> Terrain.heightAt(wn, wn.settings, m.originX + (i + 0.5) * m.cellSize, m.originZ + (j + 0.5) * m.cellSize, 0);
        return t;
    }

    static Trunk build(List<ContinentalPlan.Segment> segs, int n, double originX, double originZ, int cs) {
        return build(segs, n, originX, originZ, cs, null, null);
    }

    /**
     * Where rivers share a cell (a confluence, a tight bend) the pass with the lowest planned level, then the shortest
     * way to the river's end, owns it. Both only fall downstream, so following {@link #next} never comes back.
     */
    static Trunk build(List<ContinentalPlan.Segment> segs, int n, double originX, double originZ, int cs, RockField rf, double[] rocks) {
        int[] segment = new int[n * n], next = new int[n * n];
        float[] at = new float[n * n];
        double[] level = new double[n * n], toEnd = new double[n * n];
        java.util.Arrays.fill(segment, -1);
        java.util.Arrays.fill(next, -1);
        int count = 0;
        double[] toEndOf = toEnds(segs);
        for (int s = 0; s < segs.size(); s++) {
            ContinentalPlan.Segment sg = segs.get(s);
            double[] p = sg.path();
            int run = -1; // the cell the path is in, and its path point closest to the cell centre
            double runAt = 0, runD = Double.MAX_VALUE, lv = 0, rest = 0, left = sg.length();
            for (int k = 0; k < ContinentalPlan.PIECES; k++) {
                double dx = p[2 * k + 2] - p[2 * k], dz = p[2 * k + 3] - p[2 * k + 1], len = Math.hypot(dx, dz);
                int steps = Math.max(1, (int) Math.ceil(len * SAMPLES / cs)), last = k == ContinentalPlan.PIECES - 1 ? steps : steps - 1;
                for (int q = 0; q <= last; q++) {
                    double t = (double) q / steps, x = p[2 * k] + dx * t, z = p[2 * k + 1] + dz * t;
                    int i = (int) Math.floor((x - originX) / cs), j = (int) Math.floor((z - originZ) / cs);
                    int c = i < 0 || j < 0 || i >= n || j >= n ? -1 : j * n + i;
                    if (c != run) {
                        count += claim(segment, next, at, level, toEnd, run, c, s, runAt, lv, rest);
                        run = c;
                        runD = Double.MAX_VALUE;
                    }
                    lv = sg.waterLevelAt(k + t);
                    rest = toEndOf[s] + left - len * t;
                    double d = Math.hypot(x - originX - (i + 0.5) * cs, z - originZ - (j + 0.5) * cs);
                    if (d < runD) { runD = d; runAt = k + t; }
                }
                left -= len;
            }
            // The next segment starts in this cell and goes on from it: let it own the cell, whatever the rounding.
            count += claim(segment, next, at, level, toEnd, run, -1, s, runAt, lv, rest > 0 ? rest + 1e-3 : rest);
        }
        Integer[] order = new Integer[count];
        for (int c = 0, o = 0; c < n * n; c++) if (segment[c] >= 0) order[o++] = c;
        java.util.Arrays.sort(order, (a, b) -> {
            int v = Double.compare(level[b], level[a]);
            return v != 0 ? v : (v = Double.compare(toEnd[b], toEnd[a])) != 0 ? v : Integer.compare(a, b);
        });
        int[] cells = new int[count];
        for (int o = 0; o < count; o++) cells[o] = order[o];
        // The level at the cell's own point, not where the path leaves the cell.
        for (int c : cells) level[c] = segs.get(segment[c]).waterLevelAt(at[c]);
        return new Trunk(segs, segment, next, at, cells, level, floors(segs, n, originX, originZ, cs, rf, rocks));
    }

    /**
     * Per segment: way from its end to the river's end. A river that goes on in the next plan tile ({@link PlanGates}) is
     * counted there from its start, so the rest of it is added here: else the tile's last segment, "at its end", took the
     * cells it shares with the river's next stretch and the river stopped at the border.
     */
    private static double[] toEnds(List<ContinentalPlan.Segment> segs) {
        record Id(int tx, int tz, int id) {}
        record Node(double x, double z) {}
        java.util.Map<Id, Integer> byId = new java.util.HashMap<>();
        java.util.Map<Node, Integer> byStart = new java.util.HashMap<>();
        for (int s = 0; s < segs.size(); s++) {
            ContinentalPlan.Segment g = segs.get(s);
            byId.put(new Id(g.tx(), g.tz(), g.id()), s);
            byStart.put(new Node(g.ax(), g.az()), s);
        }
        double[] rest = new double[segs.size()];
        for (int s = 0; s < rest.length; s++) {
            rest[s] = segs.get(s).toEnd();
            ContinentalPlan.Segment g = segs.get(s);
            for (int hop = 0; hop < rest.length; hop++) { // bounded: rivers of tiles that disagree could run in a ring
                Integer nx = g.next() >= 0 ? byId.get(new Id(g.tx(), g.tz(), g.next())) : byStart.get(new Node(g.bx(), g.bz()));
                if (nx == null) break;
                ContinentalPlan.Segment to = segs.get(nx);
                if (g.next() < 0) rest[s] += to.toEnd() + to.length();
                g = to;
            }
        }
        return rest;
    }

    private static int claim(int[] segment, int[] next, float[] at, double[] level, double[] toEnd, int c, int nx, int s, double pos, double lv, double rest) {
        if (c < 0) return 0;
        boolean fresh = segment[c] < 0;
        if (!fresh && (lv > level[c] || (lv == level[c] && rest >= toEnd[c]))) return 0;
        segment[c] = s;
        next[c] = nx;
        at[c] = (float) pos;
        level[c] = lv;
        toEnd[c] = rest;
        return fresh ? 1 : 0;
    }

    /**
     * A plan river cell with less flow than this has no river of its own (see {@link #dry}): a tenth of the smallest plan
     * river's. Not a share of the planned flow, that dropped real rivers far smaller than planned (seed 42 (9328,12432)).
     */
    public static volatile double DRY_FLOW = ContinentalPlan.MAJOR_FLOW * 25 / 10;

    /**
     * Plan river cells the region's water doesn't run through: the head of a plan river whose valley joins it further
     * down, or a stretch of land behind an arm of the sea the river already ended in. Drawn at the plan's width with the
     * depth of their own trickle they were round shelves 1-2 blocks deep beside the real river (seed 8675309
     * (40300,38770), G1.5.5.23.2). Cells with {@link #unknownFlow} count as rivers.
     */
    boolean[] dry(RegionMaps m) {
        boolean[] open = unknownFlow(m), dry = new boolean[m.n * m.n];
        for (int c : cells) dry[c] = !open[c] && m.flow[c] < DRY_FLOW;
        return dry;
    }

    /** Cells downstream of the grid's edge: water can come in over it, so the region doesn't know their flow in full. */
    static boolean[] unknownFlow(RegionMaps m) {
        int n = m.n;
        boolean[] open = new boolean[n * n];
        for (int a = 1; a < n - 1; a++) {
            for (int c : new int[]{n + a, (n - 2) * n + a, a * n + 1, a * n + n - 2}) {
                for (int q = c; q >= 0 && !open[q]; q = m.receiver[q]) open[q] = true;
            }
        }
        return open;
    }

    /** Streams lose their meander warp over this many cells toward a trunk cell (its path is already warped). */
    static final int CALM_CELLS = 5;

    /**
     * Share of the meander warp a region river keeps: none on a trunk cell, all of it {@link #CALM_CELLS} away. The warp
     * moves a river up to 58 blocks off its cells; next to a plan river, drawn on its own cells, that crossed the two.
     */
    Rivers.Ground meanderShare(RegionMaps m) {
        int n = m.n;
        float[] dist = new float[n * n];
        java.util.Arrays.fill(dist, CALM_CELLS);
        for (int c : cells) {
            int ci = c % n, cj = c / n;
            for (int j = Math.max(0, cj - CALM_CELLS); j <= Math.min(n - 1, cj + CALM_CELLS); j++) {
                for (int i = Math.max(0, ci - CALM_CELLS); i <= Math.min(n - 1, ci + CALM_CELLS); i++) {
                    dist[j * n + i] = (float) Math.min(dist[j * n + i], Math.hypot(i - ci, j - cj));
                }
            }
        }
        return (x, z) -> {
            double gx = Grid.clamp((x - m.originX) / m.cellSize - 0.5, 0, n - 1.001), gz = Grid.clamp((z - m.originZ) / m.cellSize - 0.5, 0, n - 1.001);
            int i = (int) gx, j = (int) gz, c = j * n + i;
            double fx = gx - i, fz = gz - j;
            double top = dist[c] + (dist[c + 1] - dist[c]) * fx, bot = dist[c + n] + (dist[c + n + 1] - dist[c + n]) * fx;
            return Grid.smoothstep(0, CALM_CELLS, top + (bot - top) * fz);
        };
    }

    /** Around a plan river the ground is held this far beyond its channel, then may fall by {@link #BANK_FALL} per block. */
    private static final double BANK_FLAT = 48, BANK_FALL = 0.5, BANK_REACH = 160;

    /** Height of the ground beside plan river water at a level: 2 blocks above it, less near the sea. */
    static double groundAt(double level) {
        return level + Math.min(2, 0.5 + level / 2);
    }

    /**
     * The valley floor beside a plan river is flush with its banks out to this share of its half-width (the drawn channel's
     * ragged edge reaches 1.4 times out) plus {@link #VALLEY_PAD} blocks, then the ground may rise by {@link #VALLEY_RISE}
     * per block. Plan levels can lie well below the ground (up to {@link ContinentalPlan#PROFILE_CUT}): without this the
     * channel was drawn across steep hillside, in a V-shaped ravine with walls (seed 42 (19710, 13196)).
     */
    static volatile double VALLEY_WIDEN = 1.45, VALLEY_PAD = 16, VALLEY_RISE = 0.5;
    /** {@link #VALLEY_PAD} under canyon walls (hard rock, G1.9.15): a wider floor, so that no wall stands in the channel. */
    static final double CANYON_PAD = 40;

    /** {floor, ceiling} per cell, see {@link #hold}. */
    private static float[][] floors(List<ContinentalPlan.Segment> segs, int n, double originX, double originZ, int cs, RockField rf, double[] rocks) {
        float[] floor = new float[n * n], near = new float[n * n], ceil = new float[n * n];
        java.util.Arrays.fill(floor, Float.NEGATIVE_INFINITY);
        java.util.Arrays.fill(ceil, Float.POSITIVE_INFINITY);
        java.util.Arrays.fill(near, Float.POSITIVE_INFINITY);
        int step = ContinentalPlan.CARVE_STEP;
        List<GiantFalls.Face> faces = ContinentalPlan.faces(segs);
        for (ContinentalPlan.Segment sg : segs) {
            double[] p = sg.path();
            for (int k = 0; k < ContinentalPlan.PIECES; k += step) {
                double ax = p[2 * k], az = p[2 * k + 1], dx = p[2 * k + 2 * step] - ax, dz = p[2 * k + 2 * step + 1] - az, len2 = dx * dx + dz * dz;
                double flat = Math.max(sg.halfWidth()[k], sg.halfWidth()[k + step]) * RiverNetwork.EDGE_WIDEN + BANK_FLAT, reach = flat + BANK_REACH;
                boolean fjord = sg.fjord(k / step), gorge = sg.gorge()[k / step] && sg.gorge()[k / step + 1];
                double la = sg.waterLevel()[k / step], lb = sg.levelBefore(k / step);
                if (fjord) reach = Math.max(reach, Math.max(sg.trough()[k / step], sg.trough()[k / step + 1]) + BANK_REACH);
                int i0 = Math.max(0, (int) Math.floor((Math.min(ax, ax + dx) - reach - originX) / cs)), i1 = Math.min(n - 1, (int) Math.ceil((Math.max(ax, ax + dx) + reach - originX) / cs));
                int j0 = Math.max(0, (int) Math.floor((Math.min(az, az + dz) - reach - originZ) / cs)), j1 = Math.min(n - 1, (int) Math.ceil((Math.max(az, az + dz) + reach - originZ) / cs));
                for (int j = j0; j <= j1; j++) {
                    for (int i = i0; i <= i1; i++) {
                        double x = originX + (i + 0.5) * cs, z = originZ + (j + 0.5) * cs;
                        double t = len2 > 0 ? Grid.clamp(((x - ax) * dx + (z - az) * dz) / len2, 0, 1) : 0;
                        double d = Math.hypot(ax + dx * t - x, az + dz * t - z);
                        if (ContinentalPlan.parted(faces, la, lb, x, z)) continue;
                        int c = j * n + i;
                        double hw = Math.max(sg.halfWidth()[k], sg.halfWidth()[k + step]);
                        double lv = la + (lb - la) * t;
                        double hard = 0, off = d - hw * VALLEY_WIDEN;
                        // The rock is slow to read. It doesn't matter where the ceiling already lies lower than this river's could,
                        // which is lowest in the softest or in the hardest rock.
                        boolean lower = fjord || groundAt(lv) + Math.min(VALLEY_RISE * Math.max(0, off - VALLEY_PAD), ContinentalPlan.CANYON_RISE * Math.max(0, off - CANYON_PAD)) < ceil[c] + 0.01;
                        if (rf != null && lower) hard = rf.stands(rocks, c, lv);
                        double rise = gorge ? ContinentalPlan.CANYON_RISE : Grid.lerp(VALLEY_RISE, ContinentalPlan.CANYON_RISE, hard), pad = gorge ? VALLEY_PAD : Grid.lerp(VALLEY_PAD, CANYON_PAD, hard);
                        if (fjord) {
                            // The sea stands in the trough: no banks to hold, and the floor stays as deep as the ice cut it.
                            double w = Grid.lerp(sg.trough()[k / step], sg.trough()[k / step + 1], t);
                            ceil[c] = (float) Math.min(ceil[c], Fjords.profile(d, Grid.lerp(sg.bed()[k / step], sg.bed()[k / step + 1], t), w, hard));
                            if (d >= near[c]) continue;
                            near[c] = (float) d;
                            floor[c] = Float.NEGATIVE_INFINITY;
                            continue;
                        }
                        if (lower) ceil[c] = (float) Math.min(ceil[c], groundAt(lv) + rise * Math.max(0, d - hw * VALLEY_WIDEN - pad));
                        if (d >= reach || d >= near[c]) continue; // the nearest river decides
                        near[c] = (float) d;
                        // In a pool the ground lies under the water: the basin around it is a lake.
                        floor[c] = sg.pool()[k / step + (t < 0.5 ? 0 : 1)] ? Float.NEGATIVE_INFINITY
                                : (float) (groundAt(lv) - BANK_FALL * Math.max(0, d - flat));
                    }
                }
            }
        }
        return new float[][]{floor, ceil};
    }

    /**
     * Holds the ground to the plan rivers' water levels (G1.5.5.2.2): trunk cells lie just above the water, so streams
     * grade down to it, and the ground around them never falls below it, so the water stays in its banks. Nor does it stand
     * over the channel: a valley floor as wide as the drawn channel, then sides rising gently ({@link #VALLEY_RISE}).
     */
    void hold(float[] h) {
        for (int c = 0; c < h.length; c++) {
            if (ceil[c] <= 0) { // under the sea in a fjord
                h[c] = Math.min(h[c], ceil[c]);
                continue;
            }
            if (h[c] <= 0) continue;
            if (is(c)) h[c] = (float) (floor[c] == Float.NEGATIVE_INFINITY ? Math.min(h[c], groundAt(level[c])) : Math.max(floor[c], groundAt(level[c])));
            else h[c] = Math.max(floor[c], Math.min(h[c], ceil[c]));
        }
    }
}
