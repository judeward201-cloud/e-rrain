package com.earthterrain.volcano.core;

import com.earthterrain.gen.core.Grid;
import com.earthterrain.gen.core.Simplex;
import com.earthterrain.gen.core.Volcanoes.Volcano;
import com.earthterrain.volcano.core.EruptionClock.Eruption;
import com.earthterrain.volcano.core.EruptionClock.Stage;

/**
 * Lava that spouts from a vent and falls back round it (G4.1.1.14): blobs thrown up again and again, each on its own arc. Steep volcanoes throw
 * narrow bursts, shields a broad steady curtain. A function of the time, like {@link Plume}; only heights change with it, never the brightness.
 */
public final class Fountain {
    /** Blobs of the fountain in the crater and of the small one where the lava comes out; the last {@link #FOOT} never leave the vent. */
    public static final int BLOBS = 520, SMALL = 110, FOOT = 5;
    /** Ticks between two bursts of a steep volcano. */
    public static final int BURST = 130;
    /** Blocks a second, every second. */
    static final double G = 12;
    /** Blocks a blob falls below the vent before it is given up: the ground hides it long before. */
    private static final double DEEP = 30;

    /** Middle (blocks from the vent), radius, opacity, and heat: 1 fresh and yellow, 0 dark red. */
    public static final class Blob {
        public double x, y, z, radius, alpha, heat;
    }

    private Fountain() {}

    /**
     * How strong an eruption spouts at a day, 0..1: with the pressure its chamber broke open with, which falls as the magma in it runs out. Steep volcanoes, whose lava
     * holds the gas until it bursts, spout as hard as they throw up ash ({@link PyroFlow#violence}).
     */
    public static double strength(Volcano v, Eruption e, double day) {
        if (e == null || e.stage(day) != Stage.ERUPTION) return 0;
        double press = v.shield() ? Chamber.pressure(v, e) : PyroFlow.violence(v, e), left = 1 - e.out(day) / (double) Math.max(1, e.lava());
        return (0.55 + 0.45 * Grid.clamp((press - 0.75) / 0.35, 0, 1)) * (0.15 + 0.85 * Math.sqrt(Math.max(0, left)));
    }

    /** Blocks the highest throws reach over the vent, at full strength. {@code rim}: how far the crater's rim stands over it, so they show from outside. */
    public static double height(boolean shield, double rim) {
        return (shield ? 75 : 170) + 0.8 * Grid.clamp(rim, 0, 120);
    }

    /** Number of the burst at a time, and ticks since it began. Each volcano has its own beat. */
    static long burst(long key, double ticks) {
        return (long) Math.floor((ticks + beat(key)) / BURST);
    }

    static double since(long key, double ticks) {
        return ticks + beat(key) - burst(key, ticks) * BURST;
    }

    private static long beat(long key) {
        return Math.floorMod(Simplex.mix(key + 77), (long) BURST);
    }

    /** How high the burst goes, 0..1: gas comes up in two rhythms, a quick one from near the vent and a slow one from the depth, and where both meet it bursts hardest. */
    static double force(long key, long burst) {
        return 0.35 + 0.65 * (0.5 + 0.25 * Math.sin(burst * 2.1 + key % 13) + 0.25 * Math.sin(burst * 0.37 + key % 11));
    }

    /** Share of the full height at which lava leaves the vent at a time. */
    static double power(long key, double ticks, boolean shield) {
        if (shield) return 0.86 + 0.1 * Math.sin(ticks / 47 + key % 7) + 0.04 * Math.sin(ticks / 13.0);
        double t = since(key, ticks);
        return 0.18 + 0.82 * force(key, burst(key, ticks)) * (1 - Math.exp(-t / 5)) * Math.exp(-Math.max(0, t - 25) / 35);
    }

    /** How far from the vent's middle lava leaves the ground. */
    public static double width(boolean shield, double crater) {
        return shield ? Grid.clamp(crater * 0.12, 8, 36) : Grid.clamp(crater * 0.05, 3, 8);
    }

    /**
     * Blob {@code i} of {@code all} at a time in ticks; alpha 0 if it is not there.
     *
     * @param high blocks the highest throws reach now; {@code wide}: {@link #width}
     */
    public static void blob(int i, int all, double ticks, long key, boolean shield, double high, double wide, Blob out) {
        out.alpha = 0;
        if (high < 1) return;
        if (i >= all - FOOT) {
            foot(i - all + FOOT, ticks, key, high, wide, out);
            return;
        }
        // The same whatever the height is now: else every blob would jump when that changes.
        double life = all == SMALL ? 100 : shield ? 240 : 300, p = ticks / life + i / (double) (all - FOOT), born = Math.floor(p), t = (p - born) * life / 20;
        long s = Simplex.mix(Simplex.mix(key + 5000 + i) ^ (long) born);
        // Most go nearly as high as the burst allows, some much lower.
        double up = Math.sqrt(2 * G * high * power(key, ticks - t * 20, shield)) * (1 - 0.6 * Math.pow(EruptionClock.random(s, 0), 2));
        double a = 2 * Math.PI * EruptionClock.random(s, 1), from = wide * Math.sqrt(EruptionClock.random(s, 2));
        double b = 2 * Math.PI * EruptionClock.random(s, 3), side = up * (shield ? 0.24 : 0.15) * Math.sqrt(EruptionClock.random(s, 4));
        out.x = Math.cos(a) * from + Math.cos(b) * side * t;
        out.z = Math.sin(a) * from + Math.sin(b) * side * t;
        out.y = up * t - G / 2 * t * t - 1;
        double size = (0.6 + 0.011 * high) * (0.5 + 0.9 * EruptionClock.random(s, 5));
        out.radius = size * (1 + 0.12 * t);
        out.heat = Math.exp(-t / 5.5);
        out.alpha = out.y < -DEEP ? 0 : Math.min(1, (out.y + DEEP) / 8) * Math.min(1, t / 0.15) * Math.min(1, (life / 20 - t) / 0.4) * 0.95;
    }

    /** Red, green and blue of lava by its heat: yellow, orange, dark red. */
    public static float[] colour(double heat) {
        double h = Grid.clamp(heat, 0, 1), top = Math.max(0, h - 0.6) / 0.4, low = Math.min(1, h / 0.6);
        return new float[]{(float) (0.5 + 0.5 * low), (float) (0.05 + 0.38 * low + 0.37 * top), (float) (0.02 + 0.05 * low + 0.28 * top)};
    }

    /** The glowing dome the throws come out of: always there, reaching into the ground, so nothing shows between vent and fountain. */
    private static void foot(int k, double ticks, long key, double high, double wide, Blob out) {
        out.radius = Math.min((wide + 1 + 0.02 * high) * (1.25 - 0.13 * k), high);
        out.y = Math.min(k * (0.5 * wide + 0.02 * high), high * 0.5) + 0.3 * Math.sin(ticks / 9 + k * 2);
        out.x = 0.15 * wide * Math.sin(ticks / 17 + k * 1.7 + key % 5);
        out.z = 0.15 * wide * Math.cos(ticks / 21 + k * 2.3);
        out.heat = 1 - 0.05 * k;
        out.alpha = Math.min(1, high / 6) * 0.9;
    }
}
