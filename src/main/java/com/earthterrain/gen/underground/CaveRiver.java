package com.earthterrain.gen.underground;

import com.earthterrain.gen.core.Simplex;
import java.util.Arrays;

/**
 * The shape of one underground river (G1.6.5), column by column: a sinkhole with a path winding down its wall and a thin fall, the pool under
 * it, a winding cave with still water between two banks, a low fall between stretches, and a cave lake at the end. Where it runs is up to
 * {@link CaveRivers}. Plain Java, and a function of the river and the column only, so chunks agree.
 *
 * <p>Water can't get out: every block beside or under it is {@link #SOLID}, which the carver also fills in where another cave crosses. At a
 * fall the upper water is one block deep and the fall two or three high, so no still block of water ever flows on or fills the lower stretch.
 */
public final class CaveRiver {
    /**
     * What becomes of a block. SOLID fills open blocks only; GRAVEL is the bed of the side arm of a stream, TURF and SOIL the ground's own top
     * and the soil under it, moved down to a bank; FLOW and FALL are the lip and the rest of falling water. All before AIR are solid.
     */
    public static final byte KEEP = 0, SOLID = 1, GRAVEL = 2, TURF = 3, SOIL = 4, AIR = 5, WATER = 6, FLOW = 7, FALL = 8;

    /** Pool and cave radius under the sinkhole and the height of its dome; radius of the sinkhole. */
    static final double POOL = 7.5, HEAD = 11, DOME = 9, SHAFT = 6.6;
    /** The path down the sinkhole: inner edge, outer edge under the dome, and blocks down per turn. */
    private static final double INNER = 3.4, OUTER = 8.2, TURN = 20;
    /** Width of the lake's shore, height of its roof, rock kept beside the water, and how deep below its level blocks are made solid. */
    static final double SHORE = 3.2, LAKE_ROOF = 13, SHELL = 2.5;
    static final int SEAL = 8;
    /** No cave of the river reaches this far above its water, the sinkhole apart. */
    static final int TALLEST = 22;
    /** Furthest a stretch reaches from its middle, shell included. */
    static final double WIDE = 12;

    /** Middle of the sinkhole's bottom, ground there, and the end (the lake's middle). */
    public final int headX, headZ, groundY, endX, endZ;
    /** Near a lake or stream (within {@link CaveRivers#FED} blocks) or not. */
    public final boolean byWater;
    /** The stream that runs into the sinkhole, or null: then a spring in the wall feeds it. */
    final SinkStream feed;
    public final double length, lakeRadius;
    /** Blocks along the river where it falls, and the level (highest water block) of each stretch: one more than the falls. */
    final double[] stepAt;
    final int[] level;
    final double[] px, pz, ps;
    /** Lowest and highest block touched. */
    public final int lo, hi;
    private final int springY, axisX, axisZ;
    private final double landing;
    /** Which way round the path climbs: 1 or -1. */
    private final int hand;
    /** Rectangle that holds all of it. */
    private final int minX, minZ, maxX, maxZ;
    private final Simplex noise;

    CaveRiver(double[] px, double[] pz, double[] stepAt, int[] level, double lakeRadius, int groundY, int lowestRim, boolean byWater, SinkStream feed, Simplex noise) {
        this.px = px; this.pz = pz; this.stepAt = stepAt; this.level = level; this.lakeRadius = lakeRadius;
        this.groundY = groundY; this.byWater = byWater; this.feed = feed; this.noise = noise;
        int n = px.length;
        ps = new double[n];
        for (int i = 1; i < n; i++) ps[i] = ps[i - 1] + Math.hypot(px[i] - px[i - 1], pz[i] - pz[i - 1]);
        length = ps[n - 1];
        headX = (int) Math.floor(px[0]); headZ = (int) Math.floor(pz[0]);
        endX = (int) Math.floor(px[n - 1]); endZ = (int) Math.floor(pz[n - 1]);
        lo = level[level.length - 1] - SEAL;
        hi = Math.max(groundY + 8, feed == null ? 0 : feed.hi);
        springY = feed != null ? feed.level : lowestRim - 5;
        // The path lands just beside the outlet; the fall comes down the wall on the outlet's other side.
        double out = Math.atan2(pz[1] - pz[0], px[1] - px[0]);
        if (feed != null) {
            axisX = feed.axisX; axisZ = feed.axisZ;
            hand = turn(Math.atan2(axisZ, axisX) - out) < 0 ? 1 : -1;
        } else {
            hand = 1;
            int bx = 1, bz = 0;
            double best = 9;
            for (int k = 0; k < 4; k++) {
                int x = k == 0 ? 1 : k == 1 ? -1 : 0, z = k == 2 ? 1 : k == 3 ? -1 : 0;
                double off = Math.abs(turn(Math.atan2(z, x) - out + Math.toRadians(97)));
                if (off < best) { best = off; bx = x; bz = z; }
            }
            axisX = bx; axisZ = bz;
        }
        landing = out + hand * Math.PI / 4;
        int wide = (int) Math.max(WIDE, lakeRadius + SHORE + SHELL + 1.5) + 2, ax = headX, az = headZ, cx = headX, cz = headZ;
        for (int i = 0; i < n; i++) {
            ax = Math.min(ax, (int) Math.floor(px[i])); cx = Math.max(cx, (int) Math.floor(px[i]));
            az = Math.min(az, (int) Math.floor(pz[i])); cz = Math.max(cz, (int) Math.floor(pz[i]));
        }
        ax -= wide; az -= wide; cx += wide; cz += wide;
        if (feed != null) {
            ax = Math.min(ax, feed.x0); az = Math.min(az, feed.z0);
            cx = Math.max(cx, feed.x0 + feed.w - 1); cz = Math.max(cz, feed.z0 + feed.d - 1);
        }
        minX = ax; minZ = az; maxX = cx; maxZ = cz;
    }

