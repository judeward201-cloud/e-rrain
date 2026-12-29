package com.earthterrain.gen.region;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.PriorityBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Region job ordering (G5.2.3): the region nearest to a player is built first, so far requests (Distant Horizons,
 * weather) never queue ahead of the region a player is about to fly into. Order never changes a region's content.
 * Plain Java, no Minecraft.
 */
public final class RegionJobs {
    private RegionJobs() {}

    /** Player positions (x, z pairs) in blocks; set by the server tick. Empty: first come, first served. */
    private static volatile double[] players = new double[0];
    private static final AtomicLong SEQ = new AtomicLong();

    public static void setPlayers(double[] xz) {
        players = xz.clone();
    }

    /** Squared distance in blocks from the region's centre to the nearest player; 0 when there are no players. */
    public static double priority(int rx, int rz, int regionBlocks, double[] xz) {
        if (xz.length < 2) return 0;
        double cx = (rx + 0.5) * regionBlocks, cz = (rz + 0.5) * regionBlocks, best = Double.MAX_VALUE;
        for (int i = 0; i + 1 < xz.length; i += 2) {
            double dx = xz[i] - cx, dz = xz[i + 1] - cz;
            best = Math.min(best, dx * dx + dz * dz);
        }
        return best;
    }

    public static Job job(int rx, int rz, int regionBlocks, Runnable work) {
        return new Job(priority(rx, rz, regionBlocks, players), SEQ.incrementAndGet(), work);
    }

    /** Lower priority value runs first; equal values in request order. */
    public record Job(double priority, long seq, Runnable work) implements Runnable, Comparable<Job> {
        @Override public void run() { work.run(); }
        @Override public int compareTo(Job o) {
            int c = Double.compare(priority, o.priority);
            return c != 0 ? c : Long.compare(seq, o.seq);
        }
    }

    /** A fixed pool that takes the lowest-priority-value job first. */
    public static ThreadPoolExecutor pool(int threads, String name) {
        AtomicInteger n = new AtomicInteger();
        return new ThreadPoolExecutor(threads, threads, 0, TimeUnit.MILLISECONDS, new PriorityBlockingQueue<>(), r -> {
            Thread t = new Thread(r, name + "-" + n.incrementAndGet());
            t.setDaemon(true);
            t.setPriority(Thread.NORM_PRIORITY - 1);
            return t;
        });
    }

    /** Region coordinates {rx, rz, ...} of every region whose owned area meets the block box grown by {@code margin}. */
    public static int[] regionsFor(int x0, int z0, int x1, int z1, int margin, int regionBlocks) {
        int ax = Math.floorDiv(x0 - margin, regionBlocks), bx = Math.floorDiv(x1 + margin, regionBlocks);
        int az = Math.floorDiv(z0 - margin, regionBlocks), bz = Math.floorDiv(z1 + margin, regionBlocks);
        List<Integer> out = new ArrayList<>();
        for (int rz = az; rz <= bz; rz++) for (int rx = ax; rx <= bx; rx++) { out.add(rx); out.add(rz); }
        return out.stream().mapToInt(Integer::intValue).toArray();
    }
}
