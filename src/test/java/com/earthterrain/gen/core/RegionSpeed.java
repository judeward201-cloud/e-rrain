package com.earthterrain.gen.core;

import java.lang.management.ManagementFactory;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.*;

/**
 * Two builds of the mod side by side in one process (G5.2.11): are their region maps the same cell for cell, and what does a region cost in each?
 * Args: mode, the folders with the main classes of the old and of the new build, the number below, seeds (with commas between them; left out: 42, 777, 8675309).
 * <ul>
 *   <li>{@code same size}: size x size regions round the origin per seed, every array of {@link RegionMaps} compared bit by bit.</li>
 *   <li>{@code time rounds}: processor time and memory of the calling thread, in turns; every round walks over neighbouring regions of a new world.
 *       Run with {@code -Dearth_terrain.helpers=0}, or the helpers' share is missing.</li>
 *   <li>{@code profile rounds}: where the new build spends its time, sampled. Also with no helpers.</li>
 * </ul>
 */
public final class RegionSpeed {
    private static long[] SEEDS = {42, 777, 8675309};

    public static void main(String[] a) throws Exception {
        Build[] b = {new Build(a[1]), new Build(a[2])};
        int k = Integer.parseInt(a[3]);
        if (a.length > 4) SEEDS = Arrays.stream(a[4].split(",")).mapToLong(Long::parseLong).toArray();
        boolean ok = true;
        switch (a[0]) {
            case "same" -> ok = same(b, k);
            case "time" -> time(b, k);
            case "profile" -> profile(b[1], k);
            default -> throw new IllegalArgumentException(a[0]);
        }
        System.exit(ok ? 0 : 1);
    }

    /** One build, with classes of its own. */
    private static final class Build {
        final Method world, region;

        Build(String classes) throws Exception {
            URL own = RegionSpeed.class.getProtectionDomain().getCodeSource().getLocation();
            var loader = new URLClassLoader(new URL[]{Path.of(classes).toUri().toURL(), own}, ClassLoader.getPlatformClassLoader());
            Class<?> c = loader.loadClass(Inside.class.getName());
            world = c.getMethod("world", long.class);
            region = c.getMethod("region", Object.class, int.class, int.class);
        }

        Object world(long seed) throws Exception {
            return world.invoke(null, seed);
        }

        Object region(Object world, int rx, int rz) throws Exception {
            return region.invoke(null, world, rx, rz);
        }
    }

    /** Runs with the classes of one build. */
    public static final class Inside {
        public static Object world(long seed) {
            return new WorldNoise(seed, GenSettings.DEFAULT);
        }

        public static Object region(Object world, int rx, int rz) {
            return RegionPipeline.generate((WorldNoise) world, GenSettings.DEFAULT, rx, rz);
        }
    }

