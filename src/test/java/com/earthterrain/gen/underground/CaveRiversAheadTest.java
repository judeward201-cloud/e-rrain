package com.earthterrain.gen.underground;

import static org.junit.jupiter.api.Assertions.*;

import com.earthterrain.gen.chunk.RiverScan;
import com.earthterrain.gen.core.GenSettings;
import com.earthterrain.gen.core.RegionMaps;
import com.earthterrain.gen.core.RegionSource;
import com.earthterrain.gen.core.WorldNoise;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** G5.2.10: cells planned in the background, by many threads at once and in any order give the same rivers, and nobody gets stuck. */
@Tag("slow")
class CaveRiversAheadTest {
    private static final long SEED = 8675309L;

    private static List<int[]> cells(int n) {
        List<int[]> out = new ArrayList<>();
        for (int cz = 1; out.size() < n; cz++) for (int cx = 1; cx < 5 && out.size() < n; cx++) {
            if (CaveRivers.tries(SEED, cx * CaveRivers.CELL, cz * CaveRivers.CELL)) out.add(new int[]{cx, cz});
        }
        return out;
    }

    private static long print(CaveRiver r) throws Exception {
        return r == null ? 0 : CavePlanProfile.print(r, 0);
    }

    @Test
    void sameRiversFromAnyOrderAndManyThreads() throws Exception {
        RiverScan.Source src = RiverScan.Source.shared(SEED);
        List<int[]> cells = cells(8);
        CaveRivers alone = new CaveRivers(src);
        long[] want = new long[cells.size()];
        int rivers = 0;
        for (int i = 0; i < want.length; i++) {
            want[i] = print(alone.at(cells.get(i)[0], cells.get(i)[1]));
            if (want[i] != 0) rivers++;
        }
        assertTrue(rivers > 0, "no river to compare");
        ExecutorService pool = Executors.newFixedThreadPool(6);
        try {
            for (int round = 0; round < 3; round++) {
                CaveRivers both = new CaveRivers(src);
                List<Future<Void>> jobs = new ArrayList<>();
                for (int t = 0; t < 6; t++) {
                    List<Integer> order = new ArrayList<>();
                    for (int i = 0; i < want.length; i++) order.add(i);
                    Collections.shuffle(order, new Random(10 * round + t));
                    boolean plans = t < 3;
                    jobs.add(pool.submit(() -> {
                        if (plans) for (int i : order) both.ahead(cells.get(i)[0], cells.get(i)[1]);
                        for (int i : order) assertEquals(want[i], print(both.at(cells.get(i)[0], cells.get(i)[1])), "cell " + i);
                        return null;
                    }));
                }
                for (Future<Void> j : jobs) j.get(3, TimeUnit.MINUTES);
                int[] c = cells.get(0);
                assertSame(both.at(c[0], c[1]), both.at(c[0], c[1]), "planned twice");
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void backgroundPlansByItselfAndDroppedCellsStillCome() throws Exception {
        RiverScan.Source src = RiverScan.Source.shared(SEED);
        List<int[]> cells = cells(8);
        CaveRivers r = new CaveRivers(src);
        for (int[] c : cells) r.ahead(c[0], c[1]);
        long end = System.nanoTime() + TimeUnit.MINUTES.toNanos(3);
        while (r.planned() < cells.size() && System.nanoTime() < end) Thread.sleep(20);
        assertEquals(cells.size(), r.planned(), "the background did not plan them");
        // The server stops with cells still in the queue: asking for them later works.
        CaveRivers q = new CaveRivers(src);
        for (int[] c : cells) q.ahead(c[0], c[1]);
        CaveRivers.stop();
        for (int[] c : cells) assertEquals(print(r.at(c[0], c[1])), print(q.at(c[0], c[1])));
    }

    @Test
    void aFailedPlanIsTriedAgain() throws Exception {
        RiverScan.Source src = RiverScan.Source.shared(SEED);
        boolean[] broken = {true};
        RegionSource flaky = new RegionSource() {
            @Override public RegionMaps region(int rx, int rz) {
                if (broken[0]) throw new IllegalStateException("no region");
                return src.region(rx, rz);
            }
            @Override public long seed() { return src.seed(); }
            @Override public GenSettings settings() { return src.settings(); }
            @Override public WorldNoise noise() { return src.noise(); }
        };
        int[] c = cells(1).get(0);
        CaveRivers r = new CaveRivers(flaky);
        assertThrows(RuntimeException.class, () -> r.at(c[0], c[1]));
        assertEquals(0, r.cells());
        broken[0] = false;
        assertEquals(print(new CaveRivers(src).at(c[0], c[1])), print(r.at(c[0], c[1])));
    }

    /** The background fails at a cell while a chunk waits for it: the chunk plans it itself and gets its river. */
    @Test
    void aChunkThatWaitedForAFailedPlanPlansItself() throws Exception {
        RiverScan.Source src = RiverScan.Source.shared(SEED);
        CountDownLatch begun = new CountDownLatch(1), go = new CountDownLatch(1);
        RegionSource flaky = new RegionSource() {
            @Override public RegionMaps region(int rx, int rz) {
                if (Thread.currentThread().getName().startsWith("earth_terrain-cave-rivers")) {
                    begun.countDown();
                    try { go.await(); } catch (InterruptedException e) { throw new IllegalStateException(e); }
                    throw new IllegalStateException("no region");
                }
                return src.region(rx, rz);
            }
            @Override public long seed() { return src.seed(); }
            @Override public GenSettings settings() { return src.settings(); }
            @Override public WorldNoise noise() { return src.noise(); }
        };
        int[] c = cells(1).get(0);
        CaveRivers r = new CaveRivers(flaky);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            r.ahead(c[0], c[1]);
            assertTrue(begun.await(1, TimeUnit.MINUTES), "the background did not begin");
            List<Future<CaveRiver>> chunks = List.of(pool.submit(() -> r.at(c[0], c[1])), pool.submit(() -> r.at(c[0], c[1])));
            Thread.sleep(200);
            assertFalse(chunks.get(0).isDone() || chunks.get(1).isDone(), "did not wait");
            go.countDown();
            long want = print(new CaveRivers(src).at(c[0], c[1]));
            for (Future<CaveRiver> f : chunks) assertEquals(want, print(f.get(2, TimeUnit.MINUTES)));
        } finally {
            go.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    void oldCellsGo() {
        CaveRivers r = new CaveRivers(RiverScan.Source.shared(SEED));
        for (int i = 0; i < CaveRivers.MOST_CELLS + 60; i++) r.remember(i, 0);
        assertEquals(CaveRivers.MOST_CELLS, r.cells());
    }
}
