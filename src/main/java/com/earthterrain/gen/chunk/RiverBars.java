package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.Grid;
import com.earthterrain.gen.core.Simplex;
import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleSupplier;

/**
 * Sand and gravel bars in wide slow rivers (G1.7.1.1). Point bars: in a bend the current runs along the outer bank and drops what it
 * carries on the inside, a little below the sharpest place. Mid-channel bars: where a wide straight river spreads or gets flatter, it
 * can't carry its gravel on and leaves it as low islands.
 *
 * <p>Both come from the river's own line, width and level along it, taken a fixed way up and down from each of its points, so they
 * don't depend on the chunk asked for. Only the bed is raised, the water keeps its level. A point bar ends 0.2 half-widths
 * before the middle and an island leaves 0.3 of them untouched on both sides, so a boat always gets by. Mouths of other rivers stay open.
 */
final class RiverBars {
    /** Tools and tests switch this off to compare. */
    static volatile boolean ENABLED = true;

    /** Pieces narrower than this are no part of a wide river. */
    private static final double LEAST = 6;
    /** Half-widths from which a river has point bars, and islands; all of them from the second. */
    static final double WIDE_LO = 7, WIDE_HI = 12, BROAD_LO = 14, BROAD_HI = 20;
    /** How far the river is followed each way, and how near its end, a fall or a wider river bars fade out. */
    private static final double WALK = 190, END_LO = 50, END_HI = 140;
    /** How sharply a river bends (half-width over radius) from which it has a point bar, and for a full one. */
    private static final double BEND_LO = 0.07, BEND_HI = 0.2;
    /** Width of a point bar down to the untouched bed, and the same for half an island, in half-widths; about the first half of it is dry. */
    private static final double INNER = 0.8, ISLAND = 0.68;
    /** Bars weaker than this are nothing at all; how far from another river's edge a bar is whole; the widest half-width. */
    private static final double LEAST_BAR = 0.12, OTHER = 16, WIDEST = 60;
    /** Height of a full bar over the river's top water block: 1 is one block above the water. */
    private static final double CREST = 1.45;

    private final ColumnSampler cs;
    private final Simplex noise;
    /** What {@link #segs} was made from. */
    private Object from;
    private double[][] segs;
    private int[] wide = {}, up, down;
    private double[][] start, end;
    private double[][] own;

    /** The pieces that have a say in a 16-block square: wide ones, and all that may flow into it. No wide ones where no bar can be. */
    private record Square(int x, int z, int[] wide, int[] all) {}

    private final java.util.Map<Long, Square> squares = new java.util.HashMap<>();
    private Square last;

    /** For the column of the last {@link #apply}: part of a bar (it may be under water), and its share of gravel, 0 to 1. */
    boolean bar;
    double gravel;

    RiverBars(ColumnSampler cs) {
        this.cs = cs;
        this.noise = cs.rm.noise().surface;
    }

    private void prepare(Object segments) {
        if (from == segments) return;
        from = segments;
        segs = cs.debugSegments().toArray(new double[0][]);
        int n = segs.length, w = 0;
        wide = new int[n];
        for (int i = 0; i < n; i++) if (segs[i][9] == 0 && Math.max(segs[i][6], segs[i][7]) > LEAST) wide[w++] = i;
        wide = java.util.Arrays.copyOf(wide, w);
        up = new int[n];
        down = new int[n];
        java.util.Arrays.fill(up, -1);
        java.util.Arrays.fill(down, -1);
        start = new double[n][];
        end = new double[n][];
        own = new double[n][];
        // A river goes on in the piece that begins where it ends, and only the widest one that ends there is that river.
        squares.clear();
        last = null;
        double[] sx = new double[w];
        for (int k = 0; k < w; k++) sx[k] = segs[wide[k]][0];
        for (int i : wide) for (int k = 0; k < w; k++) {
            double dx = sx[k] - segs[i][2];
            if (dx > 0.1 || dx < -0.1) continue;
            int j = wide[k];
            double dz = segs[j][1] - segs[i][3];
            if (i != j && dx * dx + dz * dz < 0.01 && (up[j] < 0 || segs[i][7] > segs[up[j]][7])) up[j] = i;
        }
        for (int j : wide) if (up[j] >= 0) down[up[j]] = j;
    }

    /** Whether the river goes on over the join without a waterfall. */
    private boolean smooth(int upper, int lower) {
        return segs[upper][5] - segs[lower][4] < 0.6;
    }

    /** The river round one point of its line: where it runs, its half-width and level, by the way along it (downstream positive). */
    private final class Reach {
        /** Five numbers per point: way, x, z, half-width, level. */
        private double[] at = new double[5 * 96];
        private int n;
        final double above, below;

