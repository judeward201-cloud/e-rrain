package com.earthterrain.gen.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Vertical waterfalls on side streams and headwaters (G1.9.15.2.1). Nothing is placed: a stream that leaves hard rock for
 * softer rock wears the soft rock down faster, so its bed there grades gently up from further down, and all the height
 * that is left is one drop at the edge of the hard rock. The stream below the drop lies in a short gorge that runs out where
 * the gentle bed meets the old one; above it the hard rock holds the stream nearly flat. Plan rivers and wide streams have none
 * (they are boated).
 *
 * <p>Staircase falls (G1.9.15.2.10): where the rock the drop cuts through has hard beds with softer ones between them, or the stream meets such beds
 * right below it, each hard bed holds a shelf of its own. The stream then comes down in several falls, each over the edge of one bed into a
 * pool on the next. Rock without such beds (basement, or one thick bed) keeps its single drop.
 */
public final class Falls {
    /** Debug switch for comparisons; always true in game. */
    public static volatile boolean ENABLED = true;
    /** Debug switch for comparisons: falls come down over the hard beds in steps (G1.9.15.2.10); always true in game. */
    public static volatile boolean STAIRS = true;
    /** For tools: told why each fall got the steps it has, or null. */
    public static volatile java.util.function.Consumer<String> WHY;

    /** Hardness of the lip at least, and how many times harder it is than the rock the stream runs into. */
    static final double LIP_HARDNESS = 1.05, CONTRAST = 1.4;
    /** Lowest drop, in blocks, and the highest: that of the widest stream here from endlessly hard into soft rock. */
    public static final double MIN_DROP = 5, MAX_DROP = 36;
    /** Share of the drop the smallest trickle can wear out; a stream {@link #STRONG} to a side all of it. */
    static final double TRICKLE = 0.4, STRONG = 5.5;
    /** Widest stream (half-width) that has falls. */
    public static final double MAX_HALF_WIDTH = 7;
    /** Fall per block of the bed in the gorge and over the hard rock, and the longest gorge. */
    static final double BED = 0.05, GORGE = 110;
    /** Nearly flat water above the lip: over at most this many blocks, cut in at most this deep. */
    static final double FLAT = 28, FLAT_CUT = 8;
    /** Where the ground above the edge is too steep for this many blocks of flat water, the stream has no fall but a cascade. */
    static final double FLAT_LEAST = 9;
    /** Steepest the stream may come down to that flat water (blocks per block), looked at this far up. */
    static final double STEEPEST = 0.9, STEEP_REACH = 60;
    /** A side stream joining in the gorge is lowered by at most this much (as {@link Rivers#MAX_CUT}). */
    static final double JOIN_CUT = 8;
    /** Staircase falls: lowest step, how many times harder a bed must be than what lies on it to hold a ledge, and its least thickness in blocks. */
    public static final double MIN_STEP = 4;
    static final double LEDGE_CONTRAST = 1.3;
    static final int LEDGE_THICK = 3;
    /** How deep a shelf may be worn into its bed. */
    static final int WORN_IN = 6;
    /** Longest shelf between two steps (longer ones are falls of their own), and how far off the same bed may lie at its other end. */
    static final double SHELF = 45, LEDGE_OFF = 3;

    /**
     * One fall. (x, z): middle of the lip, (ux, uz): downstream; top and foot: water levels above and below; pool: half-width
     * and depth of the plunge pool; cell: the global cell of its edge (see {@link #key}), k: the point on it; above, below: cells of
     * the stream right above and below that edge; step: 0 for a single fall or the top one of a staircase, then 1, 2, ... downstream;
     * giant: the plan's giant fall ({@link GiantFalls}), or null for a side stream's.
     */
    public record Fall(double x, double z, double ux, double uz, double top, double foot, double halfWidth, double pool, double poolDepth,
                       double poolX, double poolZ, long cell, int k, long[] above, long[] below, int step, GiantFalls.Face giant) {
        /** How far the fall's face reaches (full strength, and where it is gone). */
        public double near() { return giant != null ? 2.2 * (top - foot) + pool : 1.5 * (top - foot) + pool; }
        public double far() { return giant != null ? 1.35 * near() : 1.6 * near(); }

        /** How far (blocks) a point lies downstream of the fall's face, a shallow horseshoe round the pool; negative: above it. */
        public double beyond(double px, double pz) {
            if (giant != null) return giant.beyond(px, pz);
            double dx = px - x, dz = pz - z, b = Math.abs(dx * uz - dz * ux);
            return dx * ux + dz * uz - Math.min(b * b / (2 * pool), 0.5 * b);
        }

        /** Side of a river piece: 1 above the fall, -1 below it, 0 another stream. */
        public int side(long c, int piece) {
            if (c == cell) return piece < k ? 1 : -1;
            for (long a : above) if (a == c) return 1;
            for (long b : below) if (b == c) return -1;
            return 0;
        }
    }

