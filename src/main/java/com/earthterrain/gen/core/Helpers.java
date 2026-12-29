package com.earthterrain.gen.core;

import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntConsumer;

/**
 * Shares the rows of a region's slow maps between threads (G5.2.6). The calling thread works too and never waits for a helper
 * to become free, so a busy pool costs nothing and can't lock up. The helpers have their own threads, a priority below the
 * game's and C2ME's: a new region must not hold up chunks (G5.2.4).
 */
final class Helpers {
    private Helpers() {}

    /** Helper threads; {@code -Dearth_terrain.helpers=0} leaves all work to the caller (to measure it). */
    private static final int COUNT = Integer.getInteger("earth_terrain.helpers", Math.max(0, Runtime.getRuntime().availableProcessors() / 2 - 1));
    private static final ThreadPoolExecutor POOL = COUNT <= 0 ? null : pool();

    private static ThreadPoolExecutor pool() {
        AtomicInteger n = new AtomicInteger();
        ThreadPoolExecutor p = new ThreadPoolExecutor(COUNT, COUNT, 5, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), r -> {
            Thread t = new Thread(r, "earth_terrain-rows-" + n.incrementAndGet());
            t.setDaemon(true);
            t.setPriority(Thread.NORM_PRIORITY - 1);
            return t;
        });
        p.allowCoreThreadTimeOut(true);
        return p;
    }

    /** Calls {@code row} once for each of 0..n-1, in any order and on several threads: rows must not depend on each other. */
    static void rows(int n, IntConsumer row) {
        Job job = new Job(n, row);
        // Only free helpers: work left in the queue for later would find nothing to do any more.
        for (int k = POOL == null ? 0 : Math.min(COUNT - POOL.getActiveCount(), n - 1); k > 0; k--) POOL.execute(job);
        job.run();
        job.await();
    }

    private static final class Job implements Runnable {
        private final int n;
        private final IntConsumer row;
        private final AtomicInteger next = new AtomicInteger();
        private int done;
        private Throwable failed;

        Job(int n, IntConsumer row) {
            this.n = n;
            this.row = row;
        }

        @Override
        public void run() {
            int count = 0;
            Throwable bad = null;
            for (int j; (j = next.getAndIncrement()) < n; count++) {
                try {
                    if (bad == null) row.accept(j);
                } catch (Throwable t) {
                    bad = t;
                }
            }
            synchronized (this) {
                done += count;
                if (bad != null) failed = bad;
                if (done == n) notifyAll();
            }
        }

        /** Until the rows the helpers have begun are finished. */
        synchronized void await() {
            boolean interrupted = false;
            while (done < n) {
                try {
                    wait();
                } catch (InterruptedException e) {
                    interrupted = true;
                }
            }
            if (interrupted) Thread.currentThread().interrupt();
            if (failed != null) throw new IllegalStateException("a row failed", failed);
        }
    }
}
