package com.earthterrain.volcano.core;

import com.earthterrain.gen.core.Grid;
import com.earthterrain.gen.core.Simplex;
import com.earthterrain.gen.core.Volcanoes.Volcano;
import com.earthterrain.volcano.core.EruptionClock.Eruption;
import java.util.ArrayList;
import java.util.List;

/**
 * The magma under one volcano (G4.1.1.15). It comes up at a rate that follows from the volcano ({@link EruptionClock#round}), a little more in some years than in
 * others, and collects under a plug of old lava that grows harder with time. Nearly full, gas boils out and drives the rest: smoke, rumbling, eruption.
 * After it, a little stays and all begins anew. A strong quake can crack the plug of a chamber that is nearly full.
 *
 * <p>Worked out from the world's first day on, one eruption after the other. Safe to use from several threads.
 */
final class Chamber {
    /** Magma that stays after an eruption, pressure at which gas boils out (both as a share of what the plug holds); how full a quake must find it. */
    static final double LEFT = 0.15, BOILS = 0.97, NEARLY = 0.85;
    /** What the plug holds just after an eruption, of what it holds after a usual time. */
    static final double FRESH = 0.75;
    /** How much more and less magma comes in some years, and how long those last, in rounds. */
    private static final double SWING1 = 0.3, LONG1 = 3.7, SWING2 = 0.2, LONG2 = 1.9;
    /** Share of the warning that is only smoke. */
    static final double SMOKE = 0.6;
    /**
     * Magma leaves the chamber in pushes, one each so many usual days (as a share of a round), and climbs as high as the pressure lets it: from {@link #STIRS} full on at
     * all, then higher each time. One that gets stuck is a false alarm. Thin magma (shields) slips up quietly, sticky magma sets more in motion.
     */
    static final double PUSHES = 0.095, STIRS = 0.72, HIGHEST_STEEP = 0.78, HIGHEST_SHIELD = 0.5;
    /** Days a push goes on in a small and a large chamber, and days before the smoke from which the last one, which does not get stuck, is felt. */
    static final double PUSH_LO = 2.5, PUSH_HI = 6, LAST_LO = 1.5, LAST_HI = 4;
    /** How much faster the volcano swells while it smokes, rumbles, erupts, against a quiet day. */
    static final double[] SWELLS = {4, 10, 5};

    /** One filling: the day the last eruption ended, {@link #unrest} until then, and the days it will be nearly full and full. */
    private record Filling(long number, double begin, double unrest, double ready, double boils) {}

    private final Volcano v;
    private final EruptionClock.Opens opens;
    private final long seed;
    private final double round, size, fills, turn1, turn2;
    private final List<Filling> fillings = new ArrayList<>();
    /** The eruption that ended each filling but the last. */
    private final List<Eruption> over = new ArrayList<>();

    Chamber(Volcano v, long seed, double round, EruptionClock.Opens opens) {
        this.v = v;
        this.seed = seed;
        this.round = round;
        this.opens = opens;
        size = size(v);
        turn1 = 2 * Math.PI * EruptionClock.random(seed, 1);
        turn2 = 2 * Math.PI * EruptionClock.random(seed, 2);
        double quiet = round - warning(1) - lasts(1);
        fills = (BOILS - LEFT) / quiet;
        // Some way into its first filling when the world begins.
        fillings.add(filling(0, -0.5 * quiet * EruptionClock.random(seed, 3), 0));
    }

    /** Size of the chamber, 0.1..1: a broad volcano has a big one. */
    private static double size(Volcano v) {
        double lo = v.shield() ? 2000 : 900, hi = v.shield() ? 3200 : 1700;
        return Grid.clamp((v.radius() - lo) / (hi - lo), 0.1, 1);
    }

    /** Pressure an eruption broke out with, about 0.8 (set off early) to 1.1 (after a long quiet time), 1 = usual: read from its warning, which it made longer. */
    static double pressure(Volcano v, Eruption e) {
        return Grid.clamp((e.start() - e.smoke() - 1) / 2 / size(v), 0.5, 1.2);
    }

    private Filling filling(long number, double begin, double unrest) {
        return new Filling(number, begin, unrest, opens == null ? 0 : reaches(begin, NEARLY), reaches(begin, 1));
    }

    /** Days of smoke and rumbling, and of lava, for a chamber that lets out this share of a usual filling. Big ones take longer. */
    private double warning(double share) {
        return Grid.lerp(1, 3, Grid.clamp(size * share, 0, 1));
    }

    private double lasts(double share) {
        double t = Grid.clamp(size * share, 0, 1);
        // Shields run long and wide; steep ones throw most of it out as ash and bombs.
        return v.shield() ? Grid.lerp(0.5, 1.5, t) : Grid.lerp(0.2, 0.6, t);
    }

    /** Magma that came up until a day, in usual days. */
    private double risen(double day) {
        double a = 2 * Math.PI / (LONG1 * round), b = 2 * Math.PI / (LONG2 * round);
        return day - SWING1 / a * Math.cos(a * day + turn1) - SWING2 / b * Math.cos(b * day + turn2);
    }

    /** How near to boiling the chamber is, 1 = there. */
    private double full(double begin, double day) {
        return (LEFT + fills * (risen(day) - risen(begin))) / (BOILS * holds(begin, day));
    }

