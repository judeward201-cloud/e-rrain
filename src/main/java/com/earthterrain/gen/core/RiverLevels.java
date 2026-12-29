package com.earthterrain.gen.core;

import java.util.Arrays;
import java.util.stream.IntStream;
import static com.earthterrain.gen.core.ContinentalPlan.*;

/**
 * Plan rivers that lie in each other's channel get levels that fit (G1.9.15.2.12): where a river winds back on itself, or runs into a
 * bigger one at a sharp angle, its higher water lay so close beside the lower channel that the bank holding it stood right across that
 * channel as a dam. The higher river narrows there; where the two are closer than their difference in height its water comes down, and the
 * drop moves up the river to where it has room.
 */
final class RiverLevels {
    private RiverLevels() {}

    /** Every how many path points rivers are compared (about 16 blocks), the size of the search grid, and the passes at most. */
    private static final int STEP = 2, BUCKET = 128, PASSES = 12;
    /** Water this much higher is one rapid. */
    static volatile double SAME = 3;
    /**
     * Blocks between the higher river's edge and the lower one's centre line that don't count: the drawn river is a little off the planned one.
     * Between two places on one river without a detour both are off the same way.
     */
    static volatile double SLACK = 4, OWN_SLACK = 0;
    /** A river's own stretch downstream counts as another channel where the way along it is this much longer than straight across. */
    static volatile double BEND = 1.6;
    /** A river with this many times the water of another is the bigger one it runs into. */
    static final double BIGGER = 2;
    /** A river narrows at most to this half-width to keep its bank off a lower channel; where that isn't enough its water comes down. */
    static final double NARROW = 3;

    /** How far out the drawn edge of a river of this half-width reaches, its bays included (as in {@code ColumnSampler}). */
    static double edge(double halfWidth) {
        return halfWidth + Math.min(0.3 * halfWidth, 8) + Math.min(0.1 * halfWidth, 1.5);
    }

    /** The half-width whose {@link #edge} is this. */
    static double halfWidth(double edge) {
        return edge <= 21 ? edge / 1.4 : edge <= 26.7 * 1.3 + 1.5 ? (edge - 1.5) / 1.3 : edge - 9.5;
    }

    /** How much higher than a point at this distance (slack taken off) a river of this half-width may lie: its bank falls 1 per block from its edge. */
    static double allowed(double distance, double halfWidth) {
        return Math.max(SAME, distance - edge(halfWidth) + 1);
    }

    /** The path points of all rivers in a grid of buckets; the end of a segment is the start of the next. */
    private static final class Points {
        static final int PER = PIECES / STEP;
        final double[] x, z;
        final int[] first, more, bucket;
        final int w, h;

        Points(double[][] paths) {
            int points = paths.length * PER;
            x = new double[points];
            z = new double[points];
            double minX = Double.MAX_VALUE, minZ = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
            for (int p = 0; p < points; p++) {
                x[p] = paths[p / PER][2 * STEP * (p % PER)];
                z[p] = paths[p / PER][2 * STEP * (p % PER) + 1];
                minX = Math.min(minX, x[p]); maxX = Math.max(maxX, x[p]);
                minZ = Math.min(minZ, z[p]); maxZ = Math.max(maxZ, z[p]);
            }
            w = (int) ((maxX - minX) / BUCKET) + 1;
            h = (int) ((maxZ - minZ) / BUCKET) + 1;
            first = new int[w * h];
            more = new int[points];
            bucket = new int[points];
            Arrays.fill(first, -1);
            for (int p = points - 1; p >= 0; p--) {
                bucket[p] = (int) ((z[p] - minZ) / BUCKET) * w + (int) ((x[p] - minX) / BUCKET);
                more[p] = first[bucket[p]];
                first[bucket[p]] = p;
            }
        }

        interface Lower { void at(int q, double dist); }