    public static long key(int gi, int gj) {
        return ((long) gi << 32) ^ (gj & 0xFFFFFFFFL);
    }

    private static final int PIECES = RiverNetwork.PIECES, KP = PIECES + 1;

    /** down, dist: points below the lip and how far; steps: the lower falls of a staircase; level: water level below the falls at each point of down. */
    private record Plan(int edge, int k, double top, double foot, List<int[]> down, List<Double> dist, List<Step> steps, double[] level) {}

    /** A lower fall of a staircase, at point {@code at} of {@link Plan#down}, and the water level at its lip. */
    private record Step(int at, double top) {}

    private final RegionMaps m;
    private final RiverNetwork net;
    private final int[] next, up;
    private final double[] cap, len, lv;
    private final boolean[] held;
    private final double[] hard;
    private final RockField rf;
    private final int[] joins;
    private final List<Plan> plans = new ArrayList<>();
    /** Per point: the water level at the top of a fall there, or NaN. */
    final double[] lip;

    /** Finds the falls from the levels {@code lv} solved without them and lowers {@code cap} for them. {@code held}: points at a fixed level (lakes, plan rivers). */
    Falls(RegionMaps m, WorldNoise wn, RiverNetwork net, int[] next, double[] cap, double[] len, double[] lv, boolean[] held, double[] lakeBeside) {
        this.m = m; this.net = net; this.next = next; this.cap = cap; this.len = len; this.lv = lv;
        this.held = held.clone();
        for (int i = 0; i < held.length; i++) this.held[i] |= !Double.isNaN(lakeBeside[i]);
        lip = new double[cap.length];
        java.util.Arrays.fill(lip, Double.NaN);
        up = RiverNetwork.mainUpstream(m, net);
        joins = new int[next.length];
        for (int n : next) if (n >= 0) joins[n]++;
        hard = new double[cap.length];
        java.util.Arrays.fill(hard, Double.NaN);
        rf = new RockField(wn);
        for (int e = 0; e < next.length; e++) {
            if (!own(e)) continue;
            for (int k = 0; k < KP; k++) {
                rf.columnAt((int) Math.floor(net.path[2 * (e * KP + k)]), (int) Math.floor(net.path[2 * (e * KP + k) + 1]));
                hard[e * KP + k] = rf.hardness(lv[e * KP + k] - 2);
            }
        }
        List<Plan> found = new ArrayList<>();
        for (int e = 0; e < next.length; e++) {
            if (!own(e)) continue;
            for (int k = 1; k < PIECES; k++) {
                Plan p = plan(e, k);
                if (p != null) found.add(p);
            }
        }
        found.sort((a, b) -> {
            int c = Double.compare(b.top - b.foot, a.top - a.foot);
            return c != 0 ? c : a.edge != b.edge ? Integer.compare(net.cellOfEdge[a.edge], net.cellOfEdge[b.edge]) : Integer.compare(a.k, b.k);
        });
        boolean[] used = new boolean[cap.length];
        for (Plan p : found) cut(p, used);
    }

    /** An edge of a side stream wholly in this region's own cells: every region sees the same falls. */
    private boolean own(int e) {
        int c = net.cellOfEdge[e], r = m.receiver[c];
        return !net.plan[e] && inner(c) && inner(r) && !m.isLake(c);
    }

    private boolean inner(int c) {
        int i = c % m.n, j = c / m.n;
        return i >= m.margin && j >= m.margin && i < m.margin + m.inner && j < m.margin + m.inner;
    }

