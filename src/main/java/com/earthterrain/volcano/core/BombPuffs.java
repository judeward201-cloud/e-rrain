package com.earthterrain.volcano.core;

import com.earthterrain.gen.core.Simplex;

/** The smoke a bomb leaves along its arc and the dust where it strikes, as functions of the time. {@code Puff.age} is 0 fresh .. 1 gone; places in the world. */
public final class BombPuffs {
    /** Seconds between two puffs of the trail, and one lives; puffs of the dust, and seconds it lasts. */
    static final double EVERY = 0.12, LIFE = 5, DUST = 5;
    public static final int CLOUDS = 9;

    private BombPuffs() {}

    /** First puff of the trail there may be at a time, and one past the last. {@code end}: seconds after the throw at which it struck, or infinity. */
    public static int first(double t) {
        return (int) Math.max(0, Math.ceil((t - LIFE) / EVERY));
    }

    public static int end(double t, double end) {
        return t < 0 ? 0 : (int) Math.floor(Math.min(t, end) / EVERY) + 1;
    }

    public static void trail(Bomb b, int n, double t, Plume.Puff out) {
        double born = n * EVERY, age = t - born;
        long s = Simplex.mix(b.id() * 4099L + n);
        out.age = age / LIFE;
        out.radius = b.size() * (1.1 + 0.6 * EruptionClock.random(s, 0)) * (1 + 1.5 * age);
        out.x = b.x(born) + (EruptionClock.random(s, 1) - 0.5) * b.size() * age;
        out.y = b.y(born) + 0.4 * age;
        out.z = b.z(born) + (EruptionClock.random(s, 2) - 0.5) * b.size() * age;
        out.alpha = age < 0 || out.age >= 1 ? 0 : Math.min(1, age / 0.1) * Math.pow(1 - out.age, 1.4) * 0.7 * Math.max(0, Math.min(1, (born - 1) / 1.5)); // none in the fountain
        out.turn = 6.28 * EruptionClock.random(s, 3);
        out.shade = 0.7 + 0.5 * EruptionClock.random(s, 4);
    }

    /** Dust thrown up at x, y, z, {@code t} seconds after the strike. */
    public static void dust(Bomb b, int k, double x, double y, double z, double t, Plume.Puff out) {
        long s = Simplex.mix(b.id() * 77L + k + 900_001);
        double a = 2 * Math.PI * (k + EruptionClock.random(s, 0)) / CLOUDS, gone = 1 - Math.exp(-t / 0.7), far = b.size() * (1 + 2.6 * EruptionClock.random(s, 1)) * gone;
        out.age = t / DUST;
        out.radius = b.size() * (0.8 + 2 * gone) * (0.8 + 0.4 * EruptionClock.random(s, 2));
        out.x = x + Math.cos(a) * far;
        out.z = z + Math.sin(a) * far;
        out.y = y + 0.5 * out.radius + b.size() * 3 * EruptionClock.random(s, 3) * gone;
        out.alpha = t < 0 || out.age >= 1 ? 0 : Math.min(1, t / 0.15) * Math.pow(1 - out.age, 1.3) * 0.75;
        out.turn = a;
        out.shade = 0.7 + 0.5 * EruptionClock.random(s, 4);
    }
}