        /** Every point within a bucket's width of p whose water lies more than {@link #SAME} below it. */
        void lower(int p, double[] at, Lower f) {
            int bx = bucket[p] % w, bz = bucket[p] / w;
            for (int j = Math.max(0, bz - 1); j <= Math.min(h - 1, bz + 1); j++) for (int i = Math.max(0, bx - 1); i <= Math.min(w - 1, bx + 1); i++) {
                for (int q = first[j * w + i]; q >= 0; q = more[q]) {
                    if (at[q] + SAME >= at[p]) continue;
                    double dx = x[p] - x[q], dz = z[p] - z[q];
                    if (dx * dx + dz * dz > BUCKET * BUCKET + 1) continue; // hypot is slow
                    double dist = Math.hypot(dx, dz);
                    if (dist <= BUCKET) f.at(q, dist);
                }
            }
        }

        /** Every point within a bucket's width of p whose water lies more than {@link #SAME} above it. */
        void higher(int p, double[] at, Lower f) {
            int bx = bucket[p] % w, bz = bucket[p] / w;
            for (int j = Math.max(0, bz - 1); j <= Math.min(h - 1, bz + 1); j++) for (int i = Math.max(0, bx - 1); i <= Math.min(w - 1, bx + 1); i++) {
                for (int q = first[j * w + i]; q >= 0; q = more[q]) {
                    if (at[p] + SAME >= at[q]) continue;
                    double dx = x[p] - x[q], dz = z[p] - z[q], d2 = dx * dx + dz * dz;
                    if (d2 <= BUCKET * BUCKET) f.at(q, Math.sqrt(d2));
                }
            }
        }

        /** Levels as drawn (with rapids). */
        double[] levels(double[] water) {
            double[] round = new double[water.length], at = new double[x.length];
            for (int i = 0; i < round.length; i++) round[i] = reach(water[i]);
            for (int p = 0; p < at.length; p++) at[p] = level(round, p / PER * (CARVE_PIECES + 1), p % PER * STEP);
            return at;
        }
    }

    private static double slack(int[] next, double[] len, int p, int q, double dist) {
        return straight(next, len, p / Points.PER, p % Points.PER * STEP, q / Points.PER, q % Points.PER * STEP, dist) ? OWN_SLACK : SLACK;
    }

    /**
     * Lowers {@code water} (levels at the carve points of every segment, never rising downstream) in place, at most down to {@code low}.
     * A small river comes down to a bigger one's level at that one's edge, not at its middle: {@code fullHw} is each segment's widest
     * half-width, {@code flow} its water.
     */
    static void meet(Drainage d, int[] edgeOf, int[] next, double[][] paths, double[] fullHw, double[] flow, double[] len, double[] water, double[] low) {
        if (next.length == 0) return;
        Points pts = new Points(paths);
        int kp = CARVE_PIECES + 1;
        for (int pass = 0; pass < PASSES; pass++) {
            double[] at = pts.levels(water), to = water.clone();
            double[] limit = at.clone();
            IntStream.range(0, at.length).parallel().forEach(p -> pts.lower(p, at, (q, dist) -> {
                double wider = flow[q / Points.PER] > BIGGER * flow[p / Points.PER] ? edge(fullHw[q / Points.PER]) : 0;
                if (at[q] + allowed(dist - SLACK - wider, NARROW) >= limit[p]) return;
                limit[p] = Math.min(limit[p], at[q] + allowed(dist - slack(next, len, p, q, dist) - wider, NARROW));
            }));
            boolean any = false;
            for (int p = 0; p < at.length; p++) {
                if (limit[p] >= at[p] - 1e-6) continue;
                int k = p % Points.PER * STEP, c = p / Points.PER * kp + k / CARVE_STEP;
                for (int o = c; o <= (k % CARVE_STEP == 0 ? c : c + 1); o++) {
                    double l = Math.max(low[o], limit[p]);
                    if (l < to[o] - 1e-6) { to[o] = l; any = true; }
                }
            }
            if (!any) return;
            settle(d, edgeOf, next, len, water, low, to);
        }
    }

    /** Switch for comparing: see {@link #bends}. */
    static volatile boolean LEVEL_BENDS = true;
    /** Two arms of a bend this close (blocks) are one channel, however narrow the river; looked for this far along the river. */
    static final double ONE_CHANNEL = 2 * edge(NARROW) + 4, BEND_WAY = 72;

