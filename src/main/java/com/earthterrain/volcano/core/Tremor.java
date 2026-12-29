package com.earthterrain.volcano.core;

import com.earthterrain.gen.core.Grid;
import com.earthterrain.gen.core.Simplex;
import com.earthterrain.quake.core.Shaking;

/**
 * One light tremor of a volcano. When they come follows from the volcano and the game time, evenly spread and not drawn, so all players feel the same
 * ones and none have to be sent. The sound arrives first, then the shaking, both later further away ({@link Shaking}).
 *
 * @param deep blocks under the crater: as deep as the magma that breaks the rock
 */
public record Tremor(long start, double magnitude, double deep) {
    /** Ticks in which at most one starts; how deep the last ones are, and the first. */
    static final int SLOT = 100, DEEP = 400, DEEPEST = 1500;
    static final double LEAST = 2, MOST = 3.6;
    /** Shares of a turn that spread points evenly, however many are taken. */
    private static final double EVEN = 0.6180339887498949, EVEN2 = 0.7548776662466927, EVEN3 = 0.5698402909980532;

    /** The tremor that starts at a game tick, or null. {@code rumble}: {@link Signs#rumble}; {@code restless}: {@link Signs#restless}. */
    public static Tremor at(long key, long tick, double rumble, double restless) {
        if (rumble <= 0) return null;
        long slot = Math.floorDiv(tick, (long) SLOT), s = Simplex.mix(key ^ 0x5452454DL);
        if (tick - slot * SLOT != (long) (turn(s, 0, slot * EVEN2) * SLOT) || turn(s, 1, slot * EVEN) >= often(rumble)) return null;
        // The weakest are only heard; stronger ones come as it goes on.
        return new Tremor(tick, Grid.lerp(LEAST, LEAST + (MOST - LEAST) * Math.min(1, 0.35 + rumble), turn(s, 2, slot * EVEN3)), depth(restless));
    }

    /** Share of the slots that have one: at first one in many minutes, before an outbreak nearly all. */
    static double often(double rumble) {
        return 0.9 * Math.pow(Math.min(1, rumble), 0.85);
    }

    /** Magma that comes up breaks rock ever nearer to the surface. */
    static double depth(double restless) {
        return Grid.lerp(DEEPEST, DEEP, Grid.clamp(restless / Restless.ASH, 0, 1));
    }

    private static double turn(long s, int k, double by) {
        double t = EruptionClock.random(s, k) + by;
        return t - Math.floor(t);
    }

    /** How strong it is at a distance on the ground, on the scale of {@link Shaking}: from {@link Shaking#FELT} on it is felt. */
    public double strength(double distance) {
        return Math.max(0, Shaking.onRock(magnitude, Math.hypot(distance, deep)));
    }

    /** Loudness of the rumble 0..1: heard further than felt. */
    public double loudness(double distance) {
        return Grid.clamp(strength(distance) / 6, 0, 1);
    }

    public int soundAfter(double distance) {
        return (int) (20 * distance / Shaking.RUMBLE_SPEED);
    }

    /** Degrees the view shakes at a tick: swells, then dies away; 0 before, after and where it is too weak. */
    public double shake(double distance, double tick) {
        double felt = strength(distance) - Shaking.FELT, t = (tick - start - 20 * distance / Shaking.SHAKE_SPEED) / (20 * lasts());
        if (felt <= 0 || t <= 0 || t >= 1) return 0;
        return 0.14 * felt * Math.min(1, t * 6) * (1 - t);
    }

    /** Seconds of shaking. */
    double lasts() {
        return 2 + Shaking.seconds(magnitude);
    }

    /** Whether nothing of it can still arrive at a distance. */
    public boolean over(double distance, double tick) {
        return tick > start + 20 * (distance / Shaking.SHAKE_SPEED + lasts());
    }
}
