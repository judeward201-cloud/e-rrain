package com.earthterrain.gen.core;

import static com.earthterrain.gen.core.ContinentalPlan.*;

import java.util.ArrayList;
import java.util.List;

/**
 * Rare giant waterfalls on the plan rivers (G1.9.15.2.5). Nothing is placed: where a big river runs nearly level over thick hard rock and
 * then comes down, over softer rock or off a plateau or a fault, the drop is gathered at the edge of the hard rock. Below it the river has worn a
 * gentle bed back from where its old bed reaches that level: the gorge. Only the river's own profile and the rock decide where; of all
 * places in a plan tile that could have one, only the {@link #MOST} strongest do, so they stay something to travel for.
 *
 * <p>Part of the plan, so every region and chunk agrees. The lip also keeps {@link #BORDER} blocks from region borders, where two regions'
 * ground is blended, and so from the plan tiles' borders too.
 */
public final class GiantFalls {
    private GiantFalls() {}

    /** Debug switch for comparisons; always true in game. */
    public static volatile boolean ENABLED = true;
    /** For tools: told about every place that was chosen or left out late, or null. */
    public static volatile java.util.function.Consumer<String> WHY;

    /** Falls in a plan tile (65 x 65 km) at most, and the least distance between two. */
    static final int MOST = 2;
    static final double APART = 16000;
    /** Least water (plan cells upstream) and half-width at the lip. */
    static final double FLOW = 100, WIDE = 10;
    /** Lowest and highest drop in blocks: more water and a larger contrast in the rock wear out a taller one. */
    public static final double LEAST = 36, HIGHEST = 68;

    /** Highest drop a river with this much water makes from rock this many times harder than what follows. */
    static double highest(double flow, double contrast) {
        return 42 + 16 * Grid.smoothstep(FLOW, 3 * FLOW, flow) + 10 * Grid.smoothstep(1, 2.5, contrast);
    }

    /** Half-width of a river on the level water above a fall and in its gorge. */
    static double width(double flow) {
        return Math.min(Hydrology.riverWidth(flow * 25) / 2, 20 + flow / 8);
    }
    /** Mean hardness of the rock the lip stands in over {@link #THICK} blocks. */
    static final double HARD = 1.3;
    static final int THICK = 40;
    /** How many times softer rock must follow within the gorge, or else how steep the old bed is there (plateau edge, fault). */
    static final double CONTRAST = 1.25, EDGE = 0.07;
    /** Fall per block of the bed worn below the lip, and the shortest and longest gorge. */
    static final double BED = 0.008, SHORT = 160, LONG = 2200;
    /** Nearly level water above the lip: at most this much higher this far up. */
    static final double CALM = 6, CALM_REACH = 200;
    /** Fall per block of a plan river that comes down into the gorge. */
    static final double SIDE = 0.06;
    static final double BORDER = 520;
    /** Rise per block of the slope a player can walk up beside the fall. */
    public static final double PATH = 0.55;

    /**
     * A giant fall. (x, z): middle of the lip; (ux, uz): downstream; top and foot: water levels; halfWidth: the river's at the lip;
     * way: the side the walkable slope is on, 1 to the right of the flow (x across = -uz, z across = ux), -1 to the left.
     */
    public record Face(double x, double z, double ux, double uz, double top, double foot, double halfWidth, int way) {
        public double drop() { return top - foot; }

        /** A point's distance downstream of the lip, and to the side the walkable slope is on. */
        public double along(double px, double pz) { return (px - x) * ux + (pz - z) * uz; }
        public double across(double px, double pz) { return way * ((pz - z) * ux - (px - x) * uz); }

        /** Half-width of the plunge pool. */
        double pool() { return halfWidth + 1.5 + 0.12 * drop(); }

        /**
         * As {@link Falls.Fall#beyond}: a horseshoe round the pool. Beside the water the face goes in and out, on each side in its own way, as
         * the rock broke off; it depends only on the way across, so the face stays one line.
         */
        double beyond(double px, double pz) {
            double dx = px - x, dz = pz - z, c = dz * ux - dx * uz, b = Math.abs(c), off = Math.max(0, b - 1.35 * halfWidth - 3); // the water's own ragged edge
            double own = x * 0.37 + z * 0.61 + (c > 0 ? 2.1 : 0);
            // On the side one can walk up the face goes straight out from the river, away from the slope.
            double sweep = c * way > 0 ? 0.22 + 0.1 * Math.sin(own) : 0.42 + 0.22 * Math.sin(own), ragged = Math.min(15, 0.4 * off);
            return dx * ux + dz * uz - Math.min(b * b / (2 * pool()), sweep * b)
                    - ragged * (0.62 * Math.sin(off / 19 + own * 1.7) + 0.38 * Math.sin(off / 8.3 + own * 2.9));
        }