    /**
     * Where a river doubles back on itself so sharply that both arms lie in one channel, its water stands level round the bend, and the drop lies above it
     * (G1.9.15.2.16). It ran on down round a hairpin at a junction, 535 beside 531, and the two arms two blocks apart made three water steps right
     * behind each other, which stop a boat (seed 8675309 (38533,59005)). Lowers {@code water} in place, as {@link #meet}.
     */
    static void bends(Drainage d, int[] edgeOf, int[] next, double[][] paths, double[] len, double[] water, double[] low) {
        if (!LEVEL_BENDS) return;
        double[] to = water.clone();
        if (!level(next, paths, water, to)) return;
        for (int i = 0; i < to.length; i++) to[i] = Math.min(water[i], Math.max(low[i], to[i]));
        settle(d, edgeOf, next, len, water, low, to);
    }

    /** Lowers {@code water} to the levels {@code to}, and the rivers above them as far as they would be too steep. */
    static void settle(Drainage d, int[] edgeOf, int[] next, double[] len, double[] water, double[] low, double[] to) {
        fall(d, edgeOf, next, to, low);
        double[] solved = Rivers.solve(next, to, len, CARVE_PIECES, PROFILE_SLOPE, PROFILE_CUT);
        for (int i = 0; i < water.length; i++) water[i] = Math.min(water[i], Math.max(low[i], solved[i]));
        fall(d, edgeOf, next, water, low);
    }

    /** Brings the carve points inside such bends down in {@code to} to the water at the bend's end; whether there were any. */
    static boolean level(int[] next, double[][] paths, double[] water, double[] to) {
        int kp = CARVE_PIECES + 1;
        boolean any = false;
        double[] round = new double[water.length];
        for (int i = 0; i < round.length; i++) round[i] = reach(water[i]);
        for (int e = 0; e < next.length; e++) for (int k = 0; k < PIECES; k++) {
            double x = paths[e][2 * k], z = paths[e][2 * k + 1], from = level(round, e * kp, k), way = 0;
            if (from <= 0) continue;
            for (int f = e, m = k; way < BEND_WAY; ) {
                way += Math.hypot(paths[f][2 * m + 2] - paths[f][2 * m], paths[f][2 * m + 3] - paths[f][2 * m + 1]);
                m++;
                double dist = Math.hypot(paths[f][2 * m] - x, paths[f][2 * m + 1] - z), end = level(round, f * kp, m);
                if (dist < ONE_CHANNEL && way > BEND * dist + 8 && from - end > 1) {
                    // All carve points after k and before m.
                    for (int g = e, c = k / CARVE_STEP + 1; ; c++) {
                        if (c > CARVE_PIECES) { g = next[g]; c = 0; }
                        if (g == f && c * CARVE_STEP >= m) break;
                        if (to[g * kp + c] > end) { to[g * kp + c] = end; any = true; }
                    }
                }
                if (m == PIECES) {
                    if ((f = next[f]) < 0) break;
                    m = 0;
                }
            }
        }
        return any;
    }

    /**
     * Narrows the rivers (half-widths per path point) where the bank of their higher water would reach over a lower channel: above a steep
     * drop a wide river closes in on it like a funnel, instead of its round end lying across the chute.
     */
    static void narrow(int[] next, double[][] paths, double[] flow, double[] len, double[] water, double[][] widths) {
        if (next.length == 0) return;
        Points pts = new Points(paths);
        double[] at = pts.levels(water), most = new double[at.length];
        IntStream.range(0, at.length).parallel().forEach(p -> {
            most[p] = Double.POSITIVE_INFINITY;
            double hw = widths[p / Points.PER][p % Points.PER * STEP];
            pts.lower(p, at, (q, dist) -> {
                double up = at[p] - at[q];
                if (up <= allowed(dist - SLACK, Math.min(hw, most[p]))) return;
                most[p] = Math.min(most[p], Math.max(NARROW, halfWidth(dist - slack(next, len, p, q, dist) + 1 - up)));
            });
        });
        close(most, widths, next);
        if (!OPEN_BELOW) return;
        IntStream.range(0, at.length).parallel().forEach(p -> {
            most[p] = Double.POSITIVE_INFINITY;
            double wide = edge(widths[p / Points.PER][p % Points.PER * STEP]);
            pts.higher(p, at, (q, dist) -> {
                if (flow[p / Points.PER] > BIGGER * flow[q / Points.PER]) return; // a side river comes down to this one's edge (meet)
                double torrent = edge(widths[q / Points.PER][q % Points.PER * STEP]);
                if (torrent >= wide) return;
                double room = Math.max(torrent, dist - slack(next, len, q, p, dist) - torrent - (at[q] - at[p]));
                if (room < wide) most[p] = Math.min(most[p], Math.max(NARROW, halfWidth(room)));
            });
        });
        close(most, widths, next);
    }

