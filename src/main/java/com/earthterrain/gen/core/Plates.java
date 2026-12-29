package com.earthterrain.gen.core;

import java.util.concurrent.ConcurrentHashMap;

/**
 * Stage 0: a simple tectonic plate map (G1.9.10). One seeded plate per cell of a coarse grid, jittered, each with a
 * drift and a slow spin. Every point belongs to its nearest plate (after a warp that bends the borders), and a
 * border's type follows from how the two plates move against each other at that point: toward each other
 * (colliding), apart, or past each other (sliding). Because plates spin, one border can change type along its length.
 *
 * <p>Nothing is simulated over time and nothing depends on a region: a point reads only the plates around it, so the
 * result is the same wherever and in whatever order it is asked for. All fields are continuous. Fields of a border
 * fade out where a third plate takes over, so belts taper into plate corners instead of being cut off.
 * Coordinates are belt coordinates ({@link RangeField#beltCoords}, 1 = 8192 blocks).
 */
public final class Plates {
    /** Plate grid spacing (region units) and how far a plate's centre wanders in its cell (share of the cell). */
    static final double SIZE = 2.7;
    static final double JITTER = 0.8;
    /** Border bending: amplitude (region units) and frequency. */
    static final double BEND = 0.75, BEND_FREQ = 0.3;
    /** Closing speed at which a border starts to count as colliding or opening, and where it is fully so. */
    static final double TYPE_LO = 0.05, TYPE_HI = 0.6;
    /** How far past a plate corner a border's fields reach (region units). */
    static final double CORNER = 0.55;
    /** Half widths (region units) of a range's core and foothills, a rift, and a sliding fault zone. */
    static final double CORE_W = 0.38, FOOT_W = 1.1;
    static final double RIFT_W = 0.3, FAULT_W = 0.12;
    /** Outer edge of a rift's raised shoulders, and half width of the hills along a sliding fault (region units). */
    static final double SHOULDER_W = 0.8, SLIDE_FOOT_W = 0.45;
    /** Only plates this much further away than the nearest one can matter here. */
    private static final double REACH = 2.9;

    /** Centre, drift (region units per time), spin about the centre, and how old and hard its crust is (0..1). */
    record Plate(double x, double y, double vx, double vy, double spin, double crust) {}

    /**
     * What the plates do at a point.
     * {@code core}/{@code foothill}: range belt on colliding borders, 0..1 ({@link RangeField.Belt}).
     * {@code strike}: direction (radians) of the borders here, the fold direction.
     * {@code rift}, {@code fault}: 0..1 on borders that open and that slide.
     * {@code crust}: 0 young and soft (sediment) .. 1 old and hard (shield), blended over borders.
     */
    public record Sample(double core, double foothill, double strike, double rift, double fault, double crust,
                         double sideCore, double sideFoot) {
        /** Smooth uplift: 1 on a range's axis, 0 inside a plate, down to -1 in a rift. */
        public double uplift() {
            return foothill - rift * (1 - foothill);
        }

        /** 0..1: where melt reaches the surface: rifts, and the flanks of ranges beside the folded core. */
        public double volcanic() {
            return Math.max(rift, 0.7 * Grid.smoothstep(0.1, 0.4, foothill) * (1 - Grid.smoothstep(0.1, 0.5, core)));
        }
    }

    private final long seed;
    private final Simplex bendA, bendB;
    /** The 25 plates around a grid cell, and the distances between their centres (row by row). */
    private record Near(Plate[] plates, double[] apart) {}

    private final ConcurrentHashMap<Long, Near> around = new ConcurrentHashMap<>();
    /** The one asked for last: neighbouring points nearly always lie in the same cell. */
    private volatile Last last = new Last(0, 0, null);
    private record Last(int gx, int gy, Near near) {}

    /** A strike at a cell's centre ({@link #cellStrike}) with its cosine and sine. */
    record Strike(int cx, int cy, double cos, double sin) {}

