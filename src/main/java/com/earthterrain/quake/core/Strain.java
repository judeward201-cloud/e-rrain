package com.earthterrain.quake.core;

import com.earthterrain.gen.core.Simplex;
import java.util.ArrayList;
import java.util.List;

/**
 * What happens to the {@link Spots} of a square of land, day after day (G4.2.3). Each loads up as fast as its plates move and breaks when it is full: a quake,
 * as strong as the load it held. A break empties the spot and all rock in it, takes along neighbours that are nearly full, and passes load on to those
 * around, which seeps in within {@link Quakes#SPAN} days, fast at first: those that were nearly full follow as aftershocks.
 *
 * <p>Always worked out from {@link #BEGIN} on, one break after the other, so everybody gets the same whatever they ask first. There is no draw in it.
 */
final class Strain {
    /** The day the reckoning starts, a little before the world does, so that the first days have aftershocks too. */
    static final double BEGIN = -16;
    /** Load passed on beside a break, of a full one; days in which most of it seeps in. */
    static final double PASSED = 0.5, SOON = 0.03;
    /** A break runs on into spots this full; load that stays in one that broke with another. */
    static final double RUNS_ON = 0.92, LEFT = 0.2;
    /** Quakes kept in memory at most; from this magnitude on they are kept for good. */
    private static final int KEPT = 20_000;
    static final double STRONG = 5;
    private static final double SEEPS = Math.log1p(Quakes.SPAN / SOON);

    private final Spots s;
    /** Load at a day, load passed on by the last breaks around and the day of it, next break, how often it broke. */
    private final double[] load, since, passed, passedOn, next;
    private final int[] broke;
    /** The strongest quake whose load it got: number and magnitude. */
    private final long[] from;
    private final double[] fromSize;
    /** No spot breaks before this day. */
    private double quietTo = BEGIN;
    private double keptFrom = BEGIN;
    private volatile double upTo = BEGIN;
    private final List<Quake> quakes = new ArrayList<>(), strong = new ArrayList<>();

    Strain(Spots s) {
        this.s = s;
        load = new double[s.n]; since = new double[s.n]; passed = new double[s.n]; passedOn = new double[s.n]; next = new double[s.n];
        broke = new int[s.n]; from = new long[s.n]; fromSize = new double[s.n];
        for (int k = 0; k < s.n; k++) {
            load[k] = Spots.hash(Simplex.mix(s.seed + k), 9); // how long ago it last broke when the world began
            since[k] = BEGIN;
            next[k] = full(k, BEGIN);
        }
    }

    /** The same moment, to look ahead with. */
    synchronized Strain copy() {
        Strain c = new Strain(s);
        System.arraycopy(load, 0, c.load, 0, s.n); System.arraycopy(since, 0, c.since, 0, s.n); System.arraycopy(passed, 0, c.passed, 0, s.n);
        System.arraycopy(passedOn, 0, c.passedOn, 0, s.n); System.arraycopy(next, 0, c.next, 0, s.n); System.arraycopy(broke, 0, c.broke, 0, s.n);
        System.arraycopy(from, 0, c.from, 0, s.n); System.arraycopy(fromSize, 0, c.fromSize, 0, s.n);
        c.upTo = upTo;
        c.keptFrom = keptFrom;
        c.quakes.addAll(quakes);
        c.strong.addAll(strong);
        return c;
    }

    double upTo() {
        return upTo;
    }

    /** Quakes after a day, up to and with another, in order of time. */
    synchronized List<Quake> between(double a, double b) {
        if (a < keptFrom && keptFrom > BEGIN) return new Strain(s).only(a, b);
        run(b, true);
        return cut(quakes, a, b);
    }

    /** The same of the strong ones, however long ago. */
    synchronized List<Quake> strong(double a, double b) {
        run(b, true);
        return cut(strong, a, b);
    }

    private List<Quake> only(double a, double b) {
        run(a, false);
        quakes.clear();
        run(b, false);
        return List.copyOf(quakes);
    }

    private static List<Quake> cut(List<Quake> all, double a, double b) {
        int i = first(all, a), j = first(all, b);
        return i >= j ? List.of() : List.copyOf(all.subList(i, j));
    }

    /** Index of the first quake after a day. */
    private static int first(List<Quake> all, double day) {
        int lo = 0, hi = all.size();
        while (lo < hi) {
            int m = (lo + hi) >>> 1;
            if (all.get(m).day() <= day) lo = m + 1; else hi = m;
        }
        return lo;
    }

    private void run(double to, boolean drop) {
        while (to >= quietTo) {
            int k = -1;
            double day = Double.POSITIVE_INFINITY;
            for (int i = 0; i < next.length; i++) if (next[i] < day) { k = i; day = next[i]; }
            quietTo = day;
            if (day > to) break;
            breaks(k, day);
            if (drop && quakes.size() >= KEPT) {
                keptFrom = quakes.get(KEPT / 2 - 1).day();
                quakes.subList(0, KEPT / 2).clear();
            }
        }
        upTo = Math.max(upTo, to);
    }

    private static double seeped(double days) {
        return days <= 0 ? 0 : days >= Quakes.SPAN ? 1 : Math.log1p(days / SOON) / SEEPS;
    }

