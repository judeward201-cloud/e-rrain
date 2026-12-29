package com.earthterrain.gen.underground;

import com.earthterrain.gen.core.Simplex;
import java.util.Arrays;

/**
 * The side arm of a small stream that runs into a sinkhole and feeds its underground river (G1.6.5.1): a winding channel on the stream's own
 * level, cut into the ground between them, with sloping banks. Its end is the lip of a fall down the sinkhole's wall ({@link CaveRiver}).
 *
 * <p>All of it is still water between banks that reach its level, so nothing flows when a chunk loads. {@link #plan} looks at every column
 * it touches and gives up where the ground is too low, too high, or holds other water. Plain Java; read-only once made.
 */
final class SinkStream {
    /** Longest channel (blocks from the sinkhole's middle), and deepest cut into the ground over the water. */
    static final int REACH = 50, DEEPEST = 10;
    /** Where the channel begins, from the sinkhole's middle; the fall is one block nearer. */
    static final int MOUTH = 7;
    /** Banks are this wide and never lower than the water; ground is sloped down to them this far out. */
    private static final double BANK = 1.6, SLOPE = 10;
    private static final int NONE = Integer.MIN_VALUE, FALLS = Integer.MAX_VALUE;

    /** What the plan needs to know of the land. */
    interface Land {
        /** Reads a column; {@code false}: nothing may be dug here (overhangs, falls, sea caves). */
        boolean look(int x, int z);

        int ground();

        /** Top of the water on the column last read, or MIN_VALUE. */
        int water();
    }

    /** Level of the water, the way from the sinkhole to the channel (one of the four directions), and the highest ground cut. */
    final int level, axisX, axisZ, hi;
    /** Middle of the stream's end, and how long the channel is. */
    final int fromX, fromZ;
    final int columns;
    final int x0, z0, w, d;
    /** Per column: bed under the water (MIN_VALUE: none), new top of the ground (MIN_VALUE: not touched), old top. */
    private final int[] bed, top, old;

    private SinkStream(int level, int axisX, int axisZ, int fromX, int fromZ, int x0, int z0, int w, int d, int[] bed, int[] top, int[] old) {
        this.level = level; this.axisX = axisX; this.axisZ = axisZ; this.fromX = fromX; this.fromZ = fromZ;
        this.x0 = x0; this.z0 = z0; this.w = w; this.d = d; this.bed = bed; this.top = top; this.old = old;
        int h = level + 1, n = 0;
        for (int i = 0; i < top.length; i++) if (top[i] != NONE) { h = Math.max(h, old[i]); if (bed[i] != NONE) n++; }
        hi = h;
        columns = n;
    }

    private int at(int x, int z) {
        return x < x0 || z < z0 || x >= x0 + w || z >= z0 + d ? -1 : (z - z0) * w + x - x0;
    }

    /** Whether the column is part of the channel or its banks. */
    boolean touches(int x, int z) {
        int i = at(x, z);
        return i >= 0 && top[i] != NONE;
    }

    boolean wet(int x, int z) {
        int i = at(x, z);
        return i >= 0 && bed[i] != NONE;
    }

    /** Height the ground at a column is sloped down to, or MAX_VALUE where it isn't. */
    int ground(int x, int z) {
        int i = at(x, z);
        return i < 0 || top[i] == NONE || bed[i] != NONE || top[i] >= old[i] ? Integer.MAX_VALUE : top[i];
    }

    /** Writes the column's blocks into the reader. */
    void column(int x, int z, CaveRiver.Reader r) {
        int i = at(x, z);
        if (i < 0 || top[i] == NONE) return;
        if (bed[i] != NONE) {
            r.set(bed[i] - 3, bed[i] - 1, CaveRiver.SOLID);
            r.set(bed[i], bed[i], CaveRiver.GRAVEL);
            r.set(bed[i] + 1, level, CaveRiver.WATER);
            r.set(level + 1, old[i], CaveRiver.AIR);
            return;
        }
        r.set(level - 4, top[i], CaveRiver.SOLID);
        if (top[i] >= old[i]) return;
        r.set(top[i] - 2, top[i] - 1, CaveRiver.SOIL);
        r.set(top[i], top[i], CaveRiver.TURF);
        r.set(top[i] + 1, old[i], CaveRiver.AIR);
    }

