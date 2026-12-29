package com.earthterrain.gen.core;

import java.util.ArrayList;
import java.util.List;

/**
 * The continental drainage plan: base elevation at 256 blocks per cell over 65,536-block tiles, Priority-Flood drainage,
 * and the major rivers. Regions carve these rivers into their terrain before erosion, so big rivers are the same in
 * every region that sees them and cross region borders at the same points. Deterministic and immutable.
 */
public final class ContinentalPlan {
    public static final int CELL = 256;
    public static final int TILE_CELLS = 256;
    public static final int TILE_BLOCKS = CELL * TILE_CELLS;
    /** Cells per side of a tile's own grid: the tile and a ring of one cell of its neighbours, where its rivers leave ({@link PlanGates}). */
    static final int GRID = TILE_CELLS + 2;
    /** Upstream area (in plan cells) at which a river becomes part of the plan. */
    public static final double MAJOR_FLOW = 30;

    /** Straight pieces per plan segment (the meander warp bends the path between them); about 8 blocks each. */
    public static final int PIECES = 32;
    /** Valleys are carved along every CARVE_STEP-th point (coarse pieces are plenty for 32-block region cells). */
    public static final int CARVE_STEP = 4, CARVE_PIECES = PIECES / CARVE_STEP;

    /**
     * A plan river segment in block coordinates; heights are blocks above sea level. ha/hb are the plan's filled
     * heights; {@code path} holds the warped piece points (x0, z0, x1, z1, ...) and {@code carveLevel} the level regions
     * carve the valley floor to at every {@link #CARVE_STEP}-th point (from the terrain before erosion, solved over the
     * whole plan network so it never rises downstream). {@code waterLevel} is the river's water level at the same points,
     * the only one there is (G1.5.5.2.2): regions hold their ground to it, so every region and chunk agrees. {@code pool}
     * marks the points where it stands above the ground: the river fills a basin there, a lake. {@code halfWidth}
     * is the drawn half-width at each piece point, narrower where the water drops steeply. {@code id} is the
     * index in its tile's list and {@code next} the index of the segment it flows into (-1: sea or tile edge);
     * {@code toEnd} is the river distance from its end to the last segment's end. {@code bed} (0: none) is the floor an ice
     * stream cut below the sea at the carve points and {@code trough} its half-width: a fjord ({@link Fjords}). {@code fall} (or null) is a
     * giant waterfall at carve point {@link GiantFalls#AT}, where {@code waterLevel} is the water below it, and {@code gorge} marks the
     * carve points whose water a fall has worn down: a narrow valley.
     */
    public record Segment(int tx, int tz, int id, int next, double ax, double az, double bx, double bz, double ha, double hb, double flow,
                          double[] path, double[] carveLevel, double[] waterLevel, boolean[] pool, double[] halfWidth, double toEnd, double[] bed, double[] trough,
                          GiantFalls.Face fall, boolean[] gorge) {
        /** Is the stretch from carve point k to k + 1 a fjord? */
        public boolean fjord(int k) {
            return bed[k] < 0 && bed[k + 1] < 0;
        }

        /** Water level at the lower end of the stretch from carve point k to k + 1: above a giant fall that ends there. */
        public double levelBefore(int k) {
            return fall != null && k + 1 == GiantFalls.AT ? fall.top() : waterLevel[k + 1];
        }

        /** Water water level at a position along the path (0..{@link #PIECES}). */
        public double waterLevelAt(double at) {
            double q = at / CARVE_STEP;
            int k = Math.min(CARVE_PIECES - 1, (int) q);
            double a = waterLevel[k], b = levelBefore(k);
            // Exact at the ends: Trunk compares levels, and a rounding error would make a river seem to end at a node.
            return q - k >= 1 ? b : Math.max(Math.min(a, b), Math.min(Math.max(a, b), a + (b - a) * (q - k)));
        }

        /** The river as drawn: water level and half-width at every point of the path. */
        public Rivers.Channel channel() {
            double[] l = new double[PIECES + 1];
            for (int k = 0; k <= PIECES; k++) l[k] = waterLevelAt(k);
            return new Rivers.Channel(path, l, halfWidth);
        }

        public double length() {
            double l = 0;
            for (int k = 0; k < PIECES; k++) l += Math.hypot(path[2 * k + 2] - path[2 * k], path[2 * k + 3] - path[2 * k + 1]);
            return l;
        }

        public double valleyHalfWidth() {
            return Math.min(160, 24 + 2.5 * Math.sqrt(flow));
        }

        /** Region flow units (64 cells of 32 blocks, rain ~0.4) for this plan flow. */
        public double regionFlow() {
            return flow * 25;
        }

        /** Water channel half-width: mountain torrents are narrow, wide rivers only on gentle ground. */
        public double channelHalfWidth() {
            double len = Math.hypot(bx - ax, bz - az);
            double gradient = len > 0 ? Math.max(0, ha - hb) / len : 0;
            return Hydrology.riverWidth(regionFlow()) * Grid.clamp(1 - gradient * 8, 0.2, 1) / 2;
        }
    }

