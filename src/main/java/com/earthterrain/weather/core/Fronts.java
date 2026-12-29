package com.earthterrain.weather.core;

/**
 * Fronts of a mid-latitude low, as geometry around the low (no state of their own): a cold front trailing behind it on
 * the equator side, a warm front ahead, and the warm sector between them. A mature low has both; they grow over its
 * first half day and shorten as it occludes after day two. Tropical lows have none.
 *
 * <p>Directions use the low's heading {@code h} and its "right" side {@code r} (h turned toward the equator by the
 * spin): the cold front points along -0.4h + r, the warm front along 0.8h + 0.6r.
 */
public final class Fronts {
    private Fronts() {}

    /** Effects summed over all lows at one point. */
    public static final class Effect {
        /** Extra lift-cooling (°C): narrow and strong on the cold front, broad and gentle ahead of the warm front. */
        public double lift;
        /** Temperature offset of the air mass (°C): warm sector +, behind the cold front -. */
        public double temp;
        /** Extra instability on the cold front (squall lines, thunderstorms). */
        public double instab;
        /** 0..1 how close to a cold front (gusts). */
        public double squall;

        void clear() { lift = temp = instab = squall = 0; }
    }

    /** 0..1 how developed the fronts are. */
    public static double strength(AtmosphereGrid.Low l) {
        if (l.tropical) return 0;
        return clamp((l.age - 0.15) / 0.4, 0, 1) * clamp(l.depth / 12, 0, 1);
    }

    /** Fronts shorten as the low occludes (from day 2). */
    static double length(AtmosphereGrid.Low l) {
        return l.age < 2 ? 1 : Math.max(0.3, 1 - (l.age - 2) * 0.4);
    }

    /** Unit heading of the low (east-ish for spin +1 when it has none yet). */
    static double[] heading(AtmosphereGrid.Low l, int spin) {
        double s = Math.hypot(l.hu, l.hv);
        return s < 1e-6 ? new double[] {spin >= 0 ? 1 : -1, 0} : new double[] {l.hu / s, l.hv / s};
    }

    /** Unit direction of the cold front (index 0) and warm front (index 1) from the low's centre. */
    public static double[][] directions(AtmosphereGrid.Low l, int spin) {
        double[] h = heading(l, spin);
        int sg = spin >= 0 ? 1 : -1;
        double rx = -h[1] * sg, rz = h[0] * sg;
        double cx = -0.4 * h[0] + rx, cz = -0.4 * h[1] + rz, cs = Math.hypot(cx, cz);
        double wx = 0.8 * h[0] + 0.6 * rx, wz = 0.8 * h[1] + 0.6 * rz, ws = Math.hypot(wx, wz);
        return new double[][] {{cx / cs, cz / cs}, {wx / ws, wz / ws}};
    }

    /** Cold front reaches 2.5 radii, warm front 1.6 radii (both from 0.2 radii off the centre). */
    public static double coldLength(AtmosphereGrid.Low l) { return 2.5 * l.radius * length(l); }

    public static double warmLength(AtmosphereGrid.Low l) { return 1.6 * l.radius * length(l); }

    /** The front nearest a point: which kind, how far, which way, and the low it belongs to. */
    public record Nearest(boolean cold, double distance, double dx, double dz, AtmosphereGrid.Low low) {
        /** Compass bearing from the point to the front, degrees (0 = north, 90 = east). */
        public double bearingDeg() {
            return (Math.toDegrees(Math.atan2(dx, -dz)) + 360) % 360;
        }
    }

