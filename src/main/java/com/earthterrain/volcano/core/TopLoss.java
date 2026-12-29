package com.earthterrain.volcano.core;

import com.earthterrain.gen.core.Grid;
import com.earthterrain.gen.core.Simplex;
import com.earthterrain.gen.core.Volcanoes.Volcano;
import com.earthterrain.volcano.core.EruptionClock.Eruption;

/**
 * Which volcano blows its top off, and when (G4.1.1.12). No dice: a high, steep one still in its youth does when an eruption breaks out so hard that the summit does not
 * hold, which takes a long quiet time first. Once each; that it has happened is kept by the world, not worked out again.
 */
public final class TopLoss {
    /** Lowest mountain that has a top to lose, and how hard ({@link PyroFlow#violence}) an eruption must be. */
    static final double HIGH = 300, HOLDS = 1.0665;
    /** Days before the first smoke from which the mountain swells and shakes. */
    public static final double SWELLS = 4;
    /** Days from the pyroclastic flow to the loss of the top: the flow is seen first. */
    private static final double AFTER = 0.05;

    private TopLoss() {}

    /** Whether it could, some day. */
    public static boolean can(Volcano v) {
        return PyroFlow.can(v) && !v.sea() && v.height() >= HIGH && Activity.of(v) == Activity.ACTIVE;
    }

    /** The day an eruption takes the top off, or NaN if the mountain holds. */
    public static double due(Volcano v, Eruption e) {
        if (e == null || !can(v) || PyroFlow.violence(v, e) < HOLDS) return Double.NaN;
        double flow = PyroFlow.due(v, e, 0), from = Double.isNaN(flow) ? e.start() + 0.2 * (e.end() - e.start()) : flow + AFTER;
        return Math.min(from, Grid.lerp(e.start(), e.end(), 0.7));
    }

    /**
     * What is seen and felt of a mountain about to lose its top: it shakes and steams days before the usual smoke, always harder, and throws dark blasts of steam every
     * hour or two once it rumbles.
     */
    public static Signs signs(Eruption e, double day, Signs usual) {
        double from = e.smoke() - SWELLS;
        if (day < from || day >= e.start()) return usual;
        double t = (day - from) / (e.start() - from), blast = day < e.rumbling() ? 0 : Math.pow(Math.max(0, Math.sin(2 * Math.PI * 12 * day)), 6);
        return new Signs(Math.min(1, Math.max(usual.smoke(), 0.1 * Math.min(1, (day - from) / SWELLS)) + 0.4 * blast), Math.max(usual.dark(), 0.1) + 0.3 * blast,
                Math.max(usual.rumble(), 0.05 + 0.6 * t), Math.max(usual.restless(), 0.25 + 0.7 * t));
    }

    /** What tells the lava that runs out of the new opening from the one before. */
    public static long lava(long eruption) {
        return Simplex.mix(eruption + 0x544F50L);
    }

    /** The rest of an eruption from a day on, for that lava: as much as has not come out yet, pressed as hard as before. */
    public static Eruption rest(Eruption e, double day) {
        double d = Grid.clamp(day, e.start(), e.end() - 1e-3) - e.start();
        return new Eruption(e.number(), e.smoke() + d, e.rumbling() + d, e.start() + d, e.end(), e.cold(), Math.max(1, e.lava() - e.out(e.start() + d)), lava(e.seed()));
    }
}
