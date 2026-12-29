package com.earthterrain.quake.core;

import com.earthterrain.gen.core.Simplex;
import com.earthterrain.gen.core.Volcanoes;
import com.earthterrain.gen.core.WorldNoise;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * All earthquakes of a world, past and future (G4.2.1), from its seed: which quakes start in a square of land in a span of days is drawn when
 * somebody asks, always with the same answer. Nothing runs or is saved, and days nobody was near can be asked for later.
 *
 * <p>Quakes break faults ({@link Faults}); the faster the plates move there, the more of them. A few small ones come from volcanoes that are not
 * dead, and rare ones from inside the plates. Strong ones are followed by aftershocks. Safe to use from several threads.
 */
public final class Quakes {
    /** Days drawn at once, and how long aftershocks go on. */
    static final int SPAN = 8;
    /** Weakest quake there is, and how many fewer there are per step of 1 in magnitude, as a power of ten (Earth: 1). */
    public static final double LEAST = 2.8, B = 0.85;
    /** Quakes per day: per 1000 blocks of fault moving at speed 1; per living volcano when fresh; per square of land. */
    static final double FAULT_RATE = 0.022, VOLCANO_RATE = 0.03, INSIDE_RATE = 0.0006;
    static final double VOLCANO_MAX = 4.4, INSIDE_MAX = 5.6;
    /** Age at which a volcano is dead and quiet. */
    static final double DEAD = 0.6;
    /** Aftershocks: from a main quake this strong on; the strongest is this much weaker; none more than AFTER_LOW weaker. */
    static final double AFTER_FROM = 4.6, AFTER_GAP = 1.0, AFTER_LOW = 2.4, AFTER_MOST = 40;
    /** Days within which aftershocks come thickest. */
    private static final double AFTER_SOON = 0.03;

    private final WorldNoise wn;
    private final long seed;
    private final double rate;
    public final Faults faults;
    private final ConcurrentHashMap<Key, List<Quake>> drawn = new ConcurrentHashMap<>();
    private record Key(int cx, int cz, long span) {}

    /** @param rate how many times as many quakes as usual (a config value); 0 for none. Changing it draws other quakes. */
    public Quakes(WorldNoise wn, double rate) {
        this.wn = wn;
        this.rate = rate;
        seed = Simplex.mix(wn.seed ^ 0x5155414B45L);
        faults = new Faults(wn);
    }

    /** Quakes that start after day {@code from}, up to and with day {@code to}, and shake firm rock at (x, z) at least this strongly; in order of time. */
    public List<Quake> between(double from, double to, double x, double z, double strength) {
        List<Quake> out = new ArrayList<>();
        if (!(to > from) || rate <= 0) return out;
        double far = Shaking.reach(Faults.Kind.DIVE.max, strength) + Shaking.breaks(Faults.Kind.DIVE.max) / 2 + Faults.Kind.DIVE.deepest / Faults.Kind.DIVE.slope;
        // One span further back: its quakes may still have aftershocks.
        for (long s = (long) Math.floor(from / SPAN) - 1; s <= (long) Math.floor(to / SPAN); s++) {
            for (int cz = Faults.cell(z - far); cz <= Faults.cell(z + far); cz++) for (int cx = Faults.cell(x - far); cx <= Faults.cell(x + far); cx++) {
                for (Quake q : drawn(cx, cz, s)) {
                    if (q.day() > from && q.day() <= to && Shaking.at(q, x, z, 0) >= strength) out.add(q);
                }
            }
        }
        out.sort(ORDER);
        return out;
    }

    private static final Comparator<Quake> ORDER = Comparator.comparingDouble(Quake::day).thenComparingLong(Quake::id);

    /** Quakes drawn for a square of side {@link Faults#CELL} in a span of days, with their aftershocks, which may start in the next span. */
    List<Quake> drawn(int cx, int cz, long span) {
        Key key = new Key(cx, cz, span);
        List<Quake> v = drawn.get(key);
        if (v == null) {
            if (drawn.size() > 20_000) drawn.clear(); // only a memory
            drawn.put(key, v = draw(cx, cz, span));
        }
        return v;
    }