    private double holds(double begin, double day) {
        return FRESH + (1 - FRESH) * Math.sqrt(Math.max(0, day - begin) / round);
    }

    private double reaches(double begin, double full) {
        double lo = begin, hi = begin + 4 * round;
        for (int k = 0; k < 50; k++) {
            double m = (lo + hi) / 2;
            if (full(begin, m) < full) lo = m; else hi = m;
        }
        return hi;
    }

    /** The eruption that ends a filling, as far as can be known at a day: quakes later than that are not. */
    private Eruption ends(Filling f, double day) {
        double boils = f.boils;
        if (opens != null) {
            double q = day > f.ready ? opens.first(v, f.ready, Math.min(day, boils)) : Double.NaN;
            if (q < boils) boils = q;
        }
        double share = (full(f.begin, boils) * BOILS * holds(f.begin, boils) - LEFT) / (BOILS - LEFT), warn = warning(share), start = boils + warn, end = start + lasts(share);
        double big = Grid.clamp(size * size * share * share, 0, 1);
        int lava = (int) (v.shield() ? Grid.lerp(60_000, 300_000, big) : Grid.lerp(15_000, 70_000, big));
        return new Eruption(f.number, boils, boils + warn * SMOKE, start, end, end + Grid.lerp(1, 2.5, Math.sqrt(big)), lava, Simplex.mix(seed ^ Simplex.mix(f.number + 0x524F554EL)));
    }

    /** How far up magma has pushed at a day before the smoke, on the scale of {@link Restless}; 0 while nothing moves. */
    synchronized double push(double day) {
        int k = at(day);
        Filling f = fillings.get(k);
        if (day >= known(k, day).smoke()) return 0;
        double now = full(f.begin, day), last = Grid.lerp(LAST_LO, LAST_HI, size) * fills / (BOILS * holds(f.begin, day));
        return Math.max(Restless.SMOKES * Grid.clamp(1 - (1 - now) / last, 0, 1), stuck(f, day));
    }

    private double stuck(Filling f, double day) {
        double every = PUSHES * round, turn = risen(day) / every + EruptionClock.random(seed, 4), t = turn - Math.floor(turn);
        double share = Math.min(0.8, Grid.lerp(PUSH_LO, PUSH_HI, size) / every) / 2;
        if (Math.abs(t - 0.5) >= share) return 0;
        // As high as the pressure in the middle of the push takes it, so it swells and sinks evenly.
        double crest = full(f.begin, day + (0.5 - t) * every), reach = Grid.clamp((crest - STIRS) / (1 - STIRS), 0, 1);
        return (v.shield() ? HIGHEST_SHIELD : HIGHEST_STEEP) * reach * Math.pow(Math.cos(Math.PI / 2 * (t - 0.5) / share), 2);
    }

    /** Which filling a day belongs to: until all of its eruption is cold. */
    private int at(double day) {
        while (true) {
            Filling f = fillings.get(fillings.size() - 1);
            Eruption e = ends(f, day);
            if (day < e.cold()) break;
            over.add(e);
            fillings.add(filling(f.number + 1, e.end(), unrest(f, e, e.end())));
        }
        int lo = 0, hi = over.size();
        while (lo < hi) {
            int m = (lo + hi) >>> 1;
            if (over.get(m).cold() <= day) lo = m + 1; else hi = m;
        }
        return lo;
    }

    private Eruption known(int k, double day) {
        // Before it smokes nobody knows yet of a quake that will set it off early.
        return k < over.size() && day >= over.get(k).smoke() ? over.get(k) : ends(fillings.get(k), day);
    }

    /** The first eruption that is not all over at a day, as it looks then. */
    synchronized Eruption current(double day) {
        return known(at(day), day);
    }

    synchronized Eruption number(long n) {
        for (double day = 0; ; day += round) if (at(day) > n) return over.get((int) n);
    }

    private static double unrest(Filling f, Eruption e, double day) {
        double u = f.unrest + Math.min(day, e.smoke()) - f.begin;
        if (day > e.smoke()) u += SWELLS[0] * (Math.min(day, e.rumbling()) - e.smoke());
        if (day > e.rumbling()) u += SWELLS[1] * (Math.min(day, e.start()) - e.rumbling());
        if (day > e.start()) u += SWELLS[2] * (Math.min(day, e.end()) - e.start());
        return u;
    }

    /** How much the volcano has swollen and cracked until a day, in quiet days. */
    synchronized double unrest(double day) {
        int k = at(day);
        Eruption e = known(k, day);
        return day <= e.end() ? unrest(fillings.get(k), e, day) : unrest(fillings.get(k), e, e.end()) + day - e.end();
    }

    /** How full it is, 0..1; 1 when it erupts. */
    synchronized double full(double day) {
        int k = at(day);
        Eruption e = known(k, day);
        Filling f = fillings.get(k);
        if (day < e.smoke()) return BOILS * Grid.clamp(full(f.begin, day), 0, 1);
        if (day < e.start()) return Grid.lerp(BOILS, 1, (day - e.smoke()) / (e.start() - e.smoke()));
        return Grid.lerp(1, LEFT, e.out(day) / (double) e.lava());
    }
}
