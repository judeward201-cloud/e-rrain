package com.earthterrain.quake.core;

import com.earthterrain.gen.core.Grid;

/**
 * How strongly a quake is felt at a place, on the scale people know (1 to 12, Mercalli): under 3 nobody notices, 5 wakes sleepers, 6 frightens
 * and rocks start to fall, 8 damages houses, 10 destroys them. The world's plates are about {@link #SHRINK} times smaller than the Earth's, so
 * shaking fades that much faster with distance and faults break over that much shorter lengths; a magnitude means the same as in the news.
 */
public final class Shaking {
    private Shaking() {}

    /** Blocks here stand for this many metres on Earth, for quakes. */
    public static final double SHRINK = 10;
    /** Weakest shaking a standing player notices; from here on rocks fall on steep ground; from here on natural stone cracks. */
    public static final double FELT = 3, ROCKFALL = 6, CRACKS = 7;
    /** Strongest shaking there is. */
    public static final double MOST = 11;
    /** Blocks a second of the first, weak wave (a rumble) and of the shaking behind it: SHRINK times slower than in real rock, so both can be told apart. */
    public static final double RUMBLE_SPEED = 600, SHAKE_SPEED = 340;

    /** Shaking on firm rock at a distance in blocks from the broken rock: a formula measured on real quakes, with a loss that ends it far away. */
    public static double onRock(double magnitude, double distance) {
        double km = Math.max(distance, 50) / 1000;
        return Math.min(MOST, 1.5 * magnitude + 3 - 3.5 * Math.log10(km * SHRINK) - 0.1 * km);
    }

    /** Shaking of a quake at a place whose ground adds {@code site} ({@link Site#adds}). */
    public static double at(Quake q, double x, double z, double site) {
        return Grid.clamp(onRock(q.magnitude(), q.distance(x, z)) + site, 0, MOST);
    }

    /** Distance (blocks) past which a quake stays under a strength on firm rock. */
    public static double reach(double magnitude, double strength) {
        if (onRock(magnitude, 0) < strength) return 0;
        double lo = 0, hi = 200_000;
        for (int k = 0; k < 40; k++) {
            double mid = (lo + hi) / 2;
            if (onRock(magnitude, mid) >= strength) lo = mid; else hi = mid;
        }
        return hi;
    }

    /** Sideways push of the ground at its worst, as a share of gravity: what makes slopes fail. 6 is about 0.13, 8 about 0.45. */
    public static double push(double strength) {
        return strength < 1 ? 0 : Math.min(1.5, Math.pow(10, (strength + 1.66) / 3.66) / 981);
    }

    /** Blocks the rock breaks along at a magnitude. */
    public static double breaks(double magnitude) {
        return 1000 * Math.pow(10, 0.5 * magnitude - 1.85) / SHRINK;
    }

    /** Magnitude of a quake that breaks the rock along so many blocks: {@link #breaks} the other way round. */
    public static double magnitude(double breaks) {
        return 2 * (Math.log10(breaks * SHRINK / 1000) + 1.85);
    }

    /** Seconds the strong part of the shaking lasts. */
    public static double seconds(double magnitude) {
        return Grid.clamp(5 * Math.pow(2, magnitude - 5), 1, 30);
    }

    /** Seconds after the start until the rumble and the shaking arrive at a place. */
    public static double rumbleAfter(Quake q, double x, double z) {
        return q.fromStart(x, z) / RUMBLE_SPEED;
    }

    public static double shakeAfter(Quake q, double x, double z) {
        return q.fromStart(x, z) / SHAKE_SPEED;
    }
}