    private Plan plan(int e, int k) {
        int b = e * KP + k;
        double lipHard = hard[b], top = lv[b];
        if (lipHard < LIP_HARDNESS || held[b] || held[b - 1] || net.width(e, k) > MAX_HALF_WIDTH || top < MIN_DROP) return null;
        double run = flat(e, b, top, new ArrayList<>(), new ArrayList<>());
        if (run < FLAT_LEAST || steepAbove(e, b, top, run)) return null;
        List<int[]> down = new ArrayList<>();
        List<Double> dist = new ArrayList<>();
        double d = 0, best = top, floor = 0, soft = 0;
        int j = e, q = k, bestAt = -1;
        while (true) {
            d += len[j * PIECES + q];
            q++;
            if (d > GORGE) break;
            down.add(new int[]{j, q});
            dist.add(d);
            int i = j * KP + q;
            double foot = lv[i] + BED * d;
            if (foot < best) { best = foot; bestAt = down.size(); }
            if (held[i] || !(hard[i] * CONTRAST <= lipHard)) break;
            if (soft == 0) soft = hard[i] / lipHard;
            if (q == PIECES) {
                int nx = next[j];
                if (nx < 0 || !own(nx) || net.edgeOfCell[m.receiver[net.cellOfEdge[j]]] != nx) break;
                if (joins[nx] > 1) floor = Math.max(floor, lv[i] - JOIN_CUT + BED * d);
                j = nx;
                q = 0;
                if (net.width(j, q) > MAX_HALF_WIDTH) break;
            }
        }
        // At least one point of soft rock below the lip, or there is nothing for the stream to cut into.
        if (bestAt < 2) return null;
        // A stream wears down the soft rock faster the bigger it is and the softer that rock is beside the lip's.
        double wears = MAX_DROP * (1 - soft) * Grid.lerp(TRICKLE, 1, Grid.smoothstep(1.2, STRONG, net.width(e, k)));
        double foot = Math.max(Math.max(best, floor), top - wears);
        if (top - foot < MIN_DROP) return null;
        List<int[]> all = down;
        List<Double> allDist = dist;
        down = down.subList(0, bestAt);
        dist = dist.subList(0, bestAt);
        if (turnsBack(fall(e, k, top, foot, 0), e, k, down, dist, -1)) return null;
        List<Step> steps = new ArrayList<>();
        if (STAIRS) {
            Plan p = stairs(e, k, top, wears, all, allDist);
            if (p != null) return p;
        }
        double[] level = new double[down.size()];
        for (int i = 0; i < level.length; i++) level[i] = foot - BED * dist.get(i);
        return new Plan(e, k, top, foot, down, dist, List.of(), level);
    }

    /** Whether the stream turns back through the face of the fall at point k of edge e. {@code at}: that point's place in {@code down}, or -1. */
    private boolean turnsBack(Fall f, int e, int k, List<int[]> down, List<Double> dist, int at) {
        double from = at < 0 ? 0 : dist.get(at);
        for (int i = at + 1; i < down.size(); i++) {
            int o = 2 * (down.get(i)[0] * KP + down.get(i)[1]);
            double x = net.path[o], z = net.path[o + 1];
            if (Math.hypot(x - f.x, z - f.z) < f.far() && f.beyond(x, z) < Math.min(4, 0.4 * (dist.get(i) - from))) return true;
        }
        for (int i = e * KP + k - 1, u = e, n = 0; n < 3 * PIECES; n++) {
            if (Math.hypot(net.path[2 * i] - f.x, net.path[2 * i + 1] - f.z) < f.far() && f.beyond(net.path[2 * i], net.path[2 * i + 1]) > -3) return true;
            if (i > u * KP) i--;
            else if ((u = up[u]) < 0) break;
            else i = u * KP + PIECES - 1;
        }
        return false;
    }

    /**
     * The fall at point k of edge e as a staircase over the hard beds below it (G1.9.15.2.10), or null where it has none: the water drops onto
     * the first bed, runs over it to where the ground falls away, and drops again there; the last drop ends in soft rock as a single fall does.
     */
    private Plan stairs(int e, int k, double top, double wears, List<int[]> down, List<Double> dist) {
        int size = down.size();
        if (held[point(down, size - 1)]) size--;
        double[] level = new double[size];
        List<Step> steps = new ArrayList<>();
        int at = -1, j = e, q = k;
        double lip = top, first = 0, most = Math.max(8, 2 * wears);
        while (true) {
            double from = at < 0 ? 0 : dist.get(at);
            int next = -1;
            double shelf = 0;
            for (int y = (int) Math.floor(lip - MIN_STEP); y >= lip - most && next < 0; y--) {
                column(j, q);
                if (!onBed(y, lip - 2, 0)) continue;
                next = edge(j, q, lip, y, down, dist, at, size, most);
                shelf = y;
            }
            if (next < 0) break;
            for (int i = Math.max(at, 0); i < next; i++) level[i] = shelf - BED * (dist.get(i) - from);
            if (steps.isEmpty()) first = shelf;
            lip = shelf - BED * (dist.get(next) - from);
            steps.add(new Step(next, lip));
            at = next;
            j = down.get(at)[0];
            q = down.get(at)[1];
        }
        if (steps.isEmpty()) return null;
        int[] end = new int[1];
        double foot = last(lip, down, dist, at, size, most, end), from = dist.get(at);
        for (int i = at; i <= end[0]; i++) level[i] = foot - BED * (dist.get(i) - from);
        if (WHY != null) WHY.accept(String.format("  %d steps from %.0f to %.0f", steps.size() + 1, top, foot));
        return new Plan(e, k, top, first, down.subList(0, end[0] + 1), dist.subList(0, end[0] + 1), steps, java.util.Arrays.copyOf(level, end[0] + 1));
    }