    public final int tx, tz;
    public final List<Segment> segments = new ArrayList<>();


    private ContinentalPlan(int tx, int tz) {
        this.tx = tx;
        this.tz = tz;
    }

    public static ContinentalPlan build(WorldNoise wn, GenSettings s, int tx, int tz) {
        ContinentalPlan p = new ContinentalPlan(tx, tz);
        int n = GRID;
        double ox = (double) tx * TILE_BLOCKS - CELL, oz = (double) tz * TILE_BLOCKS - CELL;
        PlanGates gates = new PlanGates(wn, s, tx, tz);
        float[] h = gates.height;
        Drainage d = Drainage.compute(gates.outlets, n);
        if (UNCROSS) d.uncross(n);
        float[] cellsOf = new float[n * n];
        for (int c = 0; c < n * n; c++) cellsOf[c] = PlanGates.ring(c) ? 0 : (float) (1 + gates.inFlow[c]);
        float[] flow = d.flow(h, cellsOf, 32); // area factor 1: flow counts plan cells
        int[] edgeOf = new int[n * n];
        java.util.Arrays.fill(edgeOf, -1);
        List<Integer> cellOf = new ArrayList<>();
        for (int c = 0; c < n * n; c++) {
            if (d.receiver[c] < 0 || h[c] <= 0 || flow[c] < MAJOR_FLOW) continue;
            edgeOf[c] = cellOf.size();
            cellOf.add(c);
        }
        int edges = cellOf.size(), kp = CARVE_PIECES + 1;
        int[] next = new int[edges];
        double[][] paths = new double[edges][];
        double[] fullHw = new double[edges];
        boolean[] atSea = new boolean[edges];
        double[] cap = new double[edges * kp], len = new double[edges * CARVE_PIECES];
        // Carve levels follow the terrain regions start from (before erosion) along the meandering path; regions then
        // carve their valleys down to these levels.
        Rivers.Ground ground = (x, z) -> Terrain.heightAt(wn, s, x, z, 0);
        java.util.stream.IntStream.range(0, edges).parallel().forEach(e -> {
            int c = cellOf.get(e), r = d.receiver[c];
            next[e] = edgeOf[r];
            double ax = ox + (c % n + 0.5) * CELL, az = oz + (c / n + 0.5) * CELL;
            double bx = ox + (r % n + 0.5) * CELL, bz = oz + (r / n + 0.5) * CELL;
            double[] path = Rivers.path(wn, ax, az, bx, bz, PIECES);
            paths[e] = path;
            Segment tmp = new Segment(tx, tz, e, next[e], ax, az, bx, bz, Math.max(1, d.filled[c]), Math.max(0, d.filled[r]), flow[c], path, null, null, null, null, 0, null, null, null, null);
            fullHw[e] = tmp.channelHalfWidth();
            double hw = fullHw[e] * 1.45, l = Math.hypot(bx - ax, bz - az);
            double ux = l > 0 ? (bx - ax) / l : 1, uz = l > 0 ? (bz - az) / l : 0;
            for (int k = 0; k <= CARVE_PIECES; k++) {
                int q = k * CARVE_STEP;
                cap[e * kp + k] = Rivers.channelLevel(ground, path[2 * q], path[2 * q + 1], ux, uz, hw);
                if (k < CARVE_PIECES) {
                    int q2 = q + CARVE_STEP;
                    len[e * CARVE_PIECES + k] = Math.hypot(path[2 * q2] - path[2 * q], path[2 * q2 + 1] - path[2 * q + 1]);
                }
            }
        });
        double[] lv = Rivers.solve(next, cap, len, CARVE_PIECES, Rivers.MAX_SLOPE, Rivers.MAX_CUT);
        boolean[] pool = new boolean[cap.length];
        for (int e = 0; e < edges; e++) if (next[e] < 0) atSea[e] = h[d.receiver[cellOf.get(e)]] <= 0;
        boolean[] gate = new boolean[edges];
        double[] beyond = new double[edges], start = new double[edges]; // levels at the tile's borders
        for (int e = 0; e < edges; e++) {
            int r = d.receiver[cellOf.get(e)];
            start[e] = gates.in[cellOf.get(e)];
            gate[e] = next[e] < 0 && !atSea[e] && !Double.isNaN(gates.out[r]);
            if (next[e] < 0 && !atSea[e]) beyond[e] = gate[e] ? gates.out[r] : landBeyond(wn, s, ox + (r % n + 0.5) * CELL, oz + (r / n + 0.5) * CELL, d.filled[r]);
        }
        Fjords fjords = new Fjords(wn, s, d, h, tx, tz, cellOf, edgeOf, next, atSea, paths, len);
        boolean[] mouth = new boolean[edges * kp]; // points brought down to where the sea begins
        double[] water = waterLevels(s, d, flow, edgeOf, next, atSea, beyond, gate, start, cap, len, pool, fjords, paths, fullHw, ground, mouth);
        for (int i = 0; i < lv.length; i++) if (fjords.bed[i] < 0) lv[i] = 0; else if (mouth[i]) lv[i] = Math.min(lv[i], water[i]);
        // Giant falls gather a river's drop in one place; the river is as wide there as its water makes it on level ground.
        double[] flowOf = new double[edges], full = new double[edges], old = water.clone();
        for (int e = 0; e < edges; e++) {
            flowOf[e] = flow[cellOf.get(e)];
            full[e] = GiantFalls.width(flowOf[e]);
        }
        GiantFalls.Found giants = GiantFalls.find(wn, s, next, paths, flowOf, len, water, pool, fjords.bed, start, full);
        for (int i = 0; i < lv.length; i++) if (giants.gorge()[i]) lv[i] = Math.min(lv[i], water[i]);
        double[][] widths = widths(next, old, len, fullHw);
        if (MEET) RiverLevels.narrow(next, paths, flowOf, len, old, widths);
        calmWidths(giants, next, water, len, full, widths);
        double[] toEnd = new double[edges];
        for (int c : d.order) { // downstream first
            int e = edgeOf[c];
            if (e < 0 || next[e] < 0) continue;
            double[] q = paths[next[e]];
            toEnd[e] = toEnd[next[e]];
            for (int k = 0; k < PIECES; k++) toEnd[e] += Math.hypot(q[2 * k + 2] - q[2 * k], q[2 * k + 3] - q[2 * k + 1]);
        }
        for (int e = 0; e < edges; e++) {
            int c = cellOf.get(e), r = d.receiver[c];
            double ax = ox + (c % n + 0.5) * CELL, az = oz + (c / n + 0.5) * CELL;
            double bx = ox + (r % n + 0.5) * CELL, bz = oz + (r / n + 0.5) * CELL;
            p.segments.add(new Segment(tx, tz, e, next[e], ax, az, bx, bz, Math.max(1, d.filled[c]), Math.max(0, d.filled[r]), flow[c], paths[e],
                    java.util.Arrays.copyOfRange(lv, e * kp, e * kp + kp), java.util.Arrays.copyOfRange(water, e * kp, e * kp + kp), java.util.Arrays.copyOfRange(pool, e * kp, e * kp + kp), widths[e], toEnd[e],
                    java.util.Arrays.copyOfRange(fjords.bed, e * kp, e * kp + kp), java.util.Arrays.copyOfRange(fjords.trough, e * kp, e * kp + kp),
                    giants.faces()[e], java.util.Arrays.copyOfRange(giants.gorge(), e * kp, e * kp + kp)));
        }
        return p;
    }