    /** Strikes of the cells asked for last, by the low bits of their position. Others are worked out again, always the same. */
    private final Strike[] strikes = new Strike[STRIKES * STRIKES];
    private static final int STRIKES = 64;

    /** Work arrays for the plates {@link #near} a point. New ones per call were most of the memory a region made (G5.2.11). */
    private static final class Work {
        final double[] d = new double[25];
        final int[] ps = new int[25];
    }

    private static final ThreadLocal<Work> WORK = ThreadLocal.withInitial(Work::new);

    Plates(long seed) {
        this.seed = Simplex.mix(seed ^ 0x504C415445L);
        bendA = new Simplex(Simplex.mix(this.seed + 1));
        bendB = new Simplex(Simplex.mix(this.seed + 2));
    }

    private Plate plate(int gx, int gy) {
        double x = (gx + 0.5 + JITTER * (Simplex.hash01(seed + 10, gx, gy) - 0.5)) * SIZE;
        double y = (gy + 0.5 + JITTER * (Simplex.hash01(seed + 11, gx, gy) - 0.5)) * SIZE;
        double dir = 2 * Math.PI * Simplex.hash01(seed + 12, gx, gy), speed = 0.4 + 0.6 * Simplex.hash01(seed + 13, gx, gy);
        double spin = (Simplex.hash01(seed + 14, gx, gy) - 0.5) * 0.5 / SIZE;
        return new Plate(x, y, speed * Math.cos(dir), speed * Math.sin(dir), spin, Simplex.hash01(seed + 15, gx, gy));
    }

    /** The 5 x 5 plates around a grid cell; the nearest plate and all that matter are always among them. */
    private Near near(double qx, double qy) {
        int gx = (int) Math.floor(qx / SIZE), gy = (int) Math.floor(qy / SIZE);
        Last l = last;
        if (l.near != null && l.gx == gx && l.gy == gy) return l.near;
        long key = ((long) gx << 32) ^ (gy & 0xFFFFFFFFL);
        Near v = around.get(key);
        if (v == null) {
            Plate[] p = new Plate[25];
            for (int k = 0; k < 25; k++) p[k] = plate(gx + k % 5 - 2, gy + k / 5 - 2);
            double[] apart = new double[25 * 25];
            for (int k = 0; k < apart.length; k++) apart[k] = Math.hypot(p[k / 25].x - p[k % 25].x, p[k / 25].y - p[k % 25].y);
            around.put(key, v = new Near(p, apart));
        }
        last = new Last(gx, gy, v);
        return v;
    }

    double bendX(double x, double y) {
        return x + BEND * bendA.fbm(x * BEND_FREQ, y * BEND_FREQ, 3);
    }

    double bendY(double x, double y) {
        return y + BEND * bendB.fbm(x * BEND_FREQ, y * BEND_FREQ, 3);
    }

    /** Distance to the nearest plate border (region units, before bending), any type. Its contours follow the borders. */
    public double borderDistance(double x, double y) {
        return bentDistance(bendX(x, y), bendY(x, y));
    }

    /** {@link #borderDistance} of a point given by its {@link #bendX} and {@link #bendY}: half the work, and {@link #bentBelts} needs them too. */
    double bentDistance(double qx, double qy) {
        Near near = near(qx, qy);
        Plate[] ps = near.plates;
        int a = 0;
        double da = Double.MAX_VALUE;
        double[] d = WORK.get().d;
        for (int k = 0; k < ps.length; k++) {
            d[k] = sq(qx - ps[k].x) + sq(qy - ps[k].y);
            if (d[k] < da) { da = d[k]; a = k; }
        }
        double best = Double.MAX_VALUE;
        for (int k = 0; k < ps.length; k++) if (k != a) best = Math.min(best, (d[k] - da) / (2 * near.apart[25 * a + k]));
        return best;
    }

