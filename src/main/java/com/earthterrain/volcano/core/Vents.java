package com.earthterrain.volcano.core;

import com.earthterrain.gen.core.Volcanoes.Volcano;

/**
 * Where the lava of an eruption comes out: over the lowest point of the crater's rim, or, when it presses harder than the walls hold, from a crack in the flank where
 * the rock over it is thinnest. All from the volcano, the eruption and the ground.
 */
public final class Vents {
    /** Pressure the walls of a middling volcano hold: about half of the eruptions of shields break them, whose runny lava pushes into every crack, and a fifth of the steep ones'. */
    static final double SHIELD_HOLDS = 1.019, STEEP_HOLDS = 1.083;
    private static final int RAYS = 64;

    private Vents() {}

    /** {x, z}, away from water if it can be (the lowest rim is often where a crater lake runs out); null if there is no open ground where it would come out, or some of it is not loaded. */
    public static int[] find(Volcano v, EruptionClock.Eruption e, Ground g) {
        double over = over(v, e);
        if (over > 0) {
            // The harder it presses, the lower down it gets out.
            double r = v.crater() + (0.25 + 0.3 * Math.min(1, over / 0.08)) * (v.radius() - v.crater()), longest = 0;
            int[][] at = new int[CRACKS][];
            double[] way = new double[CRACKS];
            for (int k = 0; k < CRACKS; k++) {
                double a = 2 * Math.PI * k / CRACKS;
                int x = (int) Math.floor(v.x() + r * Math.cos(a)), z = (int) Math.floor(v.z() + r * Math.sin(a));
                Ground.Kind kind = g.kind(x, z);
                if (kind == Ground.Kind.UNKNOWN) return null;
                if (kind != Ground.Kind.OPEN || !dry(g, x, z)) continue;
                way[k] = way(g, x, z);
                if (Double.isNaN(way[k])) return null;
                at[k] = new int[]{x, z};
                longest = Math.max(longest, way[k]);
            }
            // Where the ground is lowest the least rock lies over it. Not right above a stream though: shields have many, and lava ends at the first.
            int[] out = null;
            for (int k = 0; k < CRACKS; k++) {
                if (at[k] != null && way[k] >= longest / 2 && (out == null || g.height(at[k][0], at[k][1]) < g.height(out[0], out[1]))) out = at[k];
            }
            if (out != null) return out;
        }
        int[] best = null;
        int lowest = Integer.MAX_VALUE;
        boolean dry = false;
        for (int k = 0; k < RAYS; k++) {
            double c = Math.cos(k * 2 * Math.PI / RAYS), s = Math.sin(k * 2 * Math.PI / RAYS);
            int rim = Integer.MIN_VALUE;
            int[] out = null;
            // Outward over the rim, to the first ground clearly below it: lava put there does not run back into the crater.
            for (double r = v.crater() * 0.5; r < v.crater() * 2; r += 2) {
                int x = (int) Math.floor(v.x() + r * c), z = (int) Math.floor(v.z() + r * s);
                Ground.Kind kind = g.kind(x, z);
                if (kind == Ground.Kind.UNKNOWN) return null;
                if (kind != Ground.Kind.OPEN) continue;
                int y = g.height(x, z);
                if (y >= rim) { rim = y; out = null; }
                else if (out == null && r > v.crater() * 0.9 && y <= rim - 3) out = new int[]{x, z};
            }
            if (out == null) continue;
            boolean d = dry(g, out[0], out[1]);
            if (d && !dry || d == dry && rim < lowest) { lowest = rim; best = out; dry = d; }
        }
        return best;
    }

    /** How much harder it presses than the walls hold: high mountains have thicker ones, old ones are cracked and cut. */
    static double over(Volcano v, EruptionClock.Eruption e) {
        double high = v.shield() ? (v.height() - 140) / 180 : (v.height() - 230) / 350;
        return Chamber.pressure(v, e) - 0.08 * (high - 0.5) + 0.05 * v.age() - (v.shield() ? SHIELD_HOLDS : STEEP_HOLDS);
    }

    /** Places on the flank looked at; steps of {@link #STRIDE} blocks downhill followed from each. */
    private static final int CRACKS = 24, STRIDES = 100, STRIDE = 5;

    /** How far it is down the slope from a place until there is water or a hollow; NaN if that land is not known. */
    private static double way(Ground g, int x, int z) {
        int x0 = x, z0 = z;
        for (int n = 0; n < STRIDES; n++) {
            int low = g.height(x, z), bx = x, bz = z;
            for (int j = -1; j < 2; j++) for (int i = -1; i < 2; i++) {
                Ground.Kind k = g.kind(x + i * STRIDE, z + j * STRIDE);
                if (k == Ground.Kind.UNKNOWN) return Double.NaN;
                if (k == Ground.Kind.WATER) return Math.hypot(x - x0, z - z0);
                if (k == Ground.Kind.OPEN && g.height(x + i * STRIDE, z + j * STRIDE) < low) low = g.height(bx = x + i * STRIDE, bz = z + j * STRIDE);
            }
            if (bx == x && bz == z) break;
            x = bx;
            z = bz;
        }
        return Math.hypot(x - x0, z - z0);
    }

    /** Blocks around a vent without water. */
    static final int DRY = 24;

    private static boolean dry(Ground g, int x, int z) {
        for (int dz = -DRY; dz <= DRY; dz += 2) for (int dx = -DRY; dx <= DRY; dx += 2) if (g.kind(x + dx, z + dz) == Ground.Kind.WATER) return false;
        return true;
    }
}