    /** Nearest cold or warm front of the lows that have fronts, or null if none has. */
    public static Nearest nearest(Iterable<AtmosphereGrid.Low> lows, double x, double z, int spin) {
        Nearest best = null;
        for (AtmosphereGrid.Low l : lows) {
            if (strength(l) <= 0) continue;
            double[][] dir = directions(l, spin);
            for (int f = 0; f < 2; f++) {
                double len = f == 0 ? coldLength(l) : warmLength(l), a0 = 0.2 * l.radius;
                if (len <= a0) continue;
                double ax = l.x + dir[f][0] * a0, az = l.z + dir[f][1] * a0;
                double bx = l.x + dir[f][0] * len, bz = l.z + dir[f][1] * len;
                double vx = bx - ax, vz = bz - az, t = ((x - ax) * vx + (z - az) * vz) / (vx * vx + vz * vz);
                t = Math.max(0, Math.min(1, t));
                double px = ax + t * vx - x, pz = az + t * vz - z, d = Math.hypot(px, pz);
                if (best == null || d < best.distance) best = new Nearest(f == 0, d, px, pz, l);
            }
        }
        return best;
    }

    /** Adds the fronts of low {@code l} at block (x, z) to {@code e}; for many points of one low use {@link Shape}. */
    public static void add(AtmosphereGrid.Low l, double x, double z, int spin, Effect e) {
        Shape s = Shape.of(l, spin);
        if (s != null) s.add(x, z, e);
    }

    /** The fronts of one low as it is now, with everything worked out that is the same at every point. */
    public static final class Shape {
        private final double lx, lz, r, s, start, lc, lw, cx, cz, wx, wz, bx, bz, reach;
        private final int sg;

        private Shape(AtmosphereGrid.Low l, int spin, double strength) {
            lx = l.x; lz = l.z; r = l.radius; s = strength;
            double[][] d = directions(l, spin);
            cx = d[0][0]; cz = d[0][1]; wx = d[1][0]; wz = d[1][1];
            start = 0.2 * r; lc = coldLength(l); lw = warmLength(l);
            sg = spin >= 0 ? 1 : -1;
            // Where the cold air ends: 100 degrees past the cold front, 175 past the warm one, so both sectors are under half a turn
            // and the sides of three lines tell them apart.
            double t = Math.toRadians(100) * sg, ct = Math.cos(t), st = Math.sin(t);
            bx = cx * ct - cz * st; bz = cx * st + cz * ct;
            reach = sq(3.2 * r);
        }

        /** Null for a low without fronts. */
        public static Shape of(AtmosphereGrid.Low l, int spin) {
            double s = strength(l);
            return s <= 0 ? null : new Shape(l, spin, s);
        }

        /** Adds the fronts at block (x, z) to {@code e}. */
        public void add(double x, double z, Effect e) {
            double dx = x - lx, dz = z - lz;
            double d2 = dx * dx + dz * dz;
            if (d2 > reach) return;

            // Cold front: a narrow band of strong lift and instability along the segment.
            double tc = dx * cx + dz * cz;
            if (tc > start - 0.3 * r && tc < lc + 0.3 * r) {
                double along = clamp(tc, start, lc);
                double off2 = sq(dx - along * cx) + sq(dz - along * cz);
                double band = Math.exp(-off2 / sq(0.12 * r)) * (1 - 0.5 * (along - start) / Math.max(1, lc - start));
                e.lift += 5.4 * s * band;
                e.instab += 5 * s * band;
                e.squall = Math.max(e.squall, s * band);
            }
            // Warm front: a broad band of gentle lift (steady rain) along and just ahead of it.
            double tw = dx * wx + dz * wz;
            if (tw > start - 0.3 * r && tw < lw + 0.5 * r) {
                double along = clamp(tw, start, lw);
                double off2 = sq(dx - along * wx) + sq(dz - along * wz);
                e.lift += 3 * s * Math.exp(-off2 / sq(0.35 * r));
            }

            // Air masses: warm sector between the warm and cold fronts (turning toward the equator side), cooler air behind
            // the cold front.
            if (d2 > 1e-12 && (wx * dz - wz * dx) * sg >= 0) {
                if ((cx * dz - cz * dx) * sg < 0) e.temp += 3 * s * Math.exp(-d2 / sq(1.8 * r));
                else if ((bx * dz - bz * dx) * sg < 0) e.temp -= 4 * s * Math.exp(-d2 / sq(1.8 * r));
            }
        }
    }

    private static double sq(double v) { return v * v; }

    private static double clamp(double v, double lo, double hi) { return Math.max(lo, Math.min(hi, v)); }
}