        /** The start of piece {@code i}, or its end. */
        Reach(int i, boolean atEnd) {
            double gone = 0;
            int j = atEnd ? i : up[i], last = atEnd ? -1 : i;
            for (; j >= 0 && gone < WALK && (last < 0 || smooth(j, last)); last = j, j = up[j]) {
                gone += Math.hypot(segs[j][2] - segs[j][0], segs[j][3] - segs[j][1]);
                add(-gone, segs[j], 0);
            }
            above = gone;
            for (int a = 0, b = n - 1; a < b; a++, b--) for (int q = 0; q < 5; q++) {
                double t = at[5 * a + q];
                at[5 * a + q] = at[5 * b + q];
                at[5 * b + q] = t;
            }
            add(0, segs[i], atEnd ? 1 : 0);
            gone = 0;
            last = atEnd ? i : -1;
            for (j = atEnd ? down[i] : i; j >= 0 && gone < WALK && (last < 0 || smooth(last, j)); last = j, j = down[j]) {
                gone += Math.hypot(segs[j][2] - segs[j][0], segs[j][3] - segs[j][1]);
                add(gone, segs[j], 1);
            }
            below = gone;
        }

        private void add(double way, double[] s, int end) {
            if (5 * n == at.length) at = java.util.Arrays.copyOf(at, 2 * at.length);
            at[5 * n] = way;
            at[5 * n + 1] = s[2 * end];
            at[5 * n + 2] = s[2 * end + 1];
            at[5 * n + 3] = s[6 + end];
            at[5 * n++ + 4] = s[4 + end];
        }

        /** {way, x, z, half-width, level} at a way along the river, at most to where it was followed. */
        double[] at(double way) {
            int k = 0, hi = Math.max(0, n - 2);
            while (k < hi) { // the last point before the way
                int mid = (k + hi + 1) / 2;
                if (at[5 * mid] < way) k = mid; else hi = mid - 1;
            }
            int a = 5 * k, b = 5 * Math.min(k + 1, n - 1);
            double t = at[b] > at[a] ? Grid.clamp((way - at[a]) / (at[b] - at[a]), 0, 1) : 0;
            double[] out = new double[5];
            for (int q = 0; q < 5; q++) out[q] = at[a + q] + t * (at[b + q] - at[a + q]);
            return out;
        }

        /** Half-width over radius of the bend, positive where it turns from x toward z. */
        double bend(double way, double hw) {
            double sum = 0, size = Grid.clamp(1.4 * hw, 24, 80);
            double[] p = at(way);
            for (double f = 0.8; f < 1.9; f += 0.5) {
                double[] a = at(way - f * size), c = at(way + f * size);
                double ux = p[1] - a[1], uz = p[2] - a[2], vx = c[1] - p[1], vz = c[2] - p[2];
                double l = (Math.sqrt(ux * ux + uz * uz) + Math.sqrt(vx * vx + vz * vz)) / 2;
                sum += hw * Math.atan2(ux * vz - uz * vx, ux * vx + uz * vz) / Math.max(8, l);
            }
            return sum / 3;
        }

        double fall(double a, double b) {
            double[] p = at(a), q = at(b);
            return Math.max(0, p[4] - q[4]) / Math.max(20, q[0] - p[0]);
        }
    }

    /** {point bar with the sign of its bend, island, gravel, bend} at one end of a piece. */
    private double[] value(int i, boolean atEnd) {
        if (atEnd && down[i] >= 0 && smooth(i, down[i])) return value(down[i], false);
        double[] had = atEnd ? end[i] : start[i];
        if (had != null) return had;
        double hw = segs[i][atEnd ? 7 : 6], level = segs[i][atEnd ? 5 : 4];
        double[] v = new double[4];
        double most = Grid.smoothstep(WIDE_LO, WIDE_HI, hw) * Grid.smoothstep(1, 2.5, level);
        if (most > 0) {
            Reach r = new Reach(i, atEnd);
            double fall = r.fall(-110, 110);
            most *= Grid.smoothstep(END_LO, END_HI, r.above) * Grid.smoothstep(END_LO, END_HI, r.below) * (1 - Grid.smoothstep(0.012, 0.03, fall));
            if (most > 0) {
                double[] p = r.at(0);
                // The bar lies below the sharpest place: the bend a little upstream decides.
                double bend = r.bend(-0.7 * Math.min(60, hw), hw), patch = noise.noise(p[1] / 210 - 660, p[2] / 210 + 415);
                v[0] = Math.signum(bend) * most * Grid.smoothstep(BEND_LO, BEND_HI, Math.abs(bend)) * Grid.clamp(0.85 + 0.4 * patch, 0, 1);
                if (hw > BROAD_LO) {
                    double before = (r.at(-160)[3] + r.at(-110)[3] + r.at(-60)[3]) / 3, wider = hw / Math.max(1, before) - 1;
                    double flatter = Grid.clamp((r.fall(-WALK, -40) - r.fall(-40, 60)) / 0.006, -0.5, 1);
                    double spot = Grid.smoothstep(0.2, 0.6, noise.noise(p[1] / 120 + 310, p[2] / 120 - 925) + 2.5 * wider + 0.35 * flatter);
                    if (spot > 0) v[1] = most * Grid.smoothstep(BROAD_LO, BROAD_HI, hw) * (1 - Grid.smoothstep(0.06, 0.14, Math.abs(r.bend(0, hw)))) * spot;
                }
                v[2] = Grid.smoothstep(0.0005, 0.009, fall);
                v[3] = bend;
            }
        }
        if (atEnd) end[i] = v; else start[i] = v;
        return v;
    }

