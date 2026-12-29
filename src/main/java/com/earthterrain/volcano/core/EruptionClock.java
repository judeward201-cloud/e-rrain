package com.earthterrain.volcano.core;

import com.earthterrain.gen.core.Grid;
import com.earthterrain.gen.core.Plates;
import com.earthterrain.gen.core.RangeField;
import com.earthterrain.gen.core.Simplex;
import com.earthterrain.gen.core.Volcanoes;
import com.earthterrain.gen.core.Volcanoes.Volcano;
import com.earthterrain.gen.core.WorldNoise;
import java.util.concurrent.ConcurrentHashMap;

/**
 * When volcanoes erupt (G4.1.1, G4.1.1.15): whenever the magma that rises under each has filled its {@link Chamber}. Follows from the world, the volcano and the game
 * day, and from strong quakes if they are given, so nothing has to run or be saved while nobody is near.
 */
public final class EruptionClock {
    /** Tells of quakes that shake a volcano hard enough to open the way for its magma. */
    @FunctionalInterface
    public interface Opens {
        /** The day of the first one after {@code from}, up to and with {@code to}; not a number if there is none. */
        double first(Volcano v, double from, double to);
    }

    /** What a volcano does at a moment, in the order it happens. */
    public enum Stage { QUIET, SMOKE, RUMBLING, ERUPTION, COOLING }

    /**
     * One eruption. Days: smoke starts, quakes start, lava starts, lava ends, all is cold. {@code lava}: blocks that come out;
     * {@code number}: the volcano's how manieth; {@code seed}: for everything random in it.
     */
    public record Eruption(long number, double smoke, double rumbling, double start, double end, double cold, int lava, long seed) {
        public Stage stage(double day) {
            return day < smoke || day >= cold ? Stage.QUIET : day < rumbling ? Stage.SMOKE : day < start ? Stage.RUMBLING
                    : day < end ? Stage.ERUPTION : Stage.COOLING;
        }

        /** The day a stage starts; for {@link Stage#QUIET} the day all is over. */
        public double starts(Stage s) {
            return switch (s) { case SMOKE -> smoke; case RUMBLING -> rumbling; case ERUPTION -> start; case COOLING -> end; case QUIET -> cold; };
        }

        /** The same eruption, all of it so many days later. */
        public Eruption later(double days) {
            return new Eruption(number, smoke + days, rumbling + days, start + days, end + days, cold + days, lava, seed);
        }

        /** Blocks of lava that have come out by a day: fast at first, then less and less. */
        public int out(double day) {
            double t = Grid.clamp((day - start) / (end - start), 0, 1);
            return (int) Math.round(lava * (1 - (1 - t) * (1 - t)));
        }
    }

    /** Game days between two eruptions of an active volcano, on average: the more magma its place gives, the nearer to the first. */
    public static final double ROUND_LO = 60, ROUND_HI = 120;
    /** How many times as long a sleeping one waits. */
    public static final double SLEEP = 10;
    /** The shortest round the stages fit in. */
    static final double SHORTEST = 20;

    private final long seed;
    /** Null where only the seed is known: then all plates count as moving at a middling speed. */
    private final WorldNoise wn;
    public final double lo, hi;
    private final Opens opens;
    private final ConcurrentHashMap<Long, Chamber> chambers = new ConcurrentHashMap<>();

    public EruptionClock(long seed) {
        this(seed, ROUND_LO, ROUND_HI);
    }

    public EruptionClock(long seed, double lo, double hi) {
        this(seed, null, lo, hi, null);
    }

    /** @param opens null if no quakes play a part */
    public EruptionClock(WorldNoise wn, double lo, double hi, Opens opens) {
        this(wn.seed, wn, lo, hi, opens);
    }

    private EruptionClock(long seed, WorldNoise wn, double lo, double hi, Opens opens) {
        if (lo < SHORTEST || hi < lo) throw new IllegalArgumentException("rounds of " + lo + " to " + hi + " days");
        this.seed = Simplex.mix(seed ^ 0x4552555054L);
        this.wn = wn;
        this.lo = lo;
        this.hi = hi;
        this.opens = opens;
    }

    /** How much magma a volcano's place gives, 0..1: how fast one plate dives there or two part, a hotspot always much; and less with age. */
    double supply(Volcano v) {
        double melt = 0.8;
        if (v.source() != Volcanoes.Source.HOTSPOT) {
            melt = 0.6;
            if (wn != null) {
                double[] p = RangeField.beltCoords(wn, v.x(), v.z());
                Plates.Melt m = wn.plates.melt(p[0], p[1]);
                melt = Grid.clamp(v.source() == Volcanoes.Source.ARC ? m.arc() : m.rift(), 0, 1);
            }
        }
        double old = Activity.of(v) == Activity.SLEEPING ? (v.age() - Activity.SLEEPS) / (Activity.DIES - Activity.SLEEPS) : v.age() / Activity.SLEEPS;
        return 0.6 * melt + 0.4 * (1 - Grid.clamp(old, 0, 1));
    }

    /** Days it usually takes this volcano from one eruption to the next. */
    double round(Volcano v) {
        return Grid.lerp(hi, lo, supply(v)) * (Activity.of(v) == Activity.SLEEPING ? SLEEP : 1);
    }

    /** Null if it is dead. */
    private Chamber chamber(Volcano v) {
        if (Activity.of(v) == Activity.DEAD) return null;
        Chamber c = chambers.get(v.key());
        return c != null ? c : chambers.computeIfAbsent(v.key(), k -> new Chamber(v, Simplex.mix(seed ^ Simplex.mix(k)), round(v), opens));
    }

    /** The volcano's eruption {@code n} (its first is 0), or null if it is dead. For tests and tools: all until then is worked out. */
    public Eruption eruption(Volcano v, long n) {
        Chamber c = chamber(v);
        return c == null ? null : c.number(n);
    }

    /** The eruption going on at a day until all of it is cold, else the coming one as it looks on that day (a strong quake can bring it nearer); null if the volcano is dead. */
    public Eruption current(Volcano v, double day) {
        Chamber c = chamber(v);
        return c == null ? null : c.current(day);
    }

    /** The first eruption that is not over at a day, or null if the volcano is dead. */
    public Eruption next(Volcano v, double day) {
        Eruption e = current(v, day);
        return e == null || day < e.end ? e : current(v, e.cold);
    }

    public Stage stage(Volcano v, double day) {
        Eruption e = current(v, day);
        return e == null ? Stage.QUIET : e.stage(day);
    }

    /** How full its chamber is, 0..1: from 0.97 on it smokes, at 1 it erupts. 0 if it is dead. */
    public double full(Volcano v, double day) {
        Chamber c = chamber(v);
        return c == null ? 0 : c.full(day);
    }

    /** How much magma has moved the volcano until a day, in days of quiet filling: grows many times faster before and in an eruption. */
    public double unrest(Volcano v, double day) {
        Chamber c = chamber(v);
        return c == null ? 0 : c.unrest(day);
    }

    /** How far up magma is that has not broken through, on the scale of {@link Restless}: 0 on most days, and once it smokes. */
    public double push(Volcano v, double day) {
        Chamber c = chamber(v);
        return c == null ? 0 : c.push(day);
    }

    static double random(long s, int k) {
        return Simplex.hash01(s, k, 0);
    }
}