    /** Water level below the last fall of a staircase, at point {@code at}: as low as a gentle bed further down lets it be. {@code end[0]}: where that bed runs out. */
    private double last(double lip, List<int[]> down, List<Double> dist, int at, int size, double most, int[] end) {
        double best = lip, floor = lip - most;
        end[0] = at;
        for (int i = at; i < size; i++) {
            double run = dist.get(i) - dist.get(at), l = lv[point(down, i)] + BED * run;
            if (l < best) { best = l; end[0] = i; }
            if (joined(down, i)) floor = Math.max(floor, l - JOIN_CUT);
        }
        return Math.max(best, floor);
    }

    private static int point(List<int[]> down, int i) {
        return down.get(i)[0] * KP + down.get(i)[1];
    }

    /** Whether another stream joins at that point. */
    private boolean joined(List<int[]> down, int i) {
        int n = down.get(i)[1] == PIECES ? next[down.get(i)[0]] : -1;
        return n >= 0 && joins[n] > 1;
    }

    /**
     * Where the water that dropped from {@code top} to level y at point k of edge e reaches the edge of the bed it fell on: the last point of
     * {@code down} after {@code at} before the ground falls away under it. -1 where that leaves no room for the pool, the bed isn't there
     * any more, or no further drop follows.
     */
    private int edge(int e, int k, double top, double y, List<int[]> down, List<Double> dist, int at, int size, double most) {
        double from = at < 0 ? 0 : dist.get(at), room = 2 * poolRadius(net.width(e, k), top - y) + 1;
        int far = at;
        for (int i = at + 1; i < size; i++) {
            double run = dist.get(i) - from, l = y - BED * run;
            if (run > SHELF || l > cap[point(down, i)]) break;
            if (joined(down, i) && l < lv[point(down, i)] - JOIN_CUT) return no(y, "a side stream joins too high");
            far = i;
        }
        if (far <= at || dist.get(far) - from < room) return no(y, String.format("ground falls away after %.0f of %.0f", far <= at ? 0 : dist.get(far) - from, room));
        if (turnsBack(fall(e, k, top, y, 0), e, k, down, dist, at)) return no(y, "turns back at the lip");
        int soft = 0;
        for (int i = far; i > at && dist.get(i) - from >= room; i--) {
            int j = down.get(i)[0], q = down.get(i)[1];
            double l = y - BED * (dist.get(i) - from);
            if (q == PIECES) continue;
            column(j, q);
            if (!onBed((int) Math.round(l), top, (int) LEDGE_OFF)) { soft++; continue; }
            double low = last(l, down, dist, i, size, most, new int[1]);
            if (l - low >= MIN_STEP && !turnsBack(fall(j, q, l, low, 0), j, q, down, dist, i)) return i;
        }
        return no(y, soft > 0 ? "bed not there at the edge" : "no drop below it");
    }

    private static int no(double y, String why) {
        if (WHY != null) WHY.accept("    bed " + (int) y + ": " + why);
        return -1;
    }

    private void column(int e, int k) {
        int o = 2 * (e * KP + k);
        rf.columnAt((int) Math.floor(net.path[o]), (int) Math.floor(net.path[o + 1]));
    }

    /** Whether water at level y in the current column runs over a hard bed or lies worn into it a little; the bed's top is below {@code under}. */
    private boolean onBed(int y, double under, int slack) {
        for (int t = y - slack; t <= y + WORN_IN + slack && t <= under; t++) {
            if (!holdsLedge(rf, t + 61)) continue;
            double h = rf.blockHardness(t + 61);
            boolean whole = true;
            for (int q = t; q > y - LEDGE_THICK + slack && whole; q--) whole = rf.blockHardness(q + 61) >= 0.99 * h;
            if (whole) return true;
        }
        return false;
    }