    /** How far along the river every piece of the same river lies from piece {@code i}; -1: another river, or too far. */
    private double[] own(int i) {
        if (own[i] != null) return own[i];
        double[] o = new double[segs.length];
        java.util.Arrays.fill(o, -1);
        double gone = 0;
        for (int j = i; j >= 0 && gone < WALK; j = up[j]) { o[j] = gone; gone += Math.hypot(segs[j][2] - segs[j][0], segs[j][3] - segs[j][1]); }
        gone = 0;
        for (int j = i; j >= 0 && gone < WALK; j = down[j]) { o[j] = gone; gone += Math.hypot(segs[j][2] - segs[j][0], segs[j][3] - segs[j][1]); }
        return own[i] = o;
    }

    /** The square of a column. Most river columns have no bar near, and the others need only a few of the pieces. */
    private Square square(int x, int z) {
        int qx = x >> 4, qz = z >> 4;
        if (last != null && last.x == qx && last.z == qz) return last;
        return last = squares.computeIfAbsent((long) qx << 32 ^ qz & 0xffffffffL, k -> {
            double mx = 16 * qx + 8, mz = 16 * qz + 8;
            int[] near = new int[wide.length], all = new int[segs.length];
            int n = 0, m = 0;
            double most = 0;
            for (int i : wide) if (within(segs[i], mx, mz, 30 + WIDEST + 12)) {
                near[n++] = i;
                double[] a = value(i, false), b = value(i, true);
                most = Math.max(most, Math.max(Math.max(Math.abs(a[0]), Math.abs(b[0])), Math.max(a[1], b[1])));
            }
            if (most <= LEAST_BAR) return new Square(qx, qz, new int[0], all);
            for (int i = 0; i < segs.length; i++) if (within(segs[i], mx, mz, Math.max(segs[i][6], segs[i][7]) + OTHER + 12)) all[m++] = i;
            return new Square(qx, qz, java.util.Arrays.copyOf(near, n), java.util.Arrays.copyOf(all, m));
        });
    }

    private static boolean within(double[] s, double px, double pz, double far) {
        double dx = s[2] - s[0], dz = s[3] - s[1], len2 = dx * dx + dz * dz;
        double t = len2 > 0 ? Grid.clamp(((px - s[0]) * dx + (pz - s[1]) * dz) / len2, 0, 1) : 0, qx = s[0] + t * dx - px, qz = s[1] + t * dz - pz;
        return qx * qx + qz * qz < far * far;
    }

    /** For tools: {point, island, gravel, bend, half-width, x, z} at the start of every wide piece. */
    List<double[]> values(Object segments) {
        prepare(segments);
        List<double[]> out = new ArrayList<>();
        for (int i : wide) {
            double[] v = value(i, false);
            out.add(new double[] {v[0], v[1], v[2], v[3], segs[i][6], segs[i][0], segs[i][1]});
        }
        return out;
    }

