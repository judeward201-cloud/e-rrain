package com.earthterrain.gen.core;

import java.lang.management.ManagementFactory;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Compares two versions of the plan and region code (G1.5.5.35, G5.2.6). Plain Java: compile {@code gen/core} of each version into its own
 * folder with this class, run it with both and compare the output.
 * <ul>
 *   <li>{@code hash [reverse]}: one line per map of several plan tiles and regions, a hash of every bit of it. {@code reverse}
 *       builds them in the opposite order; run it with other {@code -Djava.util.concurrent.ForkJoinPool.common.parallelism} too.</li>
 *   <li>{@code time}: CPU milliseconds per cold plan tile and per region stage. Run it with that property at 0, so that all work is on
 *       the one thread it measures.</li>
 * </ul>
 */
public final class LoadCheck {
    private LoadCheck() {}

    /** seed, tile x, tile z. Seed 12345's two share a border many rivers cross. */
    private static final long[][] TILES = {{42, 0, 0}, {42, -1, 0}, {777, 0, 0}, {777, 0, -1}, {8675309, 0, 0}, {8675309, 1, 0}, {12345, -1, -1}, {12345, -1, 0}};
    /** seed, region x, region z; (7, .) and (-8, .) lie on a plan tile's edge; the last two hold river deltas. */
    private static final long[][] REGIONS = {{42, 0, 0}, {42, 7, 3}, {777, 0, 0}, {777, -8, -1}, {8675309, 0, 0}, {8675309, 7, 7}, {42, 1, -6}, {777, 7, 5}};

    public static void main(String[] a) {
        if (a[0].equals("hash")) hash(a.length > 1); else time();
    }

    /** The region of the highest volcanic island near the origin. */
    private static long[] island(long seed) {
        Volcanoes.Volcano best = null;
        for (Volcanoes.Volcano v : noise(seed).volcanoes.in(-100_000, -100_000, 100_000, 100_000)) {
            if (v.sea() && v.base() + v.height() > 60 && (best == null || v.base() + v.height() > best.base() + best.height())) best = v;
        }
        return best == null ? null : new long[] {seed, (long) Math.floor(best.x() / 8192), (long) Math.floor(best.z() / 8192)};
    }

    private static WorldNoise noise(long seed) {
        return new WorldNoise(seed, GenSettings.DEFAULT);
    }

    private static void hash(boolean reverse) {
        long[][] regions = Arrays.copyOf(REGIONS, REGIONS.length + 3);
        for (int k = 0; k < 3; k++) regions[REGIONS.length + k] = island(new long[] {42, 777, 8675309}[k]);
        Map<Long, WorldNoise> noises = new java.util.HashMap<>();
        java.util.TreeMap<String, String> out = new java.util.TreeMap<>();
        int all = TILES.length + regions.length;
        for (int q = 0; q < all; q++) {
            int k = reverse ? all - 1 - q : q;
            long[] t = k < TILES.length ? TILES[k] : regions[k - TILES.length];
            if (t == null) continue;
            WorldNoise wn = noises.computeIfAbsent(t[0], LoadCheck::noise);
            String at = t[0] + " (" + t[1] + "," + t[2] + ")";
            if (k < TILES.length) {
                ContinentalPlan p = wn.plan((int) t[1], (int) t[2]);
                out.put("tile " + at, p.segments.size() + " segments " + Long.toHexString(of(p, new IdentityHashMap<>())));
                int n = 0; // one line each, in their order
                for (Deltas.Delta d : wn.deltas.tile((int) t[1], (int) t[2])) out.put("deltas " + at + " " + n++, (int) d.x + "," + (int) d.z + " " + Long.toHexString(of(d, new IdentityHashMap<>())));
            } else {
                RegionMaps m = RegionPipeline.generate(wn, GenSettings.DEFAULT, (int) t[1], (int) t[2]);
                for (Field f : RegionMaps.class.getDeclaredFields()) {
                    if (Modifier.isStatic(f.getModifiers()) || f.getName().equals("stageMs")) continue;
                    out.put("region " + at + " " + f.getName(), Long.toHexString(of(get(f, m), new IdentityHashMap<>())));
                }
            }
        }
        out.forEach((k, v) -> System.out.println(k + " " + v));
    }