    /** Strike at the centre of a cell of side {@code cell} (always the same one, {@link Terrain#STRIKE_CELL}), remembered. */
    Strike cellStrike(int cx, int cy, double cell) {
        int slot = (cy & STRIKES - 1) * STRIKES + (cx & STRIKES - 1);
        Strike st = strikes[slot];
        if (st == null || st.cx != cx || st.cy != cy) {
            double a = at((cx + 0.5) * cell, (cy + 0.5) * cell).strike();
            strikes[slot] = st = new Strike(cx, cy, Math.cos(a), Math.sin(a));
        }
        return st;
    }

    public Sample at(double x, double y) {
        return at(x, y, bendX(x, y), bendY(x, y), true);
    }

    /**
     * The same range belt and side ranges without the rest ({@code strike} and {@code crust} are NaN): what the ground needs at
     * every point, at a fraction of the cost (G1.5.5.35).
     */
    Sample belts(double x, double y) {
        return at(x, y, bendX(x, y), bendY(x, y), false);
    }

    /** {@link #belts} of a point given by its {@link #bendX} and {@link #bendY}. */
    Sample bentBelts(double qx, double qy) {
        return at(Double.NaN, Double.NaN, qx, qy, false);
    }

    /** (x, y) are only read for {@code all}. */
    private Sample at(double x, double y, double qx, double qy, boolean all) {
        Near around = near(qx, qy);
        Plate[] near = around.plates;
        Work work = WORK.get();
        int[] ps = work.ps;
        double[] d = work.d;
        double min2 = Double.MAX_VALUE;
        for (int k = 0; k < near.length; k++) min2 = Math.min(min2, d[k] = sq(qx - near[k].x) + sq(qy - near[k].y));
        // Exact distances (hypot is slow) only for the plates that can matter.
        double min = Double.MAX_VALUE, far = sq(Math.sqrt(min2) + REACH + 1e-6);
        int n = 0;
        for (int k = 0; k < near.length; k++) {
            if (d[k] > far) continue;
            ps[n] = k;
            d[n] = Math.hypot(qx - near[k].x, qy - near[k].y);
            min = Math.min(min, d[n++]);
        }
        double crust = 0, crustW = 0;
        int close = 0;
        for (int k = 0; k < n; k++) {
            int p = ps[k];
            double dist = d[k];
            if (dist > min + REACH) continue;
            ps[close] = p;
            d[close++] = dist;
            if (!all) continue;
            double w = sq(1 - (dist - min) / REACH);
            w = w * w * w;
            crust += w * near[p].crust;
            crustW += w;
        }
        n = close;
        // The three nearest: the nearest of all plates but two is one of them.
        int n0 = -1, n1 = -1, n2 = -1;
        for (int k = 0; k < n; k++) {
            if (n0 < 0 || d[k] < d[n0]) { n2 = n1; n1 = n0; n0 = k; }
            else if (n1 < 0 || d[k] < d[n1]) { n2 = n1; n1 = k; }
            else if (n2 < 0 || d[k] < d[n2]) n2 = k;
        }
        // The bending turns and stretches borders: its slope here carries border directions back to the map.
        double e = 0.01, xx = 0, xy = 0, yx = 0, yy = 0;
        if (all) {
            xx = (bendX(x + e, y) - qx) / e; xy = (bendX(x, y + e) - qx) / e; yx = (bendY(x + e, y) - qy) / e; yy = (bendY(x, y + e) - qy) / e;
        }

        double noCore = 1, noFoot = 1, noRift = 1, noFault = 1, noSideCore = 1, noSideFoot = 1, c2 = 0, s2 = 0;
        for (int i = 0; i < n; i++) for (int j = i + 1; j < n; j++) {
            int k3 = n0 != i && n0 != j ? n0 : n1 != i && n1 != j ? n1 : n2;
            double third = k3 < 0 ? Double.MAX_VALUE : d[k3], past = Math.max(d[i], d[j]) - third;
            if (past >= CORNER) continue; // most pairs: another plate lies between them
            double s = around.apart[25 * ps[i] + ps[j]], off = Math.abs(d[i] * d[i] - d[j] * d[j]) / (2 * s);
            if (!all && off >= FOOT_W * 1.2) continue;
            Plate a = near[ps[i]], b = near[ps[j]];
            double nx = (b.x - a.x) / s, ny = (b.y - a.y) / s;
            double here = 1 - Grid.smoothstep(0, CORNER, past);
            // Faint weight so that the direction is defined everywhere, also far from any range.
            double w = 1e-3 * here / (0.05 + off * off);
            if (here > 0 && off < FOOT_W * 1.2) {
                double rx = a.vx - a.spin * (qy - a.y) - b.vx + b.spin * (qy - b.y);
                double ry = a.vy + a.spin * (qx - a.x) - b.vy - b.spin * (qx - b.x);
                double closing = rx * nx + ry * ny, sliding = Math.abs(ry * nx - rx * ny);
                double hit = Grid.smoothstep(TYPE_LO, TYPE_HI, closing), open = Grid.smoothstep(TYPE_LO, TYPE_HI, -closing);
                double wide = 0.6 + 0.4 * Grid.smoothstep(TYPE_LO, 1.4, closing) + 0.2 * hit;
                double foot = here * hit * (1 - Grid.smoothstep(0, FOOT_W * wide, off));
                noCore *= 1 - here * hit * (1 - Grid.smoothstep(0, CORE_W * wide, off));
                noFoot *= 1 - foot;
                noRift *= 1 - here * open * (1 - Grid.smoothstep(0, RIFT_W, off));
                noFault *= 1 - here * (1 - hit) * (1 - open) * Grid.smoothstep(0.1, 0.6, sliding) * (1 - Grid.smoothstep(0, FAULT_W, off));
                // G1.9.20: lower ranges on the other border types, so no plate interior stays flat for 20 km.
                // Rift shoulders: raised flanks either side of the rift floor. Sliding faults: a narrow pressure ridge.
                double shoulder = here * open * Grid.smoothstep(RIFT_W * 0.5, RIFT_W * 1.2, off) * (1 - Grid.smoothstep(RIFT_W * 1.2, SHOULDER_W, off));
                double slide = here * (1 - hit) * (1 - open) * Grid.smoothstep(0.1, 0.6, sliding);
                noSideCore *= 1 - Math.max(shoulder * (1 - Grid.smoothstep(0, 0.25, Math.abs(off - RIFT_W * 1.5))),
                        slide * (1 - Grid.smoothstep(0, FAULT_W * 1.5, off)));
                noSideFoot *= 1 - Math.max(shoulder, slide * (1 - Grid.smoothstep(0, SLIDE_FOOT_W, off)));
                w += foot;
            }
            if (!all || w <= 0) continue;
            double st = Math.atan2(nx * xx + ny * yx, -(nx * xy + ny * yy)); // across the border, turned a quarter
            c2 += w * Math.cos(2 * st);
            s2 += w * Math.sin(2 * st);
        }
        return new Sample(1 - noCore, 1 - noFoot, all ? 0.5 * Math.atan2(s2, c2) : Double.NaN, 1 - noRift, 1 - noFault, all ? crust / crustW : Double.NaN,
                1 - noSideCore, 1 - noSideFoot);
    }