    /** Widths round the giant falls: the level water above the lip and the gorge's gentle bed carry the whole river. */
    private static void calmWidths(GiantFalls.Found giants, int[] next, double[] water, double[] len, double[] full, double[][] widths) {
        int kp = CARVE_PIECES + 1;
        for (int e = 0; e < next.length; e++) for (int k = 0; k <= PIECES; k++) {
            int i = e * kp + k / CARVE_STEP;
            boolean end = k == PIECES;
            if (!giants.calm()[i] && !giants.gorge()[i] || !end && k % CARVE_STEP > 0 && !giants.calm()[i + 1] && !giants.gorge()[i + 1]) continue;
            int q = Math.min(CARVE_PIECES - 1, k / CARVE_STEP);
            boolean fall = giants.faces()[e] != null;
            double sl = fall && q == GiantFalls.AT - 1 ? 0 : slope(water, len, e, q);
            if (k % CARVE_STEP == 0 && q > 0 && !(fall && q == GiantFalls.AT)) sl = Math.max(sl, slope(water, len, e, q - 1));
            double w = Math.min(full[e], WIDTH_DROP / Math.max(1e-6, sl));
            widths[e][k] = Math.max(widths[e][k], w);
        }
        // Into and out of that stretch the width changes over some way, and rivers meet at one width.
        for (int pass = 0; pass < 3; pass++) for (int e = 0; e < next.length; e++) {
            boolean near = false;
            for (int k = 0; k < kp; k++) near |= giants.calm()[e * kp + k] || giants.gorge()[e * kp + k];
            if (!near) continue;
            if (next[e] >= 0) widths[e][PIECES] = widths[next[e]][0] = Math.min(widths[e][PIECES], widths[next[e]][0]);
            for (int k = 1; k <= PIECES; k++) widths[e][k] = Math.min(widths[e][k], widths[e][k - 1] + 3);
            for (int k = PIECES - 1; k >= 0; k--) widths[e][k] = Math.min(widths[e][k], widths[e][k + 1] + 3);
        }
    }