        /** Whether the river piece with these levels at its ends has no say at a point, because the face lies between. */
        boolean parts(double la, double lb, double px, double pz) {
            double reach = 2.6 * drop() + 2 * pool();
            if (Math.hypot(px - x, pz - z) > reach) return false;
            boolean low = Math.min(la, lb) < top - 3;
            return low != beyond(px, pz) > 0;
        }
    }

    /** The falls of a tile: per segment its fall or null, always at carve point {@link #AT}, and which carve points lie in a gorge. */
    record Found(Face[] faces, boolean[] gorge, boolean[] calm) {}

    /** Carve point of a segment its fall lies at: its middle, so the river cells on both sides are the same segment's. */
    static final int AT = CARVE_PIECES / 2;

    private record Site(int e, double top, double foot, double score, List<Integer> below, List<Double> level, int way) {}

    static Found none(int edges) {
        return new Found(new Face[edges], new boolean[edges * (CARVE_PIECES + 1)], new boolean[edges * (CARVE_PIECES + 1)]);
    }

    /** Finds the falls and lowers {@code water} below them. {@code width}: the river's half-width on level ground. */
    static Found find(WorldNoise wn, GenSettings s, int[] next, double[][] paths, double[] flow, double[] len, double[] water, boolean[] pool, double[] bed, double[] start, double[] width) {
        int edges = next.length, kp = CARVE_PIECES + 1;
        Found out = none(edges);
        if (!ENABLED || !RockField.ENABLED) return out;
        int[] up = new int[edges];
        java.util.Arrays.fill(up, -1);
        for (int e = 0; e < edges; e++) if (next[e] >= 0 && (up[next[e]] < 0 || flow[e] > flow[up[next[e]]])) up[next[e]] = e;
        RockField rf = new RockField(wn);
        List<Site> sites = new ArrayList<>();
        for (int e = 0; e < edges; e++) {
            if (flow[e] < FLOW || width[e] < WIDE) continue;
            Site t = site(wn, s, rf, e, next, up, paths, flow[e], len, water, pool, bed, width);
            if (t != null) sites.add(t);
        }
        sites.sort((a, b) -> a.score != b.score ? Double.compare(b.score, a.score) : Integer.compare(a.e, b.e));
        List<Site> taken = new ArrayList<>();
        for (Site t : sites) {
            if (taken.size() == MOST) break;
            double x = x(paths, t.e, AT), z = z(paths, t.e, AT);
            boolean near = false;
            for (Site o : taken) near |= Math.hypot(x - x(paths, o.e, AT), z - z(paths, o.e, AT)) < APART;
            if (near) continue;
            String no = clear(t, next, up, paths, len, water, start, width);
            if (WHY != null) WHY.accept(String.format("%s (%.0f,%.0f) %.0f -> %.0f, gorge %d points, flow %.0f, half-width %.0f, score %.0f%s", no == null ? "fall" : "  no", x, z, t.top, t.foot, t.below.size(), flow[t.e], width[t.e], t.score, no == null ? "" : ": " + no));
            if (no != null) continue;
            taken.add(t);
        }
        for (Site t : taken) {
            double[] u = along(paths, t.e);
            out.faces[t.e] = new Face(x(paths, t.e, AT), z(paths, t.e, AT), u[0], u[1], t.top, t.foot, width[t.e], t.way);
            boolean[] in = new boolean[water.length];
            for (int i = 0; i < t.below.size(); i++) {
                int p = t.below.get(i);
                water[p] = Math.min(water[p], t.level.get(i));
                out.gorge[p] = in[p] = true;
            }
            for (int e = 0; e < edges; e++) { // rivers joining in the gorge come down to it
                if (next[e] < 0 || !in[next[e] * kp] || in[e * kp + CARVE_PIECES]) continue;
                lower(e, water[next[e] * kp], next, len, water, out.gorge);
            }
            double d = 0;
            for (int p = t.e * kp + AT, e = t.e; d < 2 * CALM_REACH; ) {
                out.calm[p] = true;
                if (p == e * kp) {
                    if ((e = up[e]) < 0) break;
                    p = e * kp + CARVE_PIECES;
                    out.calm[p] = true;
                }
                p--;
                d += len[e * CARVE_PIECES + p - e * kp];
            }
        }
        return out;
    }

    private static double x(double[][] paths, int e, int k) { return paths[e][2 * k * CARVE_STEP]; }
    private static double z(double[][] paths, int e, int k) { return paths[e][2 * k * CARVE_STEP + 1]; }