    private static Object get(Field f, Object o) {
        try {
            f.setAccessible(true);
            return f.get(o);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Hash of all numbers an object holds, exact to the bit. */
    private static long of(Object o, IdentityHashMap<Object, Boolean> seen) {
        if (o == null) return 1;
        if (o instanceof Double d) return Simplex.mix(Double.doubleToRawLongBits(d) + 3);
        if (o instanceof Float f) return Simplex.mix(Float.floatToRawIntBits(f) + 5L);
        if (o instanceof Number || o instanceof Boolean || o instanceof String || o instanceof Character) return Simplex.mix(o.hashCode() + 7L);
        if (o instanceof Enum<?> e) return Simplex.mix(e.ordinal() + 11L);
        if (seen.put(o, true) != null) return 13;
        long h = 17;
        if (o.getClass().isArray()) {
            for (int i = 0; i < Array.getLength(o); i++) h = Simplex.mix(h * 31 + of(Array.get(o, i), seen));
        } else if (o instanceof Collection<?> c) {
            for (Object x : c) h = Simplex.mix(h * 31 + of(x, seen));
        } else if (o instanceof Map<?, ?> m) {
            for (Map.Entry<?, ?> e : m.entrySet()) h += Simplex.mix(of(e.getKey(), seen) * 31 + of(e.getValue(), seen));
        } else {
            for (Field f : o.getClass().getDeclaredFields()) {
                if (!Modifier.isStatic(f.getModifiers())) h = Simplex.mix(h * 31 + of(get(f, o), seen));
            }
        }
        return h;
    }

    private static long cpu() {
        return ManagementFactory.getThreadMXBean().getCurrentThreadCpuTime();
    }

    private static long bytes() {
        return ((com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean()).getThreadAllocatedBytes(Thread.currentThread().threadId());
    }

    private static void time() {
        for (int warm = 0; warm < 2; warm++) RegionPipeline.generate(noise(5), GenSettings.DEFAULT, warm, 0);
        double gates = 0, tile = 0, mb = 0;
        for (int k = 0; k < 6; k++) { // a new noise each time: cold caches
            long t = cpu();
            new PlanGates(noise(TILES[k][0]), GenSettings.DEFAULT, (int) TILES[k][1], (int) TILES[k][2]);
            gates += (cpu() - t) / 6e6;
            t = cpu();
            long b = bytes();
            ContinentalPlan.build(noise(TILES[k][0]), GenSettings.DEFAULT, (int) TILES[k][1], (int) TILES[k][2]);
            tile += (cpu() - t) / 6e6;
            mb += (bytes() - b) / 6e6;
        }
        System.out.printf("tile %.0f (gates %.0f) %.0f MB%n", tile, gates, mb);
        for (int k = 0; k < 6; k++) { // all deltas of a tile, and those the first region asks for
            WorldNoise wn = noise(TILES[k][0]);
            wn.plan((int) TILES[k][1], (int) TILES[k][2]);
            long t = cpu();
            int n = wn.deltas.tile((int) TILES[k][1], (int) TILES[k][2]).size();
            double all = (cpu() - t) / 1e6;
            wn = noise(TILES[k][0]);
            double x = TILES[k][1] * (double) ContinentalPlan.TILE_BLOCKS + 8192, z = TILES[k][2] * (double) ContinentalPlan.TILE_BLOCKS + 8192;
            wn.plan((int) TILES[k][1], (int) TILES[k][2]);
            t = cpu();
            wn.deltas.near(x, z, x + 9000, z + 9000);
            System.out.printf("deltas %d (%d,%d): %d, %.0f ms, one region %.0f ms%n", TILES[k][0], TILES[k][1], TILES[k][2], n, all, (cpu() - t) / 1e6);
        }
        long[] island = island(42);
        long[][] regions = Arrays.copyOf(REGIONS, REGIONS.length + 1);
        regions[REGIONS.length] = island;
        for (long[] r : regions) {
            WorldNoise wn = noise(r[0]);
            double ox = r[1] * 8192.0, oz = r[2] * 8192.0;
            ContinentalPlan.segmentsNear(wn::plan, ox - 800, oz - 800, ox + 9000, oz + 9000); // the tiles are timed above
            long t = cpu(), b = bytes();
            RegionMaps m = RegionPipeline.generate(wn, GenSettings.DEFAULT, (int) r[1], (int) r[2]);
            System.out.printf("region %d (%d,%d)%s %.0f %.0f MB %s%n", r[0], r[1], r[2], r == island ? " island" : "", (cpu() - t) / 1e6, (bytes() - b) / 1e6, m.stageMs);
        }
    }
}