    /** Drawn half-width of every river at every point of its path, at these water levels. */
    static double[][] widths(int[] next, double[] water, double[] len, double[] fullHw) {
        int edges = next.length;
        double[] nodeSlope = new double[edges]; // steepest piece meeting at each segment's start
        for (int e = 0; e < edges; e++) {
            nodeSlope[e] = Math.max(nodeSlope[e], slope(water, len, e, 0));
            if (next[e] >= 0) nodeSlope[next[e]] = Math.max(nodeSlope[next[e]], slope(water, len, e, CARVE_PIECES - 1));
        }
        double[][] out = new double[edges][PIECES + 1];
        for (int e = 0; e < edges; e++) {
            double[] hw = out[e];
            double hwEnd = next[e] >= 0 ? fullHw[next[e]] : fullHw[e]; // the width changes smoothly into the next segment's
            for (int k = 0; k <= PIECES; k++) {
                int q = k / CARVE_STEP;
                double sl = k == 0 ? nodeSlope[e] : k == PIECES ? (next[e] >= 0 ? nodeSlope[next[e]] : slope(water, len, e, CARVE_PIECES - 1))
                        : k % CARVE_STEP == 0 ? Math.max(slope(water, len, e, q - 1), slope(water, len, e, q)) : slope(water, len, e, q);
                double w = fullHw[e] + (hwEnd - fullHw[e]) * k / PIECES;
                hw[k] = Math.min(w, Math.max(1.5, Math.min(w * Rivers.steepNarrowing(sl), WIDTH_DROP / Math.max(1e-6, sl))));
            }
        }
        return out;
    }

    /** Switches for comparing maps: rivers never cross ({@link Drainage#uncross}), and share one level where they lie in one channel ({@link RiverLevels}). */
    public static volatile boolean UNCROSS = true, MEET = true;

    /** How strongly the plan rivers cut their profile smooth, relative to the regions' river carving (0: not at all). */
    public static volatile double PROFILE_CARVING = 3;

    /** Share of {@link #PROFILE_CARVING} where a plan river begins: a deep head would be a step for the streams feeding it. */
    public static volatile double HEAD_SHARE = 0.33;
    /**
     * A river is at most this many blocks of its own drop wide to each side: a wide river on a steep winding stretch lay
     * beside its own next bend, a few blocks lower, with a water step between them.
     */
    public static volatile double WIDTH_DROP = 1.5;
    /** Steepest plan river (blocks of drop per block), and the deepest it is cut further to stay under that. */
    public static volatile double PROFILE_SLOPE = 0.5, PROFILE_CUT = 40;

