package com.earthterrain.volcano.core;

import com.earthterrain.gen.core.Grid;
import com.earthterrain.gen.core.Simplex;

/**
 * The smoke over a crater as a row of soft puffs: each rises fast, then slower, is carried off by the wind, grows and thins out.
 * A function of the time, so nothing is simulated or kept.
 */
public final class Plume {
    /** Puffs of one plume; ticks one lives. */
    public static final int PUFFS = 72, LIFE = 3600;
    /** Puffs that stay at the column's foot, numbered after the others, so that no sky shows between smoke and crater. */
    public static final int FOOT = 5, ALL = PUFFS + FOOT;
    /** Ticks in which most of the rise happens, and until the wind has fully caught a puff. */
    private static final double RISE = 600, CATCH = 240;
    /** Blocks a tick at wind 1, as the clouds drift. */
    private static final double DRIFT = 0.5;

    /** Middle (blocks from the vent), radius, opacity 0..1, age 0..1, turn and shade of a puff. */
    public static final class Puff {
        public double x, y, z, radius, alpha, age, turn, shade;
    }

    private Plume() {}

    /** A wind of the weather engine (blocks a second) in the units {@link #puff} takes, where 1 is 10 blocks a second. */
    public static float wind(double blocksASecond) {
        return (float) (blocksASecond / 10);
    }

    /** Puff {@code i} at a time in ticks; alpha 0 if it is not there. {@code width}: the crater's radius. */
    public static void puff(int i, double ticks, long key, double smoke, double width, double windU, double windV, Puff out) {
        if (i >= PUFFS) {
            foot(i - PUFFS, ticks, key, smoke, width, windU, windV, out);
            return;
        }
        double p = ticks / LIFE + i / (double) PUFFS, born = Math.floor(p), t = (p - born) * LIFE;
        long s = Simplex.mix(Simplex.mix(key + i) ^ (long) born);
        double a = 2 * Math.PI * EruptionClock.random(s, 0), off = EruptionClock.random(s, 1), start = Grid.clamp(width * 0.2, 8, 30) * (0.5 + 1.5 * smoke);
        double up = height(smoke) * (1 - Math.exp(-t / RISE)), away = DRIFT * (t - CATCH * (1 - Math.exp(-t / CATCH)));
        out.radius = (start + (0.13 + 0.09 * smoke) * up + 0.09 * away * Math.hypot(windU, windV)) * (0.8 + 0.4 * EruptionClock.random(s, 2));
        out.x = Math.cos(a) * off * out.radius * 0.7 + windU * away;
        out.z = Math.sin(a) * off * out.radius * 0.7 + windV * away;
        out.y = up + out.radius * 0.4 * (EruptionClock.random(s, 3) - 0.3);
        out.age = t / LIFE;
        // Little smoke is gone sooner.
        double gone = out.age / (0.5 + 0.5 * smoke);
        out.alpha = gone >= 1 || smoke <= 0 ? 0 : Math.min(1, t / 50) * Math.pow(1 - gone, 1.3) * Math.min(1, smoke * 5) * (0.5 + 0.35 * smoke);
        out.turn = 2 * Math.PI * EruptionClock.random(s, 4) + (EruptionClock.random(s, 5) - 0.5) * 3 * out.age;
        out.shade = 0.7 + 0.6 * EruptionClock.random(s, 6);
    }

    /**
     * One of the steady puffs over the vent, lowest first: about as wide as the vent, its foot a little inside the ground, leaning with the
     * wind like the rest and turning slowly, so it boils without coming or going.
     */
    private static void foot(int k, double ticks, long key, double smoke, double width, double windU, double windV, Puff out) {
        long s = Simplex.mix(key + 1000 + k);
        double wide = Grid.clamp(width * 0.45, 12, 150) * (0.6 + 0.4 * smoke), up = Math.min(wide * (0.35 + 0.45 * k), 0.6 * height(smoke));
        // When a rising puff is at this height, as far as the wind has carried it by then.
        double t = -RISE * Math.log(1 - Math.min(0.9, up / height(smoke))), away = DRIFT * (t - CATCH * (1 - Math.exp(-t / CATCH)));
        out.radius = wide * (1 - 0.09 * k);
        out.x = windU * away;
        out.z = windV * away;
        out.y = up;
        out.age = 0.011 + 0.012 * k;
        out.alpha = smoke <= 0 ? 0 : Math.min(1, smoke * 5) * (0.35 + 0.45 * smoke) * (1 - 0.1 * k);
        out.turn = 2 * Math.PI * EruptionClock.random(s, 0) + (k % 2 == 0 ? 1 : -1) * ticks / 900;
        out.shade = 0.85 + 0.3 * EruptionClock.random(s, 1);
    }

    /** Puffs of the cloud that hides a mountain losing its top (G4.1.1.12). */
    public static final int VEIL = 110;

    /**
     * Puff {@code i} of that cloud: they billow out of the crater over the whole summit, boil there, and thin out in the end.
     *
     * @param thick 0..1, rises while the cloud grows and falls when it goes
     * @param wide  its radius
     */
    public static void veil(int i, double ticks, long key, double thick, double wide, double windU, double windV, Puff out) {
        long s = Simplex.mix(key + 5000 + i);
        double grown = 1 - (1 - thick) * (1 - thick), a = 2 * Math.PI * (EruptionClock.random(s, 0) + (i % 2 == 0 ? 1 : -1) * ticks / 24000), off = Math.sqrt((i + 0.5) / VEIL);
        out.radius = wide * (0.12 + 0.3 * grown) * (0.8 + 0.4 * EruptionClock.random(s, 1));
        double d = wide * grown * off;
        out.x = Math.cos(a) * d + windU * 60 * (1 - thick);
        out.z = Math.sin(a) * d + windV * 60 * (1 - thick);
        // Highest in the middle; low down round the edge, over the mountain's shoulders.
        out.y = wide * grown * ((1 - off * off) * 1.1 * EruptionClock.random(s, 2) + 0.12 * Math.sin(ticks / 90 + i)) + out.radius * 0.3;
        out.age = 0.2;
        out.alpha = Math.min(1, thick * 4) * 0.95;
        out.turn = 2 * Math.PI * EruptionClock.random(s, 3) + (i % 2 == 0 ? 1 : -1) * ticks / 500;
        out.shade = 0.55 + 0.5 * EruptionClock.random(s, 4);
    }

    /** Blocks above the vent at which the smoke stops rising. */
    public static double height(double smoke) {
        return 120 + 580 * smoke;
    }

    /** One billowy puff, alpha and grey per pixel: bright lumps with darker folds between them, fading out at an uneven edge. */
    public static int[] picture(int size) {
        int[] out = new int[size * size];
        Simplex noise = new Simplex(0x50554646L);
        for (int k = 0; k < out.length; k++) {
            double x = (k % size + 0.5) / size * 2 - 1, y = (k / size + 0.5) / size * 2 - 1, r = Math.hypot(x, y), lumps = 0, amp = 0.55, way = 2.2;
            for (int o = 0; o < 4; o++, amp *= 0.55, way *= 2.1) lumps += amp * (1 - 2 * Math.abs(noise.noise(x * way + 9 * o, y * way)));
            double edge = Grid.clamp((0.92 - r + 0.22 * lumps) / 0.55, 0, 1) * Grid.clamp((1 - r) / 0.12, 0, 1);
            int shade = (int) (255 * Grid.clamp(0.82 + 0.18 * lumps, 0, 1)), alpha = (int) (255 * edge * edge * (3 - 2 * edge));
            out[k] = alpha << 24 | shade << 16 | shade << 8 | shade;
        }
        return out;
    }
}
