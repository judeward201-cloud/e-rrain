package com.earthterrain.volcano.core;

import com.earthterrain.gen.core.Simplex;

/** A column of steam where hot rock lies in water (G4.1.1.17): white puffs that rise, swell and are gone. A function of the time, like {@link Plume}. */
public final class SteamPuffs {
    /** Puffs of a place, and ticks one lives. */
    public static final int PUFFS = 6;
    private static final double LIFE = 130;

    private SteamPuffs() {}

    /** Blocks a column of steam is high. */
    static double height(double strength) {
        return 10 + 20 * strength;
    }

    /**
     * Puff {@code i} of the steam at a place.
     *
     * @param strength 0 to 1
     * @param windU    blocks a tick the wind carries it, {@code windV} likewise
     */
    public static void puff(int i, double ticks, int x, int y, int z, double strength, double windU, double windV, Plume.Puff out) {
        long place = Simplex.mix(x * 73856093L ^ z * 19349663L);
        double p = ticks / LIFE + (i + EruptionClock.random(place, 0)) / PUFFS, born = Math.floor(p), t = p - born;
        long s = Simplex.mix(place + i + 31 * (long) born);
        out.age = t;
        out.radius = (1 + 3.5 * t) * (0.7 + 0.5 * strength) * (0.8 + 0.4 * EruptionClock.random(s, 0));
        out.x = x + 0.5 + 2 * (EruptionClock.random(s, 1) - 0.5) + windU * t * LIFE;
        out.z = z + 0.5 + 2 * (EruptionClock.random(s, 2) - 0.5) + windV * t * LIFE;
        out.y = y + height(strength) * (1 - (1 - t) * (1 - t)) + 0.3 * out.radius;
        out.alpha = Math.min(1, t * 8) * Math.pow(1 - t, 1.4) * (0.25 + 0.4 * strength);
        out.turn = 2 * Math.PI * EruptionClock.random(s, 3) + (EruptionClock.random(s, 4) - 0.5) * 2 * t;
        out.shade = 0.92 + 0.13 * EruptionClock.random(s, 5);
    }
}