    /**
     * Water levels of the plan rivers: the ground along the paths, cut down where it rises downstream, then worn down as the regions' erosion would (the same
     * stream-power rule and passes, on the plan's network), so rivers fall gently instead of standing flat and then
     * dropping where the ground does; then solved so they never rise. At sea level at the lowest.
     */
    private static double[] waterLevels(GenSettings s, Drainage d, float[] flow, int[] edgeOf, int[] next, boolean[] atSea, double[] beyond, boolean[] gate, double[] start, double[] ground, double[] len, boolean[] pool, Fjords fjords, double[][] paths, double[] fullHw, Rivers.Ground land, boolean[] mouth) {
        int kp = CARVE_PIECES + 1;
        double[] cap = new double[ground.length];
        for (int i = 0; i < cap.length; i++) cap[i] = Math.max(0, ground[i]);
        for (int e = 0; e < next.length; e++) if (start[e] < cap[e * kp]) cap[e * kp] = start[e];
        // Where the next tile carries the river on, both know the level at the border.
        for (int e = 0; e < next.length; e++) if (gate[e]) cap[e * kp + CARVE_PIECES] = Math.min(cap[e * kp + CARVE_PIECES], beyond[e]);
        // Never rising: rims are cut down to the lowest ground upstream, before the wearing down smooths the drops.
        for (int q = d.order.length - 1; q >= 0; q--) { // upstream first
            int e = edgeOf[d.order[q]];
            if (e < 0) continue;
            int b = e * kp;
            for (int k = 1; k < kp; k++) cap[b + k] = Math.min(cap[b + k], cap[b + k - 1]);
            if (next[e] >= 0) cap[next[e] * kp] = Math.min(cap[next[e] * kp], cap[b + CARVE_PIECES]);
        }
        if (GRADED_MOUTHS) mouths(s, next, start, cap, paths, land, mouth);
        // A river that ends at the edge of its tile flows on over the land there: it stays up at that land (landBeyond).
        double[] end = new double[next.length];
        for (int c : d.order) { // downstream first
            int e = edgeOf[c];
            if (e < 0) continue;
            end[e] = next[e] >= 0 ? end[next[e]] : atSea[e] ? 0 : beyond[e];
            for (int k = 0; k < kp; k++) cap[e * kp + k] = Math.max(cap[e * kp + k], end[e]);
        }
        double[] unworn = cap.clone();
        wearDown(s, d, flow, edgeOf, next, cap, len, null);
        // Ice cuts the last stretch of a glaciated valley below the sea; the river then wears down to the fjord's head.
        if (fjords.cut(ground, cap)) {
            for (int i = 0; i < cap.length; i++) if (fjords.bed[i] < 0) cap[i] = 0;
            boolean[] above = new boolean[next.length]; // only rivers that run into a fjord
            for (int c : d.order) { // downstream first
                int e = edgeOf[c];
                if (e < 0) continue;
                above[e] = next[e] >= 0 && above[next[e]];
                for (int k = 0; k < kp; k++) above[e] |= fjords.bed[e * kp + k] < 0;
            }
            if (GRADED_MOUTHS) {
                Rivers.Ground trough = fjords.water();
                int cs = s.cellSize();
                for (int q = d.order.length - 1; q >= 0; q--) { // upstream first
                    int e = edgeOf[d.order[q]];
                    if (e < 0 || !above[e]) continue;
                    for (int k = 0; k < kp; k++) {
                        int i = e * kp + k;
                        if (cap[i] <= 0 || k == 0 && !Double.isNaN(start[e])) continue;
                        double x = paths[e][2 * k * CARVE_STEP], z = paths[e][2 * k * CARVE_STEP + 1];
                        if (k > 0 && cap[i - 1] <= 0 || trough.at((Math.floor(x / cs) + 0.5) * cs, (Math.floor(z / cs) + 0.5) * cs) <= 0) {
                            cap[i] = 0;
                            mouth[i] = true;
                        }
                    }
                    if (next[e] >= 0) cap[next[e] * kp] = Math.min(cap[next[e] * kp], cap[e * kp + CARVE_PIECES]);
                }
                for (int e = 0; e < next.length; e++) if (next[e] >= 0) cap[e * kp + CARVE_PIECES] = cap[next[e] * kp];
                mouths(s, next, start, cap, paths, trough, mouth);
                for (int i = 0; i < cap.length; i++) if (mouth[i]) unworn[i] = Math.min(unworn[i], cap[i]); // nor does holdStarts lift the river there
            }
            wearDown(s, d, flow, edgeOf, next, cap, len, above);
        }
        for (int i = 0; i < cap.length; i++) pool[i] = cap[i] > Math.max(0, ground[i]) + 1;
        double[] water = Rivers.solve(next, cap, len, CARVE_PIECES, PROFILE_SLOPE, PROFILE_CUT, pool);
        holdStarts(d, edgeOf, next, start, unworn, len, water, fjords);
        if (MEET) {
            double[] low = new double[water.length]; // the levels the next tiles know at the borders stay
            for (int e = 0; e < next.length; e++) {
                java.util.Arrays.fill(low, e * kp, e * kp + kp, end[e]);
                if (!Double.isNaN(start[e])) low[e * kp] = Math.max(end[e], Math.min(start[e], water[e * kp]));
            }
            double[] flowOf = new double[next.length];
            for (int c = 0; c < edgeOf.length; c++) if (edgeOf[c] >= 0) flowOf[edgeOf[c]] = flow[c];
            for (boolean b : mouth) if (b) { // a river held up from the next tile comes down to its mouth no steeper than any
                RiverLevels.settle(d, edgeOf, next, len, water, low, water.clone());
                break;
            }
            RiverLevels.bends(d, edgeOf, next, paths, len, water, low);
            RiverLevels.meet(d, edgeOf, next, paths, fullHw, flowOf, len, water, low);
            for (int i = 0; i < pool.length; i++) pool[i] &= water[i] > Math.max(0, ground[i]) + 1;
        }
        for (int i = 0; i < water.length; i++) water[i] = reach(water[i]);
        return water;
    }