    /** Distance behind a colliding border at which the diving plate melts, half width of that line, reach of a rift's melt (region units). */
    static final double ARC_OFF = 0.5, ARC_W = 0.17, RIFT_MELT = 0.5;

    /** Where rock melts under the surface, each 0..1: {@code arc} behind a border where one plate dives, {@code rift} where plates part. */
    public record Melt(double arc, double rift) {}

    /**
     * Melt at a point (G4.1.1.1). Of two colliding plates the one with the younger, softer crust dives, so only the other
     * one gets an arc, {@link #ARC_OFF} behind the border. Old hard crust is too light to dive: two such plates only fold.
     */
    public Melt melt(double x, double y) {
        double qx = bendX(x, y), qy = bendY(x, y);
        Plate[] ps = near(qx, qy).plates;
        Plate a = ps[0];
        double da = Double.MAX_VALUE;
        for (Plate p : ps) {
            double d = Math.hypot(qx - p.x, qy - p.y);
            if (d < da) { da = d; a = p; }
        }
        double arc = 0, rift = 0;
        for (Plate b : ps) {
            if (b == a) continue;
            double db = Math.hypot(qx - b.x, qy - b.y), sx = b.x - a.x, sy = b.y - a.y, s = Math.hypot(sx, sy);
            double off = (db * db - da * da) / (2 * s);
            if (off > ARC_OFF + ARC_W) continue;
            double third = Double.MAX_VALUE;
            for (Plate p : ps) if (p != a && p != b) third = Math.min(third, Math.hypot(qx - p.x, qy - p.y));
            double here = 1 - Grid.smoothstep(0, CORNER, db - third);
            double rx = a.vx - a.spin * (qy - a.y) - b.vx + b.spin * (qy - b.y);
            double ry = a.vy + a.spin * (qx - a.x) - b.vy - b.spin * (qx - b.x);
            double closing = (rx * sx + ry * sy) / s;
            double dives = Grid.smoothstep(0, 0.12, a.crust - b.crust) * (1 - Grid.smoothstep(0.6, 0.75, b.crust));
            arc = Math.max(arc, here * dives * Grid.smoothstep(TYPE_LO, TYPE_HI, closing) * (1 - Grid.smoothstep(0, ARC_W, Math.abs(off - ARC_OFF))));
            rift = Math.max(rift, here * Grid.smoothstep(TYPE_LO, TYPE_HI, -closing) * (1 - Grid.smoothstep(0, RIFT_MELT, off)));
        }
        return new Melt(arc, rift);
    }