    /** Whether a fall on the side (axisX, axisZ) stays clear of the outlet and of the foot of the path, for an outlet in the direction {@code out}. */
    static boolean fits(int axisX, int axisZ, double out) {
        double off = Math.toDegrees(Math.abs(turn(Math.atan2(axisZ, axisX) - out)));
        return off > 30 && off < 140;
    }

    /** Whether a stream runs into it. */
    public boolean fedByStream() {
        return feed != null;
    }

    /** Lowest and highest block it takes up in a rectangle, water, cave and the rock that holds them, or null if it isn't there. */
    public int[] span(int x0, int z0, int x1, int z1) {
        x0 = Math.max(x0, minX); z0 = Math.max(z0, minZ); x1 = Math.min(x1, maxX); z1 = Math.min(z1, maxZ);
        int a = Integer.MAX_VALUE, b = Integer.MIN_VALUE;
        Profile p = new Profile();
        // Every second column and the far edges: no part of it is only one block wide.
        for (int z = z0; z <= z1; z = z < z1 ? Math.min(z + 2, z1) : z + 1) for (int x = x0; x <= x1; x = x < x1 ? Math.min(x + 2, x1) : x + 1) {
            if (profile(x, z, p)) {
                a = Math.min(a, p.level - SEAL);
                b = Math.max(b, Math.hypot(x - headX, z - headZ) < HEAD ? hi : Math.max(p.roof, p.level + 3));
            }
            if (feed != null && feed.touches(x, z)) { a = Math.min(a, feed.level - 5); b = Math.max(b, hi); }
        }
        return a > b ? null : new int[]{a, b};
    }

    /** An angle brought to -pi .. pi. */
    private static double turn(double a) {
        return a - 2 * Math.PI * Math.rint(a / (2 * Math.PI));
    }

    public int headLevel() {
        return level[0];
    }

    public int endLevel() {
        return level[level.length - 1];
    }

    public int falls() {
        return stepAt.length;
    }

    /** One column of the cave below the sinkhole. */
    static final class Profile {
        /** Water, cave, or only the rock beside the cave. */
        boolean wet, open, shell;
        int level, bed, bank, roof, step;
        double s, d;
    }

    /** Whether (x, z) lies in the sinkhole. */
    boolean inShaft(int x, int z) {
        return Math.hypot(x - headX, z - headZ) < SHAFT + 0.3 * noise.noise(x / 7.0, z / 7.0);
    }

