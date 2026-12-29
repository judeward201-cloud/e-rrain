package com.earthterrain.quake.core;

import com.earthterrain.gen.core.Grid;

/**
 * A quake as a player notices it: a deep rumble first, then the shaking, both later further away. Worked out where the player stands at that
 * moment, so the server only has to say once that it starts.
 *
 * @param site  what the ground there adds ({@link Site#adds})
 * @param start game tick it starts
 */
public record Felt(Quake quake, double site, long start) {
    /** From this strength on dust trickles from ceilings. */
    public static final double DUST = 5;
    /** Seconds the view shakes at most: the longest quakes would make people sick. */
    static final double LONGEST = 15;

    public double strength(double x, double z) {
        return Shaking.at(quake, x, z, site);
    }

    /** Loudness of the rumble, 0..1. */
    public double loudness(double x, double z) {
        return Grid.clamp((strength(x, z) - 1) / 6, 0, 1);
    }

    /** Game ticks at which the rumble and the shaking arrive. */
    public double rumbleAt(double x, double z) {
        return start + 20 * Shaking.rumbleAfter(quake, x, z);
    }

    public double shakeAt(double x, double z) {
        return start + 20 * Shaking.shakeAfter(quake, x, z);
    }

    private double lasts() {
        return Math.min(LONGEST, 2 + Shaking.seconds(quake.magnitude()));
    }

    /** How hard it shakes at a tick, 0..1 of its worst: swells, then dies away. */
    public double swell(double x, double z, double tick) {
        double t = (tick - shakeAt(x, z)) / (20 * lasts());
        return t <= 0 || t >= 1 ? 0 : Math.min(1, t * 6) * (1 - t);
    }

    /** Degrees the view shakes, like a volcano's tremor of the same strength. */
    public double shake(double x, double z, double tick) {
        return 0.14 * Math.max(0, strength(x, z) - Shaking.FELT) * swell(x, z, tick);
    }

    public boolean over(double x, double z, double tick) {
        return tick > shakeAt(x, z) + 20 * lasts();
    }
}
