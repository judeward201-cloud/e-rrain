package com.earthterrain.quake.core;

import com.earthterrain.gen.core.Simplex;
import com.earthterrain.gen.core.Volcanoes;
import com.earthterrain.gen.core.Volcanoes.Volcano;
import com.earthterrain.gen.core.WorldNoise;
import com.earthterrain.volcano.core.Activity;
import com.earthterrain.volcano.core.EruptionClock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * All earthquakes of a world, past and future (G4.2.1, G4.2.3). They are not drawn: rock sticks on {@link Faults} ({@link Spots}), loads up as fast as the plates
 * move and breaks when full ({@link Strain}). Volcanoes shake while magma pushes into them, most before and during an eruption ({@link EruptionClock#unrest}).
 * Worked out per square of land from the world's first day on when somebody asks, always with the same answer: nothing runs or is saved.
 * Safe to use from several threads.
 */
public final class Quakes {
    /** Days over which passed-on load seeps in, so how long aftershocks go on. */
    static final int SPAN = 8;
    /** Weakest quake there is, and how many fewer there are per step of 1 in magnitude, as a power of ten (Earth: 1). */
    public static final double LEAST = 2.8, B = 0.85;
    /** Quakes a day under a fresh volcano while its chamber fills; the sizes of its cracks and the strongest. */
    static final double VOLCANO_RATE = 0.023, VOLCANO_MAX = 4.4;
    static final int CRACKS = 4;
    /** Strength of shaking that opens the way for magma that is nearly ready. */
    static final double OPENS = 6;
    /** Aftershocks of quakes made by hand: from a main quake this strong on; the strongest is this much weaker; none more than AFTER_LOW weaker. */
    static final double AFTER_FROM = 4.6, AFTER_GAP = 1.0, AFTER_LOW = 2.4, AFTER_MOST = 40;
    /** Days within which aftershocks come thickest. */
    private static final double AFTER_SOON = Strain.SOON;
    /** Steps of a day in which the moment of a volcano's quake is looked for: the same steps whoever asks. */
    private static final double STEP = 1 / 64.0;

    /** A spot that holds: the quake it will be if nothing else happens (its day too), how full it is (1 = breaks), how strongly it would be felt at the place asked for. */
    public record Load(Quake quake, double full, double strength) {}

    private final WorldNoise wn;
    private final double rate;
    public final Faults faults;
    private final EruptionClock clock;
    private final ConcurrentHashMap<Long, Strain> squares = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, List<Volcano>> volcanoes;
    private final Function<Long, Strain> make;

    /** @param rate how many times as fast as usual the faults load up (a config value); 0 for no quakes at all */
    public Quakes(WorldNoise wn, double rate) {
        this(wn, rate, EruptionClock.ROUND_LO, EruptionClock.ROUND_HI);
    }

    /** @param daysLo days between two eruptions of a volcano, least and most ({@link EruptionClock}) */
    public Quakes(WorldNoise wn, double rate, double daysLo, double daysHi) {
        this.wn = wn;
        this.rate = rate;
        faults = new Faults(wn);
        volcanoes = new ConcurrentHashMap<>();
        make = key -> new Strain(new Spots(wn, faults, (int) (key >> 32), (int) (long) key, rate));
        clock = new EruptionClock(wn, daysLo, daysHi, rate > 0 ? this::opens : null);
    }

    private Quakes(Quakes of) {
        wn = of.wn;
        rate = of.rate;
        faults = of.faults;
        volcanoes = of.volcanoes;
        make = key -> of.square(key).copy();
        clock = new EruptionClock(wn, of.clock.lo, of.clock.hi, rate > 0 ? this::opens : null);
    }

    /** The same quakes, to look ahead with: how loaded the ground is can only be asked for the latest day asked for, so asking for later days goes here. */
    public Quakes ahead() {
        return new Quakes(this);
    }

    /** When the volcanoes erupt, with these quakes setting some off. */
    public EruptionClock clock() {
        return clock;
    }

    private Strain square(long key) {
        Strain s = squares.get(key);
        return s != null ? s : squares.computeIfAbsent(key, make);
    }

    private static long key(int tx, int tz) {
        return (long) tx << 32 | tz & 0xFFFFFFFFL;
    }

    /** Squares with land within a distance of a place. */
    private static List<Long> around(double x, double z, double far) {
        List<Long> out = new ArrayList<>();
        double side = Spots.SIDE;
        for (int tz = (int) Math.floor((z - far) / side); tz <= Math.floor((z + far) / side); tz++) for (int tx = (int) Math.floor((x - far) / side); tx <= Math.floor((x + far) / side); tx++) {
            double dx = Math.max(0, Math.max(tx * side - x, x - (tx + 1) * side)), dz = Math.max(0, Math.max(tz * side - z, z - (tz + 1) * side));
            if (dx * dx + dz * dz <= far * far) out.add(key(tx, tz));
        }
        return out;
    }

    /** Farthest from its fault's square that a quake of this strength can be felt. */
    private static double far(double strength) {
        return Shaking.reach(Faults.Kind.DIVE.max, strength) + Shaking.breaks(Faults.Kind.DIVE.max) / 2 + Faults.Kind.DIVE.deepest / Faults.Kind.DIVE.slope;
    }

    /** Quakes that start after day {@code from}, up to and with day {@code to}, and shake firm rock at (x, z) at least this strongly; in order of time. */
    public List<Quake> between(double from, double to, double x, double z, double strength) {
        List<Quake> out = new ArrayList<>();
        if (!(to > from) || rate <= 0) return out;
        for (long k : around(x, z, far(strength))) {
            for (Quake q : square(k).between(from, to)) if (Shaking.at(q, x, z, 0) >= strength) out.add(q);
        }
        double far = Shaking.reach(VOLCANO_MAX, strength);
        for (long k : around(x, z, far + 2500)) for (Volcano v : alive(k)) if (Math.hypot(v.x() - x, v.z() - z) <= far + v.radius()) volcanic(v, from, to, q -> {
            if (Shaking.at(q, x, z, 0) >= strength) out.add(q);
        });
        out.sort(ORDER);
        return out;
    }

    private static final Comparator<Quake> ORDER = Comparator.comparingDouble(Quake::day).thenComparingLong(Quake::id);

    /** Quakes that start in a span of days and are noticed at any of the places (x, z) whose ground adds the most ({@link Site#MOST}); each once, in order of time. */
    public List<Quake> near(double from, double to, List<double[]> places) {
        if (places.size() == 1) return between(from, to, places.get(0)[0], places.get(0)[1], Shaking.FELT - Site.MOST);
        java.util.TreeSet<Quake> out = new java.util.TreeSet<>(ORDER);
        for (double[] p : places) out.addAll(between(from, to, p[0], p[1], Shaking.FELT - Site.MOST));
        return List.copyOf(out);
    }

    /** The spots around a place that would be felt there at least this strongly if they broke, the strongest first. */
    public List<Load> loads(double day, double x, double z, double strength) {
        List<Load> out = new ArrayList<>();
        if (rate > 0) for (long k : around(x, z, far(strength))) square(k).loads(day, x, z, strength, out);
        out.sort(Comparator.comparingDouble(Load::strength).reversed().thenComparingDouble(l -> l.quake().day()));
        return out;
    }

    /** All quakes of a square of side {@link Spots#SIDE}, without the volcanoes'. */
    List<Quake> in(int tx, int tz, double from, double to) {
        return square(key(tx, tz)).between(from, to);
    }

    // Volcanoes.

    private List<Volcano> alive(long key) {
        return volcanoes.computeIfAbsent(key, k -> {
            double x = (int) (k >> 32) * (double) Spots.SIDE, z = (int) (long) k * (double) Spots.SIDE;
            return !Volcanoes.ENABLED ? List.of() : wn.volcanoes.in(x, z, x + Spots.SIDE, z + Spots.SIDE).stream().filter(v -> Activity.of(v) != Activity.DEAD).toList();
        });
    }

    /** Magma that pushes in cracks the rock: each of a volcano's few cracks breaks whenever the volcano has swollen by so much again. */
    private void volcanic(Volcano v, double from, double to, java.util.function.Consumer<Quake> out) {
        double a = clock.unrest(v, from), b = clock.unrest(v, to), young = VOLCANO_RATE * rate * (1 - v.age() / Activity.DIES), each = Math.pow(10, -B * (VOLCANO_MAX - LEAST) / CRACKS);
        double most = young * (1 - each) / (1 - Math.pow(each, CRACKS));
        for (int c = 0; c < CRACKS; c++, most *= each) {
            long s = Simplex.mix(v.key() ^ 0x4352414B43L + c);
            double first = Spots.hash(s, 0);
            for (long k = (long) Math.floor(a * most + first) + 1; k <= (long) Math.floor(b * most + first) + 1; k++) {
                double at = (k - first) / most;
                long lo = (long) Math.floor(from / STEP) - 1, hi = (long) Math.ceil(to / STEP);
                if (clock.unrest(v, hi * STEP) < at) break;
                while (hi - lo > 1) {
                    long m = (lo + hi) >> 1;
                    if (clock.unrest(v, m * STEP) < at) lo = m; else hi = m;
                }
                double x0 = lo * STEP, x1 = hi * STEP, u0 = clock.unrest(v, x0), u1 = clock.unrest(v, x1);
                double day = u1 > u0 ? x0 + (x1 - x0) * (at - u0) / (u1 - u0) : x1;
                if (day <= from || day > to) continue;
                double turn = 2 * Math.PI * Spots.hash(s, 1), r = v.radius() * 0.6 * Spots.hash(s, 2), along = Math.PI * Spots.hash(s, 3), deep = 150 + 600 * Spots.hash(s, 4);
                double m = LEAST + (c + Spots.hash(s, 5)) * (VOLCANO_MAX - LEAST) / CRACKS, len = Shaking.breaks(m);
                out.accept(new Quake(Simplex.mix(s ^ k) | 1, day, v.x() + r * Math.cos(turn), v.z() + r * Math.sin(turn), deep, Math.max(100, deep - len / 3), m,
                        Quake.Cause.VOLCANO, Math.cos(along), Math.sin(along), len, 0));
            }
        }
    }

    private static final double OPENS_FAR = far(OPENS);

    /** The first day in a span that a quake shakes a volcano hard enough to open the way for its magma; not a number if none does. */
    private double opens(Volcano v, double from, double to) {
        double first = Double.NaN;
        for (long k : around(v.x(), v.z(), OPENS_FAR)) for (Quake q : square(k).strong(from, to)) {
            if (q.day() >= first) break;
            if (Shaking.at(q, v.x(), v.z(), 0) >= OPENS) first = q.day();
        }
        return first;
    }

    /** Whether what the volcano clock needs to know at a day is worked out already, so that asking it costs nothing. */
    public boolean ready(Volcano v, double day) {
        for (long k : around(v.x(), v.z(), OPENS_FAR)) {
            Strain s = squares.get(k);
            if (s == null || s.upTo() < day - 1) return false;
        }
        return true;
    }

    /** A quake made by hand, breaking the rock east to west under (x, z), and after it in the list its aftershocks. */
    public static List<Quake> made(long seed, double day, double x, double z, double magnitude) {
        Dice d = new Dice(seed);
        Quake q = quake(d, day, x, z, 400, magnitude, Quake.Cause.INSIDE, 1, 0, 0);
        List<Quake> out = new ArrayList<>(List.of(q));
        if (magnitude >= AFTER_FROM) after(d, q, out);
        return out;
    }

    /** Aftershocks of a quake made by hand, which no load explains: along the broken rock, many at first, then ever fewer. */
    private static void after(Dice d, Quake q, List<Quake> out) {
        double low = Math.max(LEAST, q.magnitude() - AFTER_LOW), high = q.magnitude() - AFTER_GAP;
        int count = d.count(Math.min(AFTER_MOST, Math.pow(10, B * (high - low))));
        for (int i = 0; i < count; i++) {
            double day = q.day() + AFTER_SOON * (Math.pow(1 + SPAN / AFTER_SOON, d.next()) - 1);
            double along = q.length() * (d.next() - 0.5), across = q.length() * 0.3 * (d.next() - 0.5), m = magnitude(d, low, high);
            out.add(quake(d, Math.min(day, q.day() + SPAN), q.x() + along * q.alongX() - across * q.alongZ(), q.z() + along * q.alongZ() + across * q.alongX(),
                    Math.max(150, q.depth() * (0.5 + 0.8 * d.next())), m, q.cause(), q.alongX(), q.alongZ(), q.id()));
        }
    }

    private static Quake quake(Dice d, double day, double x, double z, double depth, double m, Quake.Cause cause, double ax, double az, long main) {
        double len = Shaking.breaks(m);
        return new Quake(d.id(), day, x, z, depth, Math.max(100, depth - len / 3), m, cause, ax, az, len, main);
    }

    private static double magnitude(Dice d, double low, double high) {
        return sized(d.next(), low, high);
    }

    /** Magnitude of the quake that is stronger than this share of all, when small ones are common and strong ones rare. */
    static double sized(double share, double low, double high) {
        return low - Math.log10(1 - share * (1 - Math.pow(10, -B * (high - low)))) / B;
    }

    /** A row of random numbers that only depends on where it starts; only for quakes made by hand. */
    private static final class Dice {
        private long s;

        Dice(long s) {
            this.s = s;
        }

        double next() {
            return (id() >>> 11) * 0x1.0p-53;
        }

        /** Never 0. */
        long id() {
            s += 0x9E3779B97F4A7C15L;
            return Simplex.mix(s) | 1;
        }

        /** How many things happen that happen this often on average (Poisson). */
        int count(double mean) {
            double left = Math.exp(-mean), p = next();
            int k = 0;
            while (p > left && k < 500) { p *= next(); k++; }
            return k;
        }
    }
}