    private List<Quake> draw(int cx, int cz, long span) {
        List<Faults.Piece> pieces = faults.in(cx, cz);
        double x0 = cx * (double) Faults.CELL, z0 = cz * (double) Faults.CELL;
        List<Volcanoes.Volcano> volcanoes = Volcanoes.ENABLED ? wn.volcanoes.in(x0, z0, x0 + Faults.CELL, z0 + Faults.CELL) : List.of();
        double[] upTo = new double[pieces.size() + volcanoes.size() + 1];
        double sum = 0;
        for (int k = 0; k < upTo.length; k++) {
            if (k < pieces.size()) sum += FAULT_RATE * pieces.get(k).length() / 1000 * pieces.get(k).speed() * pieces.get(k).kind().rate;
            else if (k < upTo.length - 1) sum += VOLCANO_RATE * Math.max(0, 1 - volcanoes.get(k - pieces.size()).age() / DEAD);
            else sum += INSIDE_RATE;
            upTo[k] = sum;
        }
        Dice d = new Dice(Simplex.mix(Simplex.mix(Simplex.mix(seed + cx) ^ cz) ^ span));
        int count = d.count(sum * rate * SPAN);
        if (count == 0) return List.of();
        List<Quake> out = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            double day = (span + d.next()) * SPAN, pick = d.next() * sum;
            int k = 0;
            while (k < upTo.length - 1 && upTo[k] <= pick) k++;
            Quake q = k < pieces.size() ? onFault(d, day, pieces.get(k))
                    : k < upTo.length - 1 ? volcanic(d, day, volcanoes.get(k - pieces.size())) : inside(d, day, x0, z0);
            out.add(q);
            if (q.magnitude() >= AFTER_FROM) after(d, q, out);
        }
        return List.copyOf(out);
    }

    private static Quake onFault(Dice d, double day, Faults.Piece p) {
        double m = magnitude(d, LEAST, p.kind().max), t = d.next();
        double deep = 200 + (p.kind().deepest - 200) * d.next() * d.next(), off = deep / p.kind().slope;
        double len = p.length();
        return quake(d, day, p.x0() + (p.x1() - p.x0()) * t + p.downX() * off, p.z0() + (p.z1() - p.z0()) * t + p.downZ() * off, deep, m,
                Quake.Cause.valueOf(p.kind().name()), (p.x1() - p.x0()) / len, (p.z1() - p.z0()) / len, 0);
    }

    private static Quake volcanic(Dice d, double day, Volcanoes.Volcano v) {
        double a = 2 * Math.PI * d.next(), r = v.radius() * 0.6 * d.next(), b = Math.PI * d.next();
        return quake(d, day, v.x() + r * Math.cos(a), v.z() + r * Math.sin(a), 150 + 600 * d.next(), magnitude(d, LEAST, VOLCANO_MAX),
                Quake.Cause.VOLCANO, Math.cos(b), Math.sin(b), 0);
    }

    private static Quake inside(Dice d, double day, double x0, double z0) {
        double b = Math.PI * d.next();
        return quake(d, day, x0 + Faults.CELL * d.next(), z0 + Faults.CELL * d.next(), 400 + 1200 * d.next(), magnitude(d, LEAST, INSIDE_MAX),
                Quake.Cause.INSIDE, Math.cos(b), Math.sin(b), 0);
    }

    /** Aftershocks: along the broken rock, many at first, then ever fewer. */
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

    /** Small quakes are common and strong ones rare, up to the strongest the fault can make. */
    private static double magnitude(Dice d, double low, double high) {
        return low - Math.log10(1 - d.next() * (1 - Math.pow(10, -B * (high - low)))) / B;
    }

    /** A row of random numbers that only depends on where it starts. */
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