    private double load(int k, double day) {
        return load[k] + s.speed[k] * (day - since[k]) + passed[k] * seeped(day - passedOn[k]);
    }

    /** The day it will be full if nothing else happens. */
    private double full(int k, double now) {
        double end = passedOn[k] + Quakes.SPAN;
        if (passed[k] == 0 || now >= end || load(k, end) < 1) return Math.max(now, since[k] + (1 - load[k] - passed[k]) / s.speed[k]);
        double lo = now, hi = end;
        for (int i = 0; i < 46; i++) {
            double m = (lo + hi) / 2;
            if (load(k, m) < 1) lo = m; else hi = m;
        }
        return hi;
    }

    private void breaks(int k, double day) {
        // Load that came from a quake more than from the plates since then: it follows that one.
        boolean follows = passed[k] * seeped(day - passedOn[k]) > s.speed[k] * (day - passedOn[k]) && day - passedOn[k] <= Quakes.SPAN;
        long main = from[k];
        double mainSize = fromSize[k];
        double own = s.length[k];
        // Neighbours of its own size that are nearly full go along: after a long quiet time there are more of them.
        double[] sum = {own * s.holds[k], s.x[k] * own, s.z[k] * own, s.depth[k] * own, own};
        List<Integer> along = new ArrayList<>();
        s.near(s.x[k], s.z[k], own * 2.5, i -> {
            double len = s.length[i];
            if (i == k || len < own / 4 || len > own * 4 || apart(i, s.x[k], s.z[k], s.depth[k], s.alongX[k], s.alongZ[k], own) > len / 2 + own / 10 || load(i, day) < RUNS_ON) return;
            along.add(i);
            sum[0] += len * s.holds[i]; sum[1] += s.x[i] * len; sum[2] += s.z[i] * len; sum[3] += s.depth[i] * len; sum[4] += len;
        });
        double most = s.cause[k] == Quake.Cause.INSIDE ? Spots.INSIDE_MAX : Faults.Kind.valueOf(s.cause[k].name()).max;
        double m = Math.min(most, Shaking.magnitude(sum[0]));
        double x = sum[1] / sum[4], z = sum[2] / sum[4], deep = sum[3] / sum[4], len = Shaking.breaks(m), ax = s.alongX[k], az = s.alongZ[k];
        boolean after = follows && m < mainSize;
        Quake q = new Quake(Simplex.mix(Simplex.mix(s.seed + k) ^ broke[k]) | 1, day, x, z, deep, Math.max(100, deep - len / 3), m, s.cause[k], ax, az, len, after ? main : 0);
        quakes.add(q);
        if (m >= STRONG) strong.add(q);
        long source = after ? main : q.id();
        double sourceSize = after ? mainSize : m;
        for (int i : along) empty(i, day, LEFT);
        s.near(x, z, len * 3, i -> {
            if (i == k || s.length[i] > len * 4) return;
            double r = apart(i, x, z, deep, ax, az, len);
            if (r > len * 2.5) return;
            if (r < len / 4) {
                if (s.length[i] < len) empty(i, day, Math.min(LEFT, load(i, day)));
                return;
            }
            double share = Math.min(1, len * len / (s.length[i] * s.length[i])), off = r / len + 0.75;
            double more = PASSED * share / (off * off * off);
            if (more < 0.002) return;
            double now = load(i, day), rest = passed[i] * (1 - seeped(day - passedOn[i]));
            boolean kept = from[i] != 0 && day - passedOn[i] < Quakes.SPAN && fromSize[i] > sourceSize;
            load[i] = now;
            since[i] = day;
            passed[i] = Math.min(0.6, rest + more);
            passedOn[i] = day;
            if (!kept) { from[i] = source; fromSize[i] = sourceSize; }
            next[i] = full(i, day);
        });
        broke[k]++;
        empty(k, day, 0);
    }

    private void empty(int k, double day, double left) {
        load[k] = left;
        since[k] = day;
        passed[k] = 0;
        from[k] = 0;
        next[k] = full(k, day);
    }

    /** Blocks between the middle of a spot and a stretch of broken rock. */
    private double apart(int i, double x, double z, double deep, double ax, double az, double len) {
        double hx = ax * len / 2, hz = az * len / 2;
        return Math.hypot(Faults.toSegment(s.x[i], s.z[i], x - hx, z - hz, x + hx, z + hz), s.depth[i] - deep);
    }

    /** How full each spot is that would be noticed at a place if it broke. */
    synchronized void loads(double day, double x, double z, double strength, List<Quakes.Load> out) {
        run(day, true);
        double now = upTo; // it cannot go back
        for (int k = 0; k < s.n; k++) {
            double m = Shaking.magnitude(s.length[k] * s.holds[k]), len = Shaking.breaks(m);
            Quake q = new Quake(1, next[k], s.x[k], s.z[k], s.depth[k], Math.max(100, s.depth[k] - len / 3), m, s.cause[k], s.alongX[k], s.alongZ[k], len, 0);
            double here = Shaking.at(q, x, z, 0);
            if (here >= strength) out.add(new Quakes.Load(q, Math.min(1, load(k, now)), here));
        }
    }
}