    /**
     * The channel from the stream's block (sx, sz) to the sinkhole at (hx, hz), entering it from the side (axisX, axisZ), or null where the
     * land doesn't allow one.
     */
    static SinkStream plan(int hx, int hz, int axisX, int axisZ, int sx, int sz, Land land, Simplex noise) {
        int dx = sx - hx, dz = sz - hz, along = dx * axisX + dz * axisZ, aside = dz * axisX - dx * axisZ;
        if (along < MOUTH + 8 || Math.abs(aside) > along || Math.hypot(dx, dz) > REACH) return null;
        if (!land.look(sx, sz)) return null;
        int level = land.water();
        if (level == NONE) return null;
        // Straight out of the sinkhole for three blocks, then a bend towards the stream with a small winding of its own.
        int n = 24;
        double[] px = new double[n + 2], pz = new double[n + 2];
        double a0 = MOUTH + 3, a1 = a0 + 0.55 * (along - a0), wind = 3 * noise.noise(sx / 5.0, sz / 5.0);
        for (int i = 0; i <= n + 1; i++) {
            double a, b;
            if (i == 0) { a = MOUTH; b = 0; }
            else {
                double t = (i - 1) / (double) n;
                a = (1 - t) * (1 - t) * a0 + 2 * t * (1 - t) * a1 + t * t * along;
                b = t * t * aside + wind * Math.sin(2 * Math.PI * t) * t;
            }
            px[i] = hx + 0.5 + a * axisX - b * axisZ;
            pz[i] = hz + 0.5 + a * axisZ + b * axisX;
        }
        int pad = (int) SLOPE + 5, x0 = Math.min(hx, sx) - pad, z0 = Math.min(hz, sz) - pad;
        int w = Math.max(hx, sx) + pad - x0 + 1, d = Math.max(hz, sz) + pad - z0 + 1;
        int[] bed = new int[w * d], top = new int[w * d], old = new int[w * d], water = new int[w * d];
        double[] out = new double[w * d];
        Arrays.fill(bed, NONE);
        Arrays.fill(top, NONE);
        Arrays.fill(water, NONE);
        for (int i = 0; i < w * d; i++) {
            int x = x0 + i % w, z = z0 + i / w, far = (x - hx) * axisX + (z - hz) * axisZ;
            double best = Double.MAX_VALUE;
            for (int k = 0; k + 1 < px.length; k++) {
                double vx = px[k + 1] - px[k], vz = pz[k + 1] - pz[k];
                double t = Math.max(0, Math.min(1, ((x + 0.5 - px[k]) * vx + (z + 0.5 - pz[k]) * vz) / (vx * vx + vz * vz)));
                best = Math.min(best, Math.hypot(x + 0.5 - px[k] - t * vx, z + 0.5 - pz[k] - t * vz));
            }
            // One and a half blocks to each side at the mouth, which has to fit the fall; a little ragged further out.
            double e = out[i] = best - 1.5 - (far > MOUTH + 3 ? 0.35 + 0.45 * noise.noise(x / 5.0, z / 5.0 + 20) : 0);
            if (e > SLOPE + 1.5) continue;
            boolean free = land.look(x, z);
            old[i] = land.ground();
            water[i] = land.water();
            if (water[i] != NONE) {
                if (!free) water[i] = FALLS;
                continue;
            }
            if (e < BANK) {
                if (!free || old[i] < level) return null;
                top[i] = level;
                // Behind the mouth is the sinkhole itself: only its rim is sloped down.
                if (e < 0 && far >= MOUTH) {
                    if (old[i] > level + DEEPEST) return null;
                    bed[i] = level - (e < -0.9 && far > MOUTH + 2 ? 2 : 1);
                    continue;
                }
            }
            if (e >= SLOPE || !free) continue;
            int t = level + (int) Math.round(Math.max(0, e - 0.9) * 1.15 + 0.5 * noise.noise(x / 4.0 + 70, z / 4.0));
            t = Math.max(level, t);
            if (t < old[i]) top[i] = t;
            else if (e < BANK) top[i] = old[i];
        }
        // The stream steps down here and there: beside water of another level the ground stays as it is.
        for (int i = 0; i < w * d; i++) {
            if (bed[i] == NONE) continue;
            for (int k = 0; k < 4; k++) {
                int q = beside(water, i, k, w, d);
                if (q != NONE && q != level) { bed[i] = NONE; top[i] = old[i]; break; }
            }
        }
        if (!joined(hx + axisX * MOUTH - x0, hz + axisZ * MOUTH - z0, w, d, level, bed, water)) return null;
        // No bank is cut below water beside it (the stream may lie higher a few blocks up).
        for (int i = 0; i < w * d; i++) {
            if (top[i] == NONE || bed[i] != NONE) continue;
            for (int k = 0; k < 4; k++) {
                int q = beside(water, i, k, w, d);
                if (q > top[i]) top[i] = Math.min(old[i], q);
            }
        }
        return new SinkStream(level, axisX, axisZ, sx, sz, x0, z0, w, d, bed, top, old);
    }

    /** Water at a neighbour of a column, or MIN_VALUE. */
    private static int beside(int[] water, int i, int k, int w, int d) {
        int x = i % w + (k == 0 ? 1 : k == 1 ? -1 : 0), z = i / w + (k == 2 ? 1 : k == 3 ? -1 : 0);
        return x < 0 || z < 0 || x >= w || z >= d ? NONE : water[z * w + x];
    }

    /** Whether the channel leads from its mouth to the stream. */
    private static boolean joined(int mx, int mz, int w, int d, int level, int[] bed, int[] water) {
        boolean[] seen = new boolean[w * d];
        java.util.ArrayDeque<Integer> todo = new java.util.ArrayDeque<>();
        todo.add(mz * w + mx);
        boolean there = false;
        while (!todo.isEmpty()) {
            int i = todo.poll();
            if (seen[i] || bed[i] == NONE) continue;
            seen[i] = true;
            for (int k = 0; k < 4; k++) {
                there |= beside(water, i, k, w, d) == level;
                int x = i % w + (k == 0 ? 1 : k == 1 ? -1 : 0), z = i / w + (k == 2 ? 1 : k == 3 ? -1 : 0);
                if (x >= 0 && z >= 0 && x < w && z < d) todo.add(z * w + x);
            }
        }
        return there;
    }
}