    /** Which plate a point lies on, as a number: the same for all its points, never the same for two plates (G4.2.1). Read-only. */
    public long idAt(double x, double y) {
        double qx = bendX(x, y), qy = bendY(x, y);
        int gx = (int) Math.floor(qx / SIZE), gy = (int) Math.floor(qy / SIZE), best = 0;
        Plate[] ps = near(qx, qy).plates;
        double min = Double.MAX_VALUE;
        for (int k = 0; k < ps.length; k++) {
            double d = sq(qx - ps[k].x) + sq(qy - ps[k].y);
            if (d < min) { min = d; best = k; }
        }
        return (long) (gx + best % 5 - 2) << 32 ^ (gy + best / 5 - 2 & 0xFFFFFFFFL);
    }

    /** What two plates ({@link #idAt}) do where they meet: speed toward each other (negative: apart) and past each other, and their crusts. */
    public record Meeting(double closing, double sliding, double crustA, double crustB) {}

    /** The {@link Meeting} of two plates at a point of their border. Read-only. */
    public Meeting meeting(long idA, long idB, double x, double y) {
        Plate a = plate((int) (idA >> 32), (int) idA), b = plate((int) (idB >> 32), (int) idB);
        double qx = bendX(x, y), qy = bendY(x, y), s = Math.hypot(b.x - a.x, b.y - a.y), nx = (b.x - a.x) / s, ny = (b.y - a.y) / s;
        double rx = a.vx - a.spin * (qy - a.y) - b.vx + b.spin * (qy - b.y);
        double ry = a.vy + a.spin * (qx - a.x) - b.vy - b.spin * (qx - b.x);
        return new Meeting(rx * nx + ry * ny, Math.abs(ry * nx - rx * ny), a.crust, b.crust);
    }

    /** The plate a point lies on. */
    Plate plateAt(double x, double y) {
        double qx = bendX(x, y), qy = bendY(x, y);
        Plate best = null;
        double min = Double.MAX_VALUE;
        for (Plate p : near(qx, qy).plates) {
            double d = sq(qx - p.x) + sq(qy - p.y);
            if (d < min) { min = d; best = p; }
        }
        return best;
    }

    /** How that plate moves at the point (region units per time), its spin included. */
    double[] drift(Plate p, double x, double y) {
        return new double[] {p.vx - p.spin * (bendY(x, y) - p.y), p.vy + p.spin * (bendX(x, y) - p.x)};
    }

    private static double sq(double v) {
        return v * v;
    }
}