    /**
     * Wide water below a torrent opens only as far as it has room beside the torrent (G1.9.15.2.13). A river went from 3 to 18 blocks
     * half-width within 19 blocks: the wide, level water reached back over the torrent and pulled its water down 7 blocks at once.
     */
    static volatile boolean OPEN_BELOW = true;

    /** Takes the widths down to {@code most} (per compared point), closing in gradually, and rivers meet at one width. */
    private static void close(double[] most, double[][] widths, int[] next) {
        for (int p = 0; p < most.length; p++) {
            if (most[p] == Double.POSITIVE_INFINITY) continue;
            int e = p / Points.PER, k = p % Points.PER * STEP;
            // Regions read the width every 32 blocks or so and draw straight lines between.
            for (int o = Math.max(0, k - CARVE_STEP); o <= Math.min(PIECES, k + CARVE_STEP); o++) widths[e][o] = Math.min(widths[e][o], most[p] + 0.5 * Math.abs(o - k));
        }
        for (int e = 0; e < next.length; e++) if (next[e] >= 0) widths[next[e]][0] = Math.min(widths[e][PIECES], widths[next[e]][0]);
        for (int e = 0; e < next.length; e++) if (next[e] >= 0) widths[e][PIECES] = widths[next[e]][0]; // after all the rivers that end there
    }

    /** Never rising downstream, and every river ends at the level of the one it joins. */
    private static void fall(Drainage d, int[] edgeOf, int[] next, double[] level, double[] low) {
        int kp = CARVE_PIECES + 1;
        for (int o = d.order.length - 1; o >= 0; o--) { // upstream first
            int e = edgeOf[d.order[o]];
            if (e < 0) continue;
            int b = e * kp;
            for (int k = 1; k < kp; k++) level[b + k] = Math.max(low[b + k], Math.min(level[b + k], level[b + k - 1]));
            if (next[e] >= 0) level[next[e] * kp] = Math.max(low[next[e] * kp], Math.min(level[next[e] * kp], level[b + CARVE_PIECES]));
        }
        for (int e = 0; e < next.length; e++) if (next[e] >= 0) level[e * kp + CARVE_PIECES] = level[next[e] * kp];
    }

    private static double level(double[] water, int b, int k) {
        int c = b + k / CARVE_STEP;
        double t = (double) (k % CARVE_STEP) / CARVE_STEP;
        return t == 0 ? water[c] : water[c] + (water[c + 1] - water[c]) * t;
    }

    /** Does point k of segment e run down to point m of segment f without a detour? Then the drop between them is the river's own slope. */
    private static boolean straight(int[] next, double[] len, int e, int k, int f, int m, double dist) {
        double way = 0, most = BEND * dist + 8;
        for (int at = e, from = k; at >= 0 && way <= most; at = next[at], from = 0) {
            boolean here = at == f && m >= from;
            double a = (double) from / CARVE_STEP, b = here ? (double) m / CARVE_STEP : CARVE_PIECES;
            for (int c = (int) a; c < b; c++) way += len[at * CARVE_PIECES + c] * (Math.min(b, c + 1) - Math.max(a, c));
            if (here) return way <= most;
        }
        return false;
    }
}