    /** Direction of the river at a segment's fall point, over about 30 blocks each way. */
    private static double[] along(double[][] paths, int e) {
        double dx = x(paths, e, AT + 1) - x(paths, e, AT - 1), dz = z(paths, e, AT + 1) - z(paths, e, AT - 1), l = Math.max(1e-6, Math.hypot(dx, dz));
        return new double[]{dx / l, dz / l};
    }

    private static Site site(WorldNoise wn, GenSettings s, RockField rf, int e, int[] next, int[] up, double[][] paths, double flow, double[] len, double[] water, boolean[] pool, double[] bed, double[] width) {
        int kp = CARVE_PIECES + 1, b = e * kp + AT;
        double top = water[b], x = x(paths, e, AT), z = z(paths, e, AT);
        if (top < LEAST + 1 || pool[b]) return null;
        // Away from region borders (and with them tile borders).
        double rs = s.regionSize(), fx = Grid.clamp(x - Math.floor(x / rs) * rs, 0, rs), fz = z - Math.floor(z / rs) * rs;
        if (Math.min(Math.min(fx, rs - fx), Math.min(fz, rs - fz)) < BORDER) return null;
        // Down the river: how much of its height one drop can gather over a gentle bed, and where that bed meets the old one.
        List<Integer> below = new ArrayList<>();
        List<Double> dist = new ArrayList<>();
        double d = 0, best = top;
        below.add(b); dist.add(0.0);
        for (int f = e, k = AT; d < LONG; ) {
            d += len[f * CARVE_PIECES + k];
            int p = f * kp + ++k;
            if (pool[p] || bed[p] < 0 || bed[f * kp + k - 1] < 0) break;
            below.add(p); dist.add(d);
            best = Math.min(best, water[p] + BED * d);
            if (k == CARVE_PIECES) {
                f = next[f];
                if (f < 0) return null; // never over the tile's edge, nor right at the sea
                k = 0;
                below.add(f * kp); dist.add(d);
            }
        }
        if (top - best < LEAST) return null;
        rf.columnAt((int) Math.floor(x), (int) Math.floor(z));
        double hard = 0;
        for (int q = 2; q < THICK; q += 4) hard += rf.hardness(top - q) / (THICK / 4);
        if (hard < HARD) return null;
        double soft = Double.MAX_VALUE;
        for (int i = 0; i < below.size() && dist.get(i) < 1200; i++) {
            int f = below.get(i) / kp, k = below.get(i) % kp;
            rf.columnAt((int) Math.floor(x(paths, f, k)), (int) Math.floor(z(paths, f, k)));
            double h = 0;
            for (int q = 0; q < 5; q++) h += rf.hardness(top - LEAST * q / 4) / 5;
            soft = Math.min(soft, h);
        }
        double foot = reach(Math.max(best, top - highest(flow, hard / soft)));
        if (foot < 1.5 || top - foot < LEAST) return null;
        int end = below.size();
        List<Double> level = new ArrayList<>();
        for (int i = 0; i < below.size(); i++) {
            double l = reach(foot - BED * dist.get(i));
            if (i > 0 && water[below.get(i)] <= l) { end = i; break; }
            level.add(l);
        }
        if (end == below.size()) return null;
        double gorge = dist.get(end);
        if (gorge < SHORT) return null;
        if (soft * CONTRAST > hard && (top - foot) / gorge < EDGE) return null;
        // Nearly level water above the lip.
        d = 0;
        for (int f = e, p = b; d < CALM_REACH; ) {
            if (p == f * kp) {
                if ((f = up[f]) < 0) return null;
                p = f * kp + CARVE_PIECES;
            }
            p--;
            d += len[f * CARVE_PIECES + p - f * kp];
            if (water[p] > top + CALM || pool[p]) return null;
        }
        // Land about as high as the lip on both sides, so the gorge is cut into it; the gentler side has the way up.
        double[] u = along(paths, e);
        double[] mean = new double[2];
        double hw = width[e], reach = (top - foot) / PATH;
        for (int side = 0; side < 2; side++) {
            int w = side == 0 ? 1 : -1;
            for (int a = -1; a <= 2; a++) for (int q = 1; q <= 3; q++) {
                double al = a * 60, ac = w * (hw + q * reach / 3), gx = x + u[0] * al - u[1] * ac, gz = z + u[1] * al + u[0] * ac;
                double g = Terrain.heightAt(wn, s, gx, gz, 0) - top;
                if (g < -4) return null;
                mean[side] += g / 12;
            }
        }
        // The way up needs room: not on a side the river bends to below the fall.
        for (int i = 1; i < below.size() && dist.get(i) < 2 * (reach + hw); i++) {
            int f = below.get(i) / kp, k = below.get(i) % kp;
            double dx = x(paths, f, k) - x, dz = z(paths, f, k) - z, al = dx * u[0] + dz * u[1], ac = dz * u[0] - dx * u[1];
            if (al > 1.3 * reach + hw || Math.abs(ac) < Math.max(18, 0.3 * al)) continue;
            mean[ac > 0 ? 0 : 1] = 1000;
        }
        double low = Math.min(mean[0], mean[1]);
        if (low > 110) return null; // the bottom of a deep canyon, or the river in the way: no room for a way round
        double score = (top - foot) * hard * Math.sqrt(hw) * (1 - low / 220) * Math.min(1, 0.7 + 0.3 * hard / Math.max(0.5, soft));
        return new Site(e, top, foot, score, below.subList(0, end), level, mean[0] <= mean[1] ? 1 : -1);
    }