    private static Map<String, Object> fields(Object maps) throws Exception {
        Map<String, Object> out = new TreeMap<>();
        for (var f : maps.getClass().getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers()) || f.getName().equals("stageMs")) continue;
            f.setAccessible(true);
            out.put(f.getName(), f.get(maps));
        }
        return out;
    }

    private static boolean same(Build[] b, int size) throws Exception {
        int bad = 0;
        for (long seed : SEEDS) {
            Object[] w = {b[0].world(seed), b[1].world(seed)};
            Map<String, Integer> differ = new TreeMap<>();
            int compared = 0;
            for (int q = 0; q < size * size; q++) {
                int rx = q % size - size / 2, rz = q / size - size / 2;
                var x = fields(b[0].region(w[0], rx, rz));
                var y = fields(b[1].region(w[1], rx, rz));
                for (var e : x.entrySet()) {
                    Object o = e.getValue(), p = y.get(e.getKey());
                    if (e.getKey().equals("idle") || e.getKey().equals("ring")) continue; // only while it is made
                    compared++;
                    if (!Objects.deepEquals(o, p)) differ.merge(e.getKey(), 1, Integer::sum); // floats by their bits
                }
                System.out.printf(Locale.ROOT, "seed %d region %d,%d%n", seed, rx, rz);
            }
            System.out.printf(Locale.ROOT, "SAME seed %d: %d regions, %d fields compared, regions that differ by field: %s%n", seed, size * size, compared, differ);
            bad += differ.size();
        }
        return bad == 0;
    }

    private static void time(Build[] b, int rounds) throws Exception {
        var cpu = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        final int regions = 6 * SEEDS.length;
        double[][] ms = new double[2][rounds];
        double[] mb = new double[2], known = new double[2];
        List<Map<String, Double>> stages = List.of(new LinkedHashMap<>(), new LinkedHashMap<>());
        for (int round = -1; round < rounds; round++) {
            for (long seed : SEEDS) for (int turn = 0; turn < 2; turn++) {
                int v = (turn + round + 1) % 2;
                Object w = b[v].world(seed);
                b[v].region(w, 0, 0); // the shared tiles round the first region: a world start, not what a region costs
                for (int r = 1; r <= 6; r++) {
                    long t = cpu.getCurrentThreadCpuTime(), bytes = cpu.getCurrentThreadAllocatedBytes();
                    Object m = b[v].region(w, r, 0);
                    if (round < 0) continue;
                    ms[v][round] += (cpu.getCurrentThreadCpuTime() - t) / 1e6 / regions;
                    mb[v] += (cpu.getCurrentThreadAllocatedBytes() - bytes) / 1048576.0 / regions / rounds;
                    @SuppressWarnings("unchecked") var st = (Map<String, Long>) m.getClass().getField("stageMs").get(m);
                    t = cpu.getCurrentThreadCpuTime();
                    b[v].region(w, r, 0); // once more: the shared tiles are there now, as with all neighbours made
                    known[v] += (cpu.getCurrentThreadCpuTime() - t) / 1e6 / regions / rounds;
                    st.forEach((k, x) -> stages.get(v).merge(k, x / (double) regions / rounds, Double::sum));
                }
            }
            if (round >= 0) System.out.printf(Locale.ROOT, "round %d: old %.0f, new %.0f ms (%+.1f%%)%n", round, ms[0][round], ms[1][round], (ms[1][round] / ms[0][round] - 1) * 100);
            else System.out.println("warm");
        }
        for (int v = 0; v < 2; v++) {
            double[] s = ms[v].clone();
            Arrays.sort(s);
            System.out.printf(Locale.ROOT, "%s: median %.0f, least %.0f ms CPU a region (mean %.0f with the shared tiles there), %.1f MB made; wall by stage", v == 0 ? "OLD" : "NEW", s[rounds / 2], s[0], known[v], mb[v]);
            stages.get(v).forEach((k, x) -> System.out.printf(Locale.ROOT, " %s %.0f", k, x));
            System.out.println();
        }
    }

    private static void profile(Build b, int rounds) throws Exception {
        Thread me = Thread.currentThread();
        Map<String, Integer> self = new HashMap<>(), under = new HashMap<>();
        int[] all = {0};
        sampling = false;
        Thread watch = new Thread(() -> {
            while (true) {
                try { Thread.sleep(3); } catch (InterruptedException e) { return; }
                if (!sampling) continue;
                StackTraceElement[] st = me.getStackTrace();
                all[0]++;
                Set<String> seen = new HashSet<>();
                boolean first = true;
                for (var f : st) {
                    if (!f.getClassName().startsWith("com.earthterrain") || f.getClassName().contains("RegionSpeed")) continue;
                    String name = f.getClassName().replaceAll(".*\\.", "") + "." + f.getMethodName();
                    if (first) self.merge(name + ":" + f.getLineNumber(), 1, Integer::sum);
                    first = false;
                    if (seen.add(name)) under.merge(name, 1, Integer::sum);
                }
            }
        });
        watch.setDaemon(true);
        watch.start();
        for (int round = -1; round < rounds; round++) {
            for (long seed : SEEDS) {
                Object w = b.world(seed);
                sampling = false;
                b.region(w, 0, 0);
                sampling = round >= 0;
                for (int r = 1; r <= 6; r++) b.region(w, r, 0);
                sampling = false;
            }
            System.out.println("round " + round);
        }
        watch.interrupt();
        watch.join();
        for (var m : List.of(under, self)) {
            System.out.println(m == under ? "UNDER (share of samples with the method on the stack)" : "SELF (line)");
            m.entrySet().stream().sorted((x, y) -> y.getValue() - x.getValue()).limit(m == under ? 70 : 45)
                    .forEach(e -> System.out.printf(Locale.ROOT, "  %5.1f%% %s%n", 100.0 * e.getValue() / all[0], e.getKey()));
        }
    }

    private static volatile boolean sampling;
}