    /** Switch for comparing: rivers are down at sea level where the sea begins ({@link #mouths}). */
    public static volatile boolean GRADED_MOUTHS = true;

    /**
     * On a steep coast the sea can begin between two carve points, a river's last one on land and its first one at sea level: its level ran straight from
     * the one to the other and was still high up where the regions' sea began. The river ended there on top of its own bank, a dry gap before the water. The
     * last point on land comes down so far that the water is within a block of the sea there, and the river wears down to it like to any mouth.
     * The same at the round head of a fjord ({@link Fjords#water}), which reaches back over the river's last stretch: 16 blocks up at seed 777
     * (4738,50094), G1.9.15.2.14.
     */
    private static void mouths(GenSettings s, int[] next, double[] start, double[] cap, double[][] paths, Rivers.Ground land, boolean[] mouth) {
        int kp = CARVE_PIECES + 1, cs = s.cellSize();
        for (int e = 0; e < next.length; e++) for (int k = 0; k < CARVE_PIECES; k++) {
            int i = e * kp + k;
            if (cap[i] <= 1 || cap[i + 1] > 0 || k == 0 && !Double.isNaN(start[e])) continue;
            for (int q = 1; q < CARVE_STEP; q++) {
                double x = paths[e][2 * (k * CARVE_STEP + q)], z = paths[e][2 * (k * CARVE_STEP + q) + 1];
                // The regions' sea is made of whole cells.
                if (land.at((Math.floor(x / cs) + 0.5) * cs, (Math.floor(z / cs) + 0.5) * cs) > 0) continue;
                double most = (double) CARVE_STEP / (CARVE_STEP - q);
                if (cap[i] > most) {
                    cap[i] = most;
                    mouth[i] = true;
                    if (k == 0) for (int f = 0; f < next.length; f++) if (next[f] == e) cap[f * kp + CARVE_PIECES] = most;
                }
                break;
            }
        }
    }

    /** Fall per block, away from the border, of the level a river coming in from the next tile is held at ({@link #holdStarts}). */
    private static final double START_FALL = 0.05;

    /**
     * A river from the next tile starts at the level that tile ends it at ({@link PlanGates}). Worn down with only this tile's
     * rivers it could lie a little lower there, a step in the water; it comes down to its own level over the first stretch,
     * above the ground only where that falls away at once, and the streams joining there end at the raised level.
     */
    private static void holdStarts(Drainage d, int[] edgeOf, int[] next, double[] start, double[] unworn, double[] len, double[] water, Fjords fjords) {
        int kp = CARVE_PIECES + 1;
        boolean any = false;
        for (int from = 0; from < next.length; from++) {
            if (Double.isNaN(start[from])) continue;
            double hold = start[from], steep = hold; // at least the steepest a plan river may fall, also over lower ground
            boolean on = true;
            for (int e = from; e >= 0 && on; e = next[e]) {
                for (int k = 0; k < CARVE_PIECES && on; k++) {
                    int i = e * kp + k;
                    on = hold > water[i] && fjords.bed[i] >= 0;
                    if (!on) break;
                    water[i] = Math.max(water[i], Math.min(Math.max(unworn[i], steep), hold));
                    any = true;
                    hold -= START_FALL * len[e * CARVE_PIECES + k];
                    steep -= PROFILE_SLOPE * len[e * CARVE_PIECES + k];
                }
            }
        }
        if (!any) return;
        for (int c : d.order) { // downstream first
            int e = edgeOf[c];
            if (e < 0 || next[e] < 0) continue;
            double end = water[next[e] * kp];
            for (int k = 0; k < CARVE_PIECES; k++) water[e * kp + k] = Math.max(water[e * kp + k], end);
            water[e * kp + CARVE_PIECES] = end;
        }
    }

    /**
     * Height of one rapid of the plan rivers (0: none), see {@link #reach}.
     */
    public static volatile int RAPID = 3;

    /**
     * The level of the flat reach a river at this level belongs to: long level water with a rapid of {@link #RAPID} blocks between
     * one reach and the next, instead of single 1-block steps all along (boats, G1.9.15.2.2). Only ever lower (less than one rapid),
     * so no water rises over its banks; the same rounding everywhere, so rivers still meet at one level and never rise downstream.
     * Half a block above a whole one, so the water's top block never wavers between two.
     */
    static double reach(double level) {
        return RAPID <= 0 || level <= 0.5 ? level : Math.floor((level - 0.5) / RAPID) * RAPID + 0.5;
    }