    /** The pieces of the river's line that can be the nearest one for a column of the chunk at (x0, z0), in order. */
    int[] piecesNear(int x0, int z0) {
        int n = px.length - 1, m = 0;
        double[] d = new double[n];
        double least = Double.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            double vx = px[i + 1] - px[i], vz = pz[i + 1] - pz[i], len = ps[i + 1] - ps[i];
            double t = Math.max(0, Math.min(1, ((x0 + 8 - px[i]) * vx + (z0 + 8 - pz[i]) * vz) / (len * len)));
            d[i] = Math.hypot(x0 + 8 - px[i] - t * vx, z0 + 8 - pz[i] - t * vz);
            if (d[i] < least) least = d[i];
        }
        // A column's middle lies up to 10.7 blocks from the chunk's, so its distance to a piece differs by no more than that.
        int[] out = new int[n];
        for (int i = 0; i < n; i++) if (d[i] <= least + 22) out[m++] = i;
        return Arrays.copyOf(out, m);
    }

    /** Works out the column; false if the river's cave and shell don't reach it. */
    boolean profile(int x, int z, Profile p) {
        return profile(x, z, p, null);
    }

    /** As the other, looking only at these pieces of the line ({@link #piecesNear} of its chunk), or at all if null. */
    boolean profile(int x, int z, Profile p, int[] pieces) {
        double qx = x + 0.5, qz = z + 0.5, best = Double.MAX_VALUE, s = 0;
        for (int k = 0, n = pieces == null ? px.length - 1 : pieces.length; k < n; k++) {
            int i = pieces == null ? k : pieces[k];
            double vx = px[i + 1] - px[i], vz = pz[i + 1] - pz[i], len = ps[i + 1] - ps[i];
            double t = Math.max(0, Math.min(1, ((qx - px[i]) * vx + (qz - pz[i]) * vz) / (len * len)));
            double ex = qx - px[i] - t * vx, ez = qz - pz[i] - t * vz, e = ex * ex + ez * ez;
            if (e < best) { best = e; s = ps[i] + t * len; }
        }
        double d = Math.sqrt(best), dh = Math.hypot(x - headX, z - headZ), de = Math.hypot(qx - px[px.length - 1], qz - pz[pz.length - 1]);
        p.wet = p.open = p.shell = false;
        p.s = s; p.d = d;
        if (d > WIDE && dh > HEAD + SHELL && de > lakeRadius + SHORE + SHELL + 1.5) return false;
        int k = 0;
        while (k < stepAt.length && s >= stepAt[k]) k++;
        p.step = k;
        int l = p.level = level[k];
        // Blocks past the last fall, and before the next one.
        double after = k > 0 ? s - stepAt[k - 1] : 1e9, before = k < stepAt.length ? stepAt[k] - s : 1e9;
        int drop = k > 0 ? level[k - 1] - l : 0;
        double rough = noise.noise(x / 6.0 + 50, z / 6.0);

        // The stretch.
        double channel = before <= 3 ? 2.2 : 2.6 + 0.8 * noise.noise(s / 23, 7.5);
        if (after < 7) channel = Math.max(channel, 3.8);
        // The cave is as wide before a fall and a little past its pool as beside it, so the bank goes on.
        double full = (before <= 6 || after < 12 ? Math.max(channel, 3.8) : channel) + 3.2 + 0.8 * noise.noise(s / 17, -3.5), e = d / full;
        p.bed = Integer.MAX_VALUE;
        p.bank = l + (after < 8 ? Math.max(0, drop - (int) (Math.max(0, after - 2) / 2)) : 0);
        p.roof = Integer.MIN_VALUE;
        if (e < 1) {
            p.open = true;
            if (d < channel) {
                p.wet = true;
                double c = d / channel;
                p.bed = l - (before <= 3 ? 1 : 1 + (int) Math.round(2.2 * (1 - c * c)));
            }
            double top = l + (after < 10 ? drop * (1 - after / 10) : 0);
            p.roof = (int) Math.round(top + (7.5 + 1.5 * noise.noise(s / 31, 40)) * (1 - e * e * e * e) + rough * (1 - e));
            if (e > 0.85) p.bank++;
        } else if (d < full + SHELL) p.shell = true;

        // The lake: always on the last level, as the last fall is well before it.
        double r = de + 1.5 * noise.noise(x / 9.0, z / 9.0 + 90);
        if (r < lakeRadius + SHORE) {
            p.open = true;
            if (r < lakeRadius) {
                p.wet = true;
                p.bed = Math.min(p.bed, l - 1 - (int) Math.min(5, 0.7 * (lakeRadius - r)));
            }
            double c = r / (lakeRadius + SHORE);
            p.roof = Math.max(p.roof, (int) Math.round(l + LAKE_ROOF * (1 - c * c * c) + rough * (1 - c)));
        } else if (r < lakeRadius + SHORE + SHELL) p.shell = true;

        // The pool under the sinkhole, on the first level.
        if (dh < HEAD) {
            p.open = true;
            if (dh < POOL) {
                p.wet = true;
                p.bed = Math.min(p.bed, l - 1 - (int) Math.min(4, POOL - dh));
            }
            double c = dh / HEAD;
            p.roof = Math.max(p.roof, (int) Math.round(l + DOME * (1 - c * c * c)));
        } else if (dh < HEAD + SHELL) p.shell = true;
        return p.open || p.shell;
    }

    /** A column of the world, for {@link Reader#place}. */
    interface Blocks {
        /** Air or a fluid. */
        boolean open(int y);

        void put(int y, byte what);
    }

    public Reader reader() {
        return new Reader();
    }

    /** Reads columns; holds the scratch space, so one per thread. */
    public final class Reader {
        private final Profile p = new Profile(), q = new Profile();
        /** Codes from {@link CaveRiver#lo} to {@link CaveRiver#hi}. */
        public final byte[] out = new byte[hi - lo + 1];
        /** Up to this height no fluid may be set beside what {@link #out} says of the column last read. */
        int near;

        void set(int from, int to, byte what) {
            from = Math.max(from, lo);
            to = Math.min(to, hi);
            if (from <= to) Arrays.fill(out, from - lo, to - lo + 1, what);
        }

        /** Fills {@link #out} for the column; false if the river doesn't touch it. The sinkhole is open up to {@link CaveRiver#hi}. */
        public boolean column(int x, int z) {
            boolean arm = feed != null && feed.touches(x, z);
            if (!profile(x, z, p)) {
                if (!arm) return false;
                Arrays.fill(out, KEEP);
                near = hi;
                feed.column(x, z, this);
                return true;
            }
            Arrays.fill(out, KEEP);
            near = arm || Math.hypot(x - headX, z - headZ) < HEAD + SHELL ? hi : p.level + TALLEST;
            int l = p.level;
            if (p.wet) {
                set(l - SEAL, p.bed, SOLID);
                set(p.bed + 1, l, WATER);
                set(l + 1, p.roof, AIR);
                if (p.step > 0 && p.s - stepAt[p.step - 1] < 3) fall(x, z);
            } else {
                set(l - SEAL, p.bank, SOLID);
                if (p.open) set(p.bank + 1, p.roof, AIR);
            }
            if (Math.abs(x - headX) <= 9 && Math.abs(z - headZ) <= 9) sinkhole(x, z);
            if (!arm) return true;
            if (Math.abs(x - headX) <= 9 && Math.abs(z - headZ) <= 9 && inShaft(x, z)) {
                // No path stands higher than the ground beside it.
                int g = feed.ground(x, z);
                if (g < hi) set(g + 1, hi, AIR);
            } else feed.column(x, z, this);
            return true;
        }

        /**
         * Puts the column last read into the world.
         *
         * @param from lowest block that may change, and {@code top} the highest solid one: nothing is set above the ground
         */
        void place(int from, int top, Blocks b) {
            for (int y = Math.max(lo, from), end = Math.min(hi, top); y <= end; y++) {
                byte what = out[y - lo];
                if (what != KEEP && (what != SOLID || b.open(y))) b.put(y, what);
            }
        }

        /** Water coming over the lip from a neighbour column on the level above. */
        private void fall(int x, int z) {
            for (int k = 0; k < 4; k++) {
                if (!profile(x + (k == 0 ? 1 : k == 1 ? -1 : 0), z + (k == 2 ? 1 : k == 3 ? -1 : 0), q)) continue;
                if (!q.wet || q.level <= p.level) continue;
                set(p.level + 1, q.level - 1, FALL);
                set(q.level, q.level, FLOW);
                return;
            }
        }

        private void sinkhole(int x, int z) {
            int dx = x - headX, dz = z - headZ, l = level[0];
            double r = Math.hypot(dx, dz);
            boolean shaft = inShaft(x, z);
            // Height of the path here on its lowest turn.
            double a = hand * (Math.atan2(dz, dx) - landing);
            a -= 2 * Math.PI * Math.floor(a / (2 * Math.PI));
            double path = l + 1 + TURN * a / (2 * Math.PI);
            if (shaft) set(Math.max(l, p.roof) + 1, hi, AIR);
            boolean ramp = path < l + 1 + DOME;
            if (ramp && r >= INNER && r <= OUTER) set(l - SEAL, (int) path, SOLID);
            if (shaft && r >= INNER) {
                for (double t = ramp ? path + TURN : path; t < hi + 3; t += TURN) set((int) t - 2, (int) t, SOLID);
            }
            // The fall: a spring in the wall, held on all sides but one.
            int along = dx * axisX + dz * axisZ, aside = Math.abs(dx * axisZ) + Math.abs(dz * axisX);
            if (feed != null) {
                // The stream comes over the edge, as wide as its channel.
                if (along == SinkStream.MOUTH - 1 && aside <= 1) {
                    set(l + 1, springY - 1, FALL);
                    set(springY, springY, FLOW);
                    set(springY + 1, hi, AIR);
                }
            } else if (along == 6 && aside == 0) {
                set(l + 1, springY - 1, FALL);
                set(springY, springY, FLOW);
                set(springY + 1, springY + 3, AIR);
            } else if (along == 7 && aside == 0) {
                set(springY - 1, springY + 1, SOLID);
                set(springY, springY, WATER);
            } else if (along == 7 && aside == 1 || along == 8 && aside == 0) set(springY, springY, SOLID);
        }
    }
}
