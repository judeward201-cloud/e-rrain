package com.earthterrain.gen.chunk;

import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;

/**
 * Time spent in each of the generator's stages, summed over all worker threads (C2ME runs many at once), and the
 * wall-clock span from the first stage started to the last one finished since the last reset. Read by {@code /tc genspeed}.
 */
public final class GenTimes {
    public enum Stage { BIOMES, FILL, VEINS, CAVES, CARVERS, CARVER_GUARD, STRUCTURE_GROUND, FEATURES }

    private static final LongAdder[] NANOS = new LongAdder[Stage.values().length];
    private static final LongAdder[] COUNT = new LongAdder[Stage.values().length];
    private static final AtomicLong FIRST = new AtomicLong(Long.MAX_VALUE), LAST = new AtomicLong(Long.MIN_VALUE);

    static {
        for (int i = 0; i < NANOS.length; i++) { NANOS[i] = new LongAdder(); COUNT[i] = new LongAdder(); }
    }

    private GenTimes() {}

    public static long start() {
        long t = System.nanoTime();
        FIRST.accumulateAndGet(t, Math::min);
        return t;
    }

    public static void end(Stage s, long start) {
        long t = System.nanoTime();
        NANOS[s.ordinal()].add(t - start);
        COUNT[s.ordinal()].increment();
        LAST.accumulateAndGet(t, Math::max);
    }

    public static void reset() {
        for (int i = 0; i < NANOS.length; i++) { NANOS[i].reset(); COUNT[i].reset(); }
        FIRST.set(Long.MAX_VALUE);
        LAST.set(Long.MIN_VALUE);
    }

    /** One line per stage: chunks and ms per chunk; then the wall-clock span and chunks finished per second. */
    public static String report() {
        StringBuilder sb = new StringBuilder("stage\tchunks\tms/chunk (CPU, all threads)\n");
        double total = 0;
        for (Stage s : Stage.values()) {
            long c = COUNT[s.ordinal()].sum();
            double ms = c == 0 ? 0 : NANOS[s.ordinal()].sum() / 1e6 / c;
            total += ms;
            sb.append(s.name().toLowerCase()).append('\t').append(c).append('\t').append(String.format("%.2f", ms)).append('\n');
        }
        sb.append(String.format("all stages\t\t%.2f%n", total));
        long first = FIRST.get(), last = LAST.get();
        long done = COUNT[Stage.FEATURES.ordinal()].sum();
        if (last > first && done > 0) {
            double sec = (last - first) / 1e9;
            sb.append(String.format("wall %.2f s for %d chunks with features: %.1f chunks/s", sec, done, done / sec));
        }
        return sb.toString();
    }
}