    /** Whether the block at height y is the top of a bed clearly harder than the rock on it, and thick enough not to break off. */
    static boolean holdsLedge(RockField rf, int y) {
        double h = rf.blockHardness(y);
        if (h < LEDGE_CONTRAST * rf.blockHardness(y + 1)) return false;
        for (int i = 1; i < LEDGE_THICK; i++) if (rf.blockHardness(y - i) < 0.99 * h) return false;
        return true;
    }

    /** Lowers the caps for a fall, unless it would touch another one. */
    private void cut(Plan p, boolean[] used) {
        List<Integer> touched = new ArrayList<>();
        List<Double> level = new ArrayList<>();
        int b = p.edge * KP + p.k;
        for (int i = 0; i < p.down.size(); i++) {
            int j = p.down.get(i)[0], q = p.down.get(i)[1];
            double l = p.level[i];
            touched.add(j * KP + q); level.add(l);
            if (q == PIECES && next[j] >= 0) { touched.add(next[j] * KP); level.add(l); }
        }
        flat(p.edge, b, p.top, touched, level);
        if (used[b]) return;
        for (int i : touched) if (used[i]) return;
        used[b] = true;
        lip[b] = p.top;
        cap[b] = Math.min(cap[b], p.foot);
        for (int i = 0; i < touched.size(); i++) {
            used[touched.get(i)] = true;
            if (!held[touched.get(i)]) cap[touched.get(i)] = Math.min(cap[touched.get(i)], level.get(i));
        }
        for (Step s : p.steps) {
            int i = p.down.get(s.at)[0] * KP + p.down.get(s.at)[1];
            lip[i] = s.top;
        }
        plans.add(p);
    }

    /**
     * Whether the stream can't come down to the flat water above a lip block by block: it is cut in at most
     * {@link Rivers#MAX_CUT} deep, and on a steep side that left steps of 3 blocks above the fall.
     */
    private boolean steepAbove(int e, int b, double top, double run) {
        double d = 0;
        for (int i = b; d < run + STEEP_REACH; ) {
            if (i == e * KP) {
                int u = up[e];
                if (u < 0) return false;
                e = u;
                i = u * KP + PIECES;
            }
            i--;
            d += len[e * PIECES + i - e * KP];
            if (d > run + 1e-6 && Math.min(lv[i], cap[i] - Rivers.MAX_CUT) > top + BED * run + STEEPEST * (d - run)) return true;
        }
        return false;
    }

    /** The nearly flat water above a lip (point b of edge e): adds its points and levels, returns its length. */
    private double flat(int e, int b, double top, List<Integer> touched, List<Double> level) {
        double d = 0;
        for (int i = b; ; ) {
            if (i == e * KP) {
                int u = up[e];
                if (u < 0 || !own(u)) return d;
                e = u;
                i = u * KP + PIECES;
            }
            i--;
            d += len[e * PIECES + i - e * KP];
            double l = top + BED * d;
            if (d > FLAT || held[i] || lv[i] - l > FLAT_CUT) return d - len[e * PIECES + i - e * KP];
            touched.add(i); level.add(l);
            if (i == e * KP && up[e] >= 0) { touched.add(up[e] * KP + PIECES); level.add(l); }
        }
    }

    /** The falls with the levels solved with them; fills {@code net.drop}. */
    List<Fall> finish(double[] solved) {
        List<Fall> out = new ArrayList<>();
        for (Plan p : plans) {
            int n = add(solved, p.edge, p.k, p.steps.isEmpty() ? MIN_DROP - 1 : MIN_STEP - 1, 0, out);
            for (Step s : p.steps) n = add(solved, p.down.get(s.at)[0], p.down.get(s.at)[1], MIN_STEP - 1, n, out);
        }
        return out;
    }

    /** Adds the fall at point k of edge e if it came out at least {@code least} high; returns the number of the next step. */
    private int add(double[] solved, int e, int k, double least, int step, List<Fall> out) {
        int b = e * KP + k;
        double top = Math.min(solved[b - 1], lip[b]), drop = top - solved[b];
        if (drop < least) return step;
        net.drop[b] = drop;
        out.add(fall(e, k, top, solved[b], step));
        return step + 1;
    }