    /** How many plan cells a river leaving its tile is followed downhill over the land beyond (see {@link #landBeyond}). */
    static final int BEYOND_STEPS = 8;

    /**
     * The level a river leaving its tile at the edge cell (x, z) ends at: it flows on downhill over the land beyond, to the
     * lowest ground it reaches within {@link #BEYOND_STEPS} cells, never above the edge cell's height. It used to stay at the
     * edge cell's height, so the plan held it level, as a pool, all the way back up: a wide river stood flat at y 141 for over
     * 1,000 blocks while the land beside it fell to a lake at y 121 (seed -2581685313789953974 (11392,-128), G1.5.5.29).
     * Not the spill height of the unworn ground (a Priority-Flood round the cell gave 80 there, the edge height itself): the
     * regions' erosion cuts such sills, and the plan, whose flow starts again at the tile edge, can't wear them down. Where a
     * lake does stand above the end, the lake holds the river up to its surface ({@code RiverNetwork.backwater}).
     * Uses only the ground, the same for every tile.
     */
    static double landBeyond(WorldNoise wn, GenSettings s, double x, double z, double edge) {
        double low = edge;
        for (int step = 0; step < BEYOND_STEPS && low > 0; step++) {
            double bx = x, bz = z, best = low;
            for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
                if (dx == 0 && dz == 0) continue;
                double g = Terrain.heightAt(wn, s, x + dx * CELL, z + dz * CELL, 0);
                if (g < best) { best = g; bx = x + dx * CELL; bz = z + dz * CELL; }
            }
            if (best >= low) break;
            low = best; x = bx; z = bz;
        }
        return Math.max(0, low - 1);
    }

    /** Stream-power factor of a plan river with this flow in one erosion pass. */
    static double wear(double carving, double flow) {
        return carving * (HEAD_SHARE + (1 - HEAD_SHARE) * Grid.smoothstep(MAJOR_FLOW, 5 * MAJOR_FLOW, flow)) * Math.sqrt(flow * 25) * 32;
    }

    private static void wearDown(GenSettings s, Drainage d, float[] flow, int[] edgeOf, int[] next, double[] cap, double[] len, boolean[] only) {
        int kp = CARVE_PIECES + 1;
        double carving = PROFILE_CARVING * s.riverCarving();
        for (int pass = 0; pass < s.erosionPasses(); pass++) {
            for (int c : d.order) { // downstream first
                int e = edgeOf[c];
                if (e < 0 || only != null && !only[e]) continue;
                int b = e * kp;
                if (next[e] >= 0) cap[b + CARVE_PIECES] = cap[next[e] * kp];
                double f = wear(carving, flow[c]);
                for (int k = CARVE_PIECES - 1; k >= 0; k--) {
                    double l = cap[b + k], down = cap[b + k + 1], g = f / Math.max(1, len[e * CARVE_PIECES + k]);
                    if (l > down) cap[b + k] = (l + g * down) / (1 + g);
                }
            }
        }
    }

    /** Rise per block of a plan river's valley sides in soft rock and in hard rock. */
    static final double SOFT_RISE = 0.25, CANYON_RISE = 1.1;

    private static double slope(double[] level, double[] len, int e, int k) {
        int o = e * (CARVE_PIECES + 1) + k;
        return Math.max(0, level[o] - level[o + 1]) / Math.max(1, len[e * CARVE_PIECES + k]);
    }

    /**
     * Lowers h toward the plan rivers' valleys along their meandering paths: a flat floor 2 blocks above the planned water
     * level, then sides as steep as their rock stands ({@link RockField#stands}): 1:4 in soft rock, {@link #CANYON_RISE} in
     * hard rock, which makes canyons and gorges (G1.9.15). h is a region grid with the given origin and cell size;
     * without rocks every side is soft.
     */
    static void carve(List<Segment> segs, float[] h, int n, double originX, double originZ, int cellSize, RockField rf, double[] rocks) {
        List<GiantFalls.Face> faces = faces(segs);
        for (Segment sg : segs) {
            double wide = sg.valleyHalfWidth();
            double reach = wide + 600;
            double[] p = sg.path;
            for (int k = 0; k < CARVE_PIECES; k++) {
                int q = k * CARVE_STEP, q2 = q + CARVE_STEP;
                double ax = p[2 * q], az = p[2 * q + 1], bx = p[2 * q2], bz = p[2 * q2 + 1];
                double la = Math.max(sg.carveLevel[k], sg.waterLevel[k]), lb = Math.max(sg.carveLevel[k + 1], sg.levelBefore(k));
                boolean gorge = sg.gorge[k] && sg.gorge[k + 1];
                double hw = gorge ? Math.min(wide, Math.max(sg.halfWidth[q], sg.halfWidth[q2]) + 20) : wide;
                double minX = Math.min(ax, bx) - reach, maxX = Math.max(ax, bx) + reach;
                double minZ = Math.min(az, bz) - reach, maxZ = Math.max(az, bz) + reach;
                int i0 = Math.max(0, (int) Math.floor((minX - originX) / cellSize)), i1 = Math.min(n - 1, (int) Math.ceil((maxX - originX) / cellSize));
                int j0 = Math.max(0, (int) Math.floor((minZ - originZ) / cellSize)), j1 = Math.min(n - 1, (int) Math.ceil((maxZ - originZ) / cellSize));
                if (i0 > i1 || j0 > j1) continue;
                double dx = bx - ax, dz = bz - az, len2 = dx * dx + dz * dz;
                for (int j = j0; j <= j1; j++) {
                    for (int i = i0; i <= i1; i++) {
                        int c = j * n + i;
                        if (h[c] <= 0 && !sg.fjord(k)) continue;
                        double px = originX + (i + 0.5) * cellSize, pz = originZ + (j + 0.5) * cellSize;
                        double t = len2 > 0 ? Grid.clamp(((px - ax) * dx + (pz - az) * dz) / len2, 0, 1) : 0;
                        double qx = ax + dx * t - px, qz = az + dz * t - pz;
                        double dist = Math.sqrt(qx * qx + qz * qz);
                        if (dist > reach || parted(faces, la, lb, px, pz)) continue;
                        if (sg.fjord(k)) {
                            double w = Grid.lerp(sg.trough[k], sg.trough[k + 1], t);
                            double side = Fjords.profile(dist, Grid.lerp(sg.bed[k], sg.bed[k + 1], t), w, h[c] > 0 && rf != null ? rf.stands(rocks, c, 0) : 0);
                            if (h[c] > side) h[c] = (float) side;
                            continue;
                        }
                        double floor = Math.max(0, la + (lb - la) * t) + 2;
                        double limit = floor + Math.max(0, dist - hw) * (gorge ? CANYON_RISE : SOFT_RISE);
                        if (h[c] > limit && rf != null && dist > hw && !gorge) {
                            limit = floor + (dist - hw) * Grid.lerp(SOFT_RISE, CANYON_RISE, rf.stands(rocks, c, floor));
                        }
                        if (h[c] > limit) h[c] = (float) limit;
                    }
                }
            }
        }
    }

    /** The giant falls on these rivers. */
    static List<GiantFalls.Face> faces(List<Segment> segs) {
        List<GiantFalls.Face> out = new ArrayList<>();
        for (Segment sg : segs) if (sg.fall != null) out.add(sg.fall);
        return out;
    }

    /** Whether the face of a giant fall lies between a point and the river piece with these levels. */
    static boolean parted(List<GiantFalls.Face> faces, double la, double lb, double x, double z) {
        for (GiantFalls.Face f : faces) if (f.parts(la, lb, x, z)) return true;
        return false;
    }

    /** All plan segments that can affect the given block rectangle (tiles are cached by the caller). */
    public interface Source {
        ContinentalPlan tile(int tx, int tz);
    }

    public static List<Segment> segmentsNear(Source src, double minX, double minZ, double maxX, double maxZ) {
        double pad = 800;
        int tx0 = (int) Math.floorDiv((long) Math.floor(minX - pad), TILE_BLOCKS);
        int tx1 = (int) Math.floorDiv((long) Math.floor(maxX + pad), TILE_BLOCKS);
        int tz0 = (int) Math.floorDiv((long) Math.floor(minZ - pad), TILE_BLOCKS);
        int tz1 = (int) Math.floorDiv((long) Math.floor(maxZ + pad), TILE_BLOCKS);
        List<Segment> out = new ArrayList<>();
        for (int tz = tz0; tz <= tz1; tz++) {
            for (int tx = tx0; tx <= tx1; tx++) {
                for (Segment sg : src.tile(tx, tz).segments) {
                    if (Math.max(sg.ax, sg.bx) < minX - pad || Math.min(sg.ax, sg.bx) > maxX + pad) continue;
                    if (Math.max(sg.az, sg.bz) < minZ - pad || Math.min(sg.az, sg.bz) > maxZ + pad) continue;
                    out.add(sg);
                }
            }
        }
        return out;
    }
}
