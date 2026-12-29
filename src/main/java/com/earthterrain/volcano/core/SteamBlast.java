package com.earthterrain.volcano.core;

import com.earthterrain.gen.core.Grid;
import com.earthterrain.gen.core.Simplex;

/**
 * Single small blasts of steam out of the crater before an eruption (G4.1.1.20): water that meets hot rock. With pauses of five minutes at first, one minute later;
 * all players see the same ones, as with {@link Tremor}. A function of the time, like {@link Plume}.
 */
public final class SteamBlast {
    /** Ticks in which at most one goes off, puffs of one, and ticks until it is gone. */
    public static final int SLOT = 1200, PUFFS = 22, LIFE = 900;
    private static final double EVEN = 0.6180339887498949;

    private SteamBlast() {}

    /** Whether one goes off at a game tick. */
    public static boolean at(long key, long tick, double restless) {
        if (restless < Restless.BLASTS || restless >= 1) return false;
        long slot = Math.floorDiv(tick, (long) SLOT), s = Simplex.mix(key ^ 0x424C415354L);
        double t = EruptionClock.random(s, 0) + slot * EVEN;
        // Somewhere in the first half of its slot.
        return tick - slot * SLOT == (long) (EruptionClock.random(Simplex.mix(s ^ slot), 1) * SLOT / 2) && t - Math.floor(t) < often(restless);
    }

    static double often(double restless) {
        return Grid.clamp(Grid.lerp(0.2, 1, (restless - Restless.BLASTS) / (Restless.ASH - Restless.BLASTS)), 0, 1);
    }

    /** Blocks one shoots up. */
    public static double height(double restless) {
        return 45 + 75 * restless;
    }

    /** Puff {@code i} of the blast that went off at {@code start}, from the vent (blocks). {@code windU, windV}: as {@link Plume#puff} takes them. */
    public static void puff(int i, long key, long start, double ticks, double restless, double windU, double windV, Plume.Puff out) {
        double t = ticks - start;
        long s = Simplex.mix(Simplex.mix(key ^ start) + i);
        double share = (i + 0.5) / PUFFS, a = 2 * Math.PI * EruptionClock.random(s, 0), up = height(restless) * (0.25 + 0.75 * share) * (1 - Math.exp(-t / 28));
        // A narrow foot, a wide head; then the wind has it.
        double wide = (0.12 + 0.3 * share) * up * Math.sqrt(EruptionClock.random(s, 1)), away = 0.5 * (t - 60 * (1 - Math.exp(-t / 60)));
        out.x = Math.cos(a) * wide + windU * away;
        out.z = Math.sin(a) * wide + windV * away;
        out.y = up + 0.012 * t;
        out.radius = 3 + (0.1 + 0.12 * share) * up + 0.02 * t;
        out.age = t / LIFE;
        out.alpha = t < 0 || t >= LIFE ? 0 : Math.min(1, t / 6) * Math.pow(1 - out.age, 1.6) * 0.75;
        out.turn = 2 * Math.PI * EruptionClock.random(s, 2) + (EruptionClock.random(s, 3) - 0.5) * 2 * out.age;
        // Some ground flies with it: greyer the harder.
        out.shade = (1 - 0.25 * restless) * (0.88 + 0.2 * EruptionClock.random(s, 4));
    }
}
