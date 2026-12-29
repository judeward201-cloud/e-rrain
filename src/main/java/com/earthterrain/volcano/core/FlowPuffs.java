package com.earthterrain.volcano.core;

import com.earthterrain.gen.core.Grid;
import com.earthterrain.gen.core.Simplex;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The cloud of a pyroclastic flow: puffs that each parcel way ({@link PyroFlow.Track}) leaves behind as it races on. They swell and boil
 * up, rise and thin out. A function of the time, like {@link Plume}.
 */
public final class FlowPuffs {
    /** Seconds between two puffs of a way, and one lives. */
    public static final double EVERY = 1.5, LIFE = 20;

    private FlowPuffs() {}

    /** Number of the first puff of a way that may be there at a time (seconds since the outbreak), and one past the last; none if equal. */
    public static int first(PyroFlow.Track t, double time) {
        return (int) Math.max(0, Math.ceil((time - t.start() - LIFE) / EVERY));
    }

    public static int end(PyroFlow.Track t, double time) {
        return time < t.start() ? first(t, time) : Math.max(first(t, time), (int) Math.min(t.seconds() / EVERY, (time - t.start()) / EVERY) + 1);
    }

    /** Blocks of a square in which ways keep each other company, and how many it takes, with its neighbours, to be fully seen. */
    private static final int NEAR = 24, FULL = 4;

    /**
     * How much of each puff is seen, per way and puff number: a way on its own left single puffs hanging over the forest beside the cloud.
     * None for a puff born where no other way comes near, all of it where {@value #FULL} ways or more pass.
     */
    public static float[][] company(List<PyroFlow.Track> ways) {
        Map<Long, BitSet> at = new HashMap<>();
        for (int w = 0; w < ways.size(); w++) {
            float[] p = ways.get(w).at();
            for (int k = 0; k < p.length; k += 3) at.computeIfAbsent(square(p[k], p[k + 2], 0, 0), s -> new BitSet()).set(w);
        }
        float[][] out = new float[ways.size()][];
        BitSet seen = new BitSet();
        for (int w = 0; w < out.length; w++) {
            PyroFlow.Track t = ways.get(w);
            out[w] = new float[(int) (t.seconds() / EVERY) + 1];
            for (int n = 0; n < out[w].length; n++) {
                double x = on(t, n * EVERY, 0), z = on(t, n * EVERY, 2);
                seen.clear();
                for (int i = -1; i <= 1; i++) for (int j = -1; j <= 1; j++) {
                    BitSet s = at.get(square(x, z, i, j));
                    if (s != null) seen.or(s);
                }
                seen.clear(w);
                out[w][n] = (float) Math.min(1, seen.cardinality() / (FULL - 1.0));
            }
        }
        return out;
    }

    private static long square(double x, double z, int i, int j) {
        return (long) (Math.floor(x / NEAR) + i) << 32 ^ (long) (Math.floor(z / NEAR) + j) & 0xFFFFFFFFL;
    }

    /** Puff {@code n} of way {@code way} (its number) at a time: middle in the world, not relative to a vent. */
    public static void puff(PyroFlow.Track t, int way, int n, double time, Plume.Puff out) {
        double born = n * EVERY, age = time - t.start() - born;
        long s = Simplex.mix(way * 1000L + n + 0x464C4F57L);
        double fast = speed(t, born), size = 11 + 0.6 * fast, a = 2 * Math.PI * EruptionClock.random(s, 0);
        double grown = 1 - Math.exp(-age / 3), on = Math.min(1, age / 4) * (2 - Math.min(1, age / 4)) * 0.8; // still pushed on a little
        double at = Math.min(t.seconds(), born + on);
        out.age = age / LIFE;
        out.radius = size * (0.5 + 1.3 * grown) * (0.8 + 0.4 * EruptionClock.random(s, 1));
        out.x = on(t, at, 0) + Math.cos(a) * size * 0.4;
        out.z = on(t, at, 2) + Math.sin(a) * size * 0.4;
        out.y = on(t, at, 1) + out.radius * 0.55 + 1.8 * age * (0.6 + 0.8 * EruptionClock.random(s, 2));
        out.alpha = out.age >= 1 || age < 0 ? 0 : Math.min(1, age / 0.6) * Math.pow(1 - out.age, 1.2) * 0.9;
        out.turn = a + (EruptionClock.random(s, 3) - 0.5) * 2.5 * grown;
        out.shade = 0.65 + 0.7 * EruptionClock.random(s, 4);
    }

    private static double on(PyroFlow.Track t, double second, int axis) {
        int k = (int) Math.min(second, Math.max(0, t.seconds() - 1));
        float[] at = t.at();
        return t.seconds() < 1 ? at[axis] : Grid.lerp(at[k * 3 + axis], at[k * 3 + 3 + axis], Grid.clamp(second - k, 0, 1));
    }

    private static double speed(PyroFlow.Track t, double second) {
        double to = Math.min(t.seconds(), second + 1), from = Math.max(0, to - 1);
        return to <= from ? 0 : Math.hypot(on(t, to, 0) - on(t, from, 0), on(t, to, 2) - on(t, from, 2)) / (to - from);
    }
}