    /** Why there is no room for the fall at a site after all (rivers beside it), or null. */
    private static String clear(Site t, int[] next, int[] up, double[][] paths, double[] len, double[] water, double[] start, double[] width) {
        int kp = CARVE_PIECES + 1;
        Face f0 = new Face(x(paths, t.e, AT), z(paths, t.e, AT), along(paths, t.e)[0], along(paths, t.e)[1], t.top, t.foot, width[t.e], 1);
        // 0: another river, 1: below the lip, 2: above it
        byte[] part = new byte[next.length];
        java.util.Set<Integer> gorge = new java.util.HashSet<>(t.below);
        for (int f = next[t.e]; f >= 0; f = next[f]) part[f] = 1;
        for (int f = up[t.e], n = 0; f >= 0 && n < 40; f = up[f], n++) part[f] = 2;
        double drop = t.top - t.foot, around = 2.2 * drop + 2 * f0.pool();
        for (int e = 0; e < next.length; e++) {
            for (int k = 0; k < PIECES; k += 2) {
                double x = paths[e][2 * k], z = paths[e][2 * k + 1], r = Math.hypot(x - f0.x, z - f0.z);
                if (r > LONG + 1000) break;
                int side = e == t.e ? (k < AT * CARVE_STEP ? 2 : k == AT * CARVE_STEP ? 3 : 1) : part[e];
                if (side == 0 && r < around) return "another river beside the fall";
                if (side == 2 && r < around && f0.beyond(x, z) > -0.35 * r) return "turns back above the lip";
                if (side == 1 && r < around && f0.beyond(x, z) < 0.3 * r) return "turns back below the lip";
                if (side == 3 || side == 1 && gorge.contains(e * kp + k / CARVE_STEP)) continue;
                double lv = water[e * kp + k / CARVE_STEP];
                boolean joins = side == 0;
                if (joins && joinsGorge(e, next, gorge)) continue;
                // Higher water close beside the gorge would break out into it.
                for (int i = 1; i < t.below.size(); i++) {
                    int p = t.below.get(i), g = p / kp;
                    if (lv <= t.level.get(i) + 3) continue;
                    double dist = Math.hypot(x - x(paths, g, p % kp), z - z(paths, g, p % kp));
                    if (dist < (lv - t.level.get(i)) + width[g] + width[e] + 12 && r > 0.6 * around) return "higher water beside the gorge";
                }
            }
        }
        for (int e = 0; e < next.length; e++) {
            if (next[e] < 0 || part[e] == 1 || !gorge.contains(next[e] * kp) || gorge.contains(e * kp + CARVE_PIECES)) continue;
            if (!lower(e, t.level.get(t.below.indexOf(next[e] * kp)), next, len, water.clone(), null, start)) return "a river from the next tile joins in the gorge";
        }
        return null;
    }

    private static boolean joinsGorge(int e, int[] next, java.util.Set<Integer> gorge) {
        for (int n = 0; n < 4 && next[e] >= 0; n++, e = next[e]) if (gorge.contains(next[e] * (CARVE_PIECES + 1))) return true;
        return false;
    }

    private static void lower(int e, double end, int[] next, double[] len, double[] water, boolean[] gorge) {
        lower(e, end, next, len, water, gorge, null);
    }

    /** Brings river e and what flows into it down to a level at its end; false if that reaches a river's start at the tile's border. */
    private static boolean lower(int e, double end, int[] next, double[] len, double[] water, boolean[] gorge, double[] start) {
        int b = e * (CARVE_PIECES + 1);
        double l = end;
        for (int k = CARVE_PIECES; k >= 0; k--) {
            if (k < CARVE_PIECES) l += SIDE * len[e * CARVE_PIECES + k];
            double r = reach(l);
            if (water[b + k] <= r) return true;
            water[b + k] = r;
            if (gorge != null) gorge[b + k] = true;
        }
        if (start != null && !Double.isNaN(start[e])) return false;
        boolean ok = true;
        for (int f = 0; f < next.length; f++) if (next[f] == e) ok &= lower(f, l, next, len, water, gorge, start);
        return ok;
    }
}