    /**
     * The bed (over the sea) of a column in a river's channel, {@code h} where there is no bar.
     * @param top the river's top water block over the ground's zero: ground from there on is dry  @param fade 0 beside a lake or on a delta
     */
    double apply(Object segments, int x, int z, double h, double top, double lowNoise, double fineNoise, DoubleSupplier fade) {
        prepare(segments);
        bar = false;
        if (wide.length == 0) return h;
        Square q = square(x, z);
        if (q.wide.length == 0) return h;
        double px = x + 0.5, pz = z + 0.5, best = 1.3, bestD = 0, bestHw = 0;
        int on = -1;
        for (int i : q.wide) {
            double[] s = segs[i];
            double dx = s[2] - s[0], dz = s[3] - s[1], len2 = dx * dx + dz * dz;
            double t = len2 > 0 ? Grid.clamp(((px - s[0]) * dx + (pz - s[1]) * dz) / len2, 0, 1) : 0, qx = s[0] + t * dx - px, qz = s[1] + t * dz - pz;
            double d = Math.sqrt(qx * qx + qz * qz), hw = s[6] + t * (s[7] - s[6]);
            if (d < best * hw) { best = d / hw; on = i; bestD = d; bestHw = hw; }
        }
        if (on < 0) return h;
        // Everything is a mean over the stretch of river round the column. From the nearest piece alone the bars had straight sides, where the nearest changes.
        double[] mine = own(on);
        double all = 0, point = 0, island = 0, gravelly = 0, lateral = 0, hw = 0, reach = 30 + Math.min(WIDEST, bestHw);
        for (int i : q.wide) {
            if (mine[i] < 0) continue;
            double[] s = segs[i];
            double dx = s[2] - s[0], dz = s[3] - s[1], len2 = dx * dx + dz * dz;
            if (len2 <= 0) continue;
            double t = Grid.clamp(((px - s[0]) * dx + (pz - s[1]) * dz) / len2, 0, 1), qx = s[0] + t * dx - px, qz = s[1] + t * dz - pz;
            double w = 1 - (qx * qx + qz * qz) / (reach * reach);
            if (w <= 0) continue;
            double len = Math.sqrt(len2);
            w = w * w * len * (1 - Grid.smoothstep(110, 170, mine[i]));
            double[] a = value(i, false), b = value(i, true);
            all += w;
            point += w * (a[0] + b[0]) / 2;
            island += w * (a[1] + b[1]) / 2;
            gravelly += w * (a[2] + b[2]) / 2;
            hw += w * (s[6] + s[7]) / 2;
            lateral += w * (dx * (pz - s[1]) - dz * (px - s[0])) / len;
        }
        if (all <= 0) return h;
        point /= all; island /= all; gravelly /= all; hw /= all; lateral /= all;
        double inside = Math.signum(point) * lateral / hw; // 1 at the inner bank, -1 at the outer one
        point = inside > 0 ? Math.abs(point) : 0;
        if (point <= LEAST_BAR && island <= LEAST_BAR) return h;
        double away = fade.getAsDouble();
        if (away <= 0) return h;
        // The mouth of any other river stays open.
        double other = 1e9;
        for (int i : q.all) {
            if (mine[i] >= 0) continue;
            double[] o = segs[i];
            double dx = o[2] - o[0], dz = o[3] - o[1], len2 = dx * dx + dz * dz;
            double t = len2 > 0 ? Grid.clamp(((px - o[0]) * dx + (pz - o[1]) * dz) / len2, 0, 1) : 0, qx = o[0] + t * dx - px, qz = o[1] + t * dz - pz;
            other = Math.min(other, Math.sqrt(qx * qx + qz * qz) - o[6] - t * (o[7] - o[6]));
        }
        away *= Grid.smoothstep(1, OTHER, other);
        double edge = Math.max(1, bestHw + Math.min(ColumnSampler.LOW_BAY * bestHw, ColumnSampler.LOW_BAY_MAX) * lowNoise + Math.min(ColumnSampler.FINE_BAY * bestHw, ColumnSampler.FINE_BAY_MAX) * fineNoise);
        // A bar grows out of the bed that is there: a weak one is a slight swell, a full one stands out of the water.
        double share = Math.max(Grid.smoothstep(LEAST_BAR, 0.6, point) * Grid.smoothstep(0, 0.35, inside) * (1 - Grid.smoothstep(0.3, 1, Math.max(0, edge - bestD) / (INNER * hw))),
                Grid.smoothstep(LEAST_BAR, 0.6, island) * (1 - Grid.smoothstep(0.15, ISLAND, Math.abs(lateral) / hw))) * away;
        if (share <= 0) return h;
        double bed = h - top, v = bed + share * (CREST - bed);
        // Lumps and hollows on the bar, not on the bed beside it.
        v += (0.35 * noise.noise(x / 17.0 + 45, z / 17.0 - 72) + 0.18 * noise.noise(x / 6.0 - 12, z / 6.0 + 33)) * Grid.smoothstep(0.4, 0.9, share);
        if (top + v <= h + 0.3) return h;
        bar = true;
        gravel = Grid.clamp(0.25 + 0.5 * gravelly + (island > point ? 0.15 : 0), 0, 0.9);
        return top + v;
    }
}