    /** Half-width of the plunge pool: taller falls and bigger streams dig wider ones. */
    private static double poolRadius(double halfWidth, double drop) {
        return halfWidth + 1.5 + 0.12 * drop;
    }

    private Fall fall(int e, int k, double top, double foot, int step) {
        int o = 2 * (e * KP + k);
        double[] q = net.path;
        double x = q[o], z = q[o + 1], ax = x - q[o - 2], az = z - q[o - 1], bx = q[o + 2] - x, bz = q[o + 3] - z;
        double la = Math.max(1e-6, Math.hypot(ax, az)), lb = Math.max(1e-6, Math.hypot(bx, bz));
        double ux = ax / la + bx / lb, uz = az / la + bz / lb, l = Math.max(1e-6, Math.hypot(ux, uz));
        double hw = net.width(e, k), h = top - foot;
        double pool = poolRadius(hw, h), depth = Grid.clamp(1.5 + 0.22 * h + 0.35 * hw, 2.5, 10), reach = Math.min(pool, lb);
        List<Long> above = new ArrayList<>(), below = new ArrayList<>();
        upstream(e, 3, above);
        for (int d = next[e], n = 0; d >= 0 && n < 5; d = next[d], n++) below.add(cell(d));
        return new Fall(x, z, ux / l, uz / l, top, foot, hw, pool, depth, x + bx / lb * reach, z + bz / lb * reach, cell(e), k, longs(above), longs(below), step, null);
    }

    /**
     * The plan's giant falls on this region's rivers (G1.9.15.2.5), drawn like the others. The edge a fall lies on follows the plan's path
     * exactly, with one of its points at the lip ({@link RiverNetwork#build}).
     */
    static List<Fall> giants(RegionMaps m, RiverNetwork net, int[] next, Trunk trunk, int[] fallAt) {
        List<Fall> out = new ArrayList<>();
        for (int e = 0; e < next.length; e++) {
            if (fallAt[e] == 0) continue;
            GiantFalls.Face g = trunk.segments.get(trunk.segment[net.cellOfEdge[e]]).fall();
            net.drop[e * KP + fallAt[e]] = g.drop();
            // Every river cell near the face, by where its water goes: into the river above the lip or below it.
            List<Long> above = new ArrayList<>(), below = new ArrayList<>();
            boolean[] down = new boolean[next.length], up = new boolean[next.length];
            for (int d = next[e]; d >= 0; d = next[d]) down[d] = true;
            up[e] = true;
            double cx = g.x(), cz = g.z(), reach = 640;
            for (int d = 0; d < next.length; d++) {
                int o = 2 * d * KP;
                if (d == e || Math.abs(net.path[o] - cx) > reach || Math.abs(net.path[o + 1] - cz) > reach) continue;
                int q = d;
                for (int n = 0; q >= 0 && !down[q] && !up[q] && n < 4096; n++) q = next[q];
                if (q >= 0) (down[q] ? below : above).add(key(m.globalI(net.cellOfEdge[d]), m.globalJ(net.cellOfEdge[d])));
            }
            double pool = g.pool(), depth = Grid.clamp(1.5 + 0.22 * g.drop() + 0.1 * g.halfWidth(), 8, 18), to = 0.8 * pool;
            out.add(new Fall(cx, cz, g.ux(), g.uz(), g.top(), g.foot(), g.halfWidth(), pool, depth, cx + g.ux() * to, cz + g.uz() * to,
                    key(m.globalI(net.cellOfEdge[e]), m.globalJ(net.cellOfEdge[e])), fallAt[e], longs(above), longs(below), 0, g));
        }
        return out;
    }

    private void upstream(int e, int steps, List<Long> out) {
        if (steps == 0) return;
        int c = net.cellOfEdge[e], n = m.n;
        for (int dj = -1; dj <= 1; dj++) for (int di = -1; di <= 1; di++) {
            int i = c % n + di, j = c / n + dj;
            if (di == 0 && dj == 0 || i < 0 || j < 0 || i >= n || j >= n) continue;
            int u = j * n + i;
            if (m.receiver[u] != c || net.edgeOfCell[u] < 0) continue;
            out.add(cell(net.edgeOfCell[u]));
            upstream(net.edgeOfCell[u], steps - 1, out);
        }
    }

    private long cell(int e) {
        return key(m.globalI(net.cellOfEdge[e]), m.globalJ(net.cellOfEdge[e]));
    }

    private static long[] longs(List<Long> l) {
        return l.stream().mapToLong(Long::longValue).toArray();
    }
}
