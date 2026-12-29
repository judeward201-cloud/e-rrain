package com.earthterrain.gen.chunk;

import com.earthterrain.gen.underground.CaveRivers;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * How long chunks wait for their cell's underground river to be planned (G5.2.10), without and with planning ahead in turns:
 * --args="seed r speed rounds regionsDir". One player per row of cells flies east through the cells up to r from the origin at that many blocks a second.
 * Chunks get their biomes the way the game does it and ask for their river two chunks later, on four threads. Prints per run how many chunks waited
 * over 5 ms and the longest wait of each cell; the cells a player starts in are given apart, as nothing can be ready there.
 */
public final class CaveRiverWaits {
    public static void main(String[] a) throws Exception {
        long seed = Long.parseLong(a[0]);
        int r = Integer.parseInt(a[1]), rounds = Integer.parseInt(a[3]), n = CaveRivers.CELL / 16;
        double speed = Double.parseDouble(a[2]);
        // The first round warms up and is not printed.
        for (int round = 0; round <= rounds; round++) for (boolean ahead : new boolean[]{false, true}) {
            CaveRivers.AHEAD = ahead;
            HeadlessChunks hc = new HeadlessChunks(seed, Path.of(a[4]));
            CaveRivers rivers = hc.generator().caveRivers();
            ExecutorService pool = Executors.newFixedThreadPool(4);
            ConcurrentHashMap<Long, Double> worst = new ConcurrentHashMap<>();
            java.util.concurrent.atomic.AtomicInteger chunks = new java.util.concurrent.atomic.AtomicInteger(), late = new java.util.concurrent.atomic.AtomicInteger();
            java.util.concurrent.ConcurrentLinkedQueue<Double> biomes = new java.util.concurrent.ConcurrentLinkedQueue<>();
            List<Future<?>> all = new ArrayList<>();
            // The regions round the start, as while a player joins.
            for (int row = -r; row < r; row++) hc.biomes(-r * n, row * n + n / 2);
            long start = System.nanoTime();
            for (int step = 0; step < 2 * r * n; step++) {
                long due = start + (long) (step * 16e9 / speed), now;
                while ((now = System.nanoTime()) < due) Thread.sleep(Math.max(1, (due - now) / 1_000_000));
                for (int row = -r; row < r; row++) for (int side = -1; side <= 1; side++) {
                    int cx = -r * n + step, cz = row * n + n / 2 + side;
                    all.add(pool.submit(() -> {
                        long b0 = System.nanoTime();
                        hc.biomes(cx, cz);
                        biomes.add((System.nanoTime() - b0) / 1e6);
                        if (cx - 2 < -r * n || !CaveRivers.tries(seed, (cx - 2) * 16, cz * 16)) return;
                        long t0 = System.nanoTime();
                        rivers.near((cx - 2) * 16, cz * 16);
                        double ms = (System.nanoTime() - t0) / 1e6;
                        chunks.incrementAndGet();
                        if (ms > 5) late.incrementAndGet();
                        worst.merge((long) Math.floorDiv(cx - 2, n) << 32 | Math.floorDiv(cz, n) & 0xFFFFFFFFL, ms, Math::max);
                    }));
                }
            }
            for (Future<?> f : all) f.get();
            double secs = (System.nanoTime() - start) / 1e9;
            pool.shutdown();
            int from = -r;
            if (round > 0) System.out.printf("seed %d round %d %s: %d chunks in cells that try, %d waited over 5 ms, %.0f s%n  cells flown into: %s%n  cells started in: %s%n  biomes of a chunk: %s%n", seed, round, ahead ? "ahead " : "before",
                    chunks.get(), late.get(), secs, numbers(worst.entrySet().stream().filter(e -> (int) (e.getKey() >> 32) != from).mapToDouble(e -> e.getValue()).toArray()),
                    numbers(worst.entrySet().stream().filter(e -> (int) (e.getKey() >> 32) == from).mapToDouble(e -> e.getValue()).toArray()),
                    numbers(biomes.stream().mapToDouble(d -> d).toArray()));
        }
    }

    private static String numbers(double[] s) {
        if (s.length == 0) return "none";
        Arrays.sort(s);
        return String.format("%d, mean %.1f, 95%% %.1f, worst %.1f ms", s.length, Arrays.stream(s).average().orElse(0), s[Math.min(s.length - 1, (int) (0.95 * s.length))], s[s.length - 1]);
    }
}
