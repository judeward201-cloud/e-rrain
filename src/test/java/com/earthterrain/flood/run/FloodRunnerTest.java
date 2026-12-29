package com.earthterrain.flood.run;

import static org.junit.jupiter.api.Assertions.*;

import com.earthterrain.flood.core.Flood;
import com.earthterrain.flood.core.FloodShot;
import com.earthterrain.flood.core.FloodSource;
import com.earthterrain.flood.write.FloodWater;
import com.earthterrain.gen.chunk.RiverScan;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The flood on its own thread (G3.1.2.1): hand-over to the server thread, saving, ground that comes later, a clean end. */
class FloodRunnerTest {
    private static final FloodLand.Ready AT_ONCE = (a, b, c, d) -> CompletableFuture.completedFuture(null);
    @TempDir Path dir;
    private final List<String> problems = Collections.synchronizedList(new ArrayList<>());
    private final List<FloodRunner> open = new ArrayList<>();

    /** A closed basin of 2 x 2 tiles with a river along x = 200 to 211 (blocks), 4 deep. */
    private static FloodLand.Tile basin(int tx, int tz) {
        int n = FloodLand.N;
        FloodLand.Tile t = new FloodLand.Tile(new float[n * n], new byte[n * n], new float[n * n]);
        for (int k = 0; k < n * n; k++) {
            int x = tx * n + k % n, z = tz * n + k / n;
            t.height()[k] = x < 0 || z < 0 || x >= 2 * n || z >= 2 * n ? 120 : 64 + (x + z) * 0.01f;
            if (x < 100 || x >= 106) continue;
            t.kind()[k] = FloodLand.RIVER;
            t.depth()[k] = 4;
        }
        return t;
    }

    private FloodRunner runner(FloodLand.Maker maker) {
        FloodRunner r = new FloodRunner(dir.resolve("floods").resolve("test.dat"), new FloodLand(maker, AT_ONCE), (what, e) -> problems.add(what + " " + e));
        open.add(r);
        return r;
    }

    private static void until(BooleanSupplier what) throws InterruptedException {
        long end = System.nanoTime() + 20_000_000_000L;
        while (!what.getAsBoolean()) {
            assertTrue(System.nanoTime() < end, "it never came");
            Thread.sleep(1);
        }
    }

    private static void step(FloodRunner r, int n) throws InterruptedException {
        for (int i = 0; i < n; i++) {
            for (int t = 0; t < FloodRunner.EVERY; t++) r.tick();
            until(r::idle);
        }
    }

    private static CompletableFuture<FloodSource> source() {
        return CompletableFuture.completedFuture(new FloodSource(new int[] {40, 41}, new int[] {40, 40}, 4000));
    }

    private static double volume(FloodShot s) {
        double v = 0;
        for (int z = 0; z < 256; z += 2) for (int x = 0; x < 256; x += 2) v += 4 * s.depth(x, z);
        return v;
    }

    @AfterEach
    void noThreadIsLeft() throws InterruptedException {
        open.forEach(FloodRunner::close);
        until(() -> Thread.getAllStackTraces().keySet().stream().noneMatch(t -> t.getName().startsWith("E-rrain flood")));
    }

    @Test
    void everyShotIsWhole() throws Exception {
        FloodRunner r = runner(FloodRunnerTest::basin);
        r.start(source());
        step(r, 1);
        until(() -> r.land().waiting() == 0);
        step(r, 12);
        r.endSources();
        step(r, 1);
        double all = volume(r.shot());
        assertTrue(all > 50, "water: " + all);
        AtomicBoolean stop = new AtomicBoolean();
        List<Double> seen = Collections.synchronizedList(new ArrayList<>());
        Thread reader = new Thread(() -> {
            while (!stop.get()) seen.add(volume(r.shot()));
        });
        FloodShot first = r.shot();
        reader.start();
        step(r, 20); // fewer than 40 in all: nothing dries yet
        until(() -> seen.size() > 30);
        stop.set(true);
        reader.join();
        assertNotSame(first, r.shot());
        for (double v : seen) assertEquals(all, v, 1e-6, "a shot of a step half done");
        assertEquals(all, r.info().volume(), 1e-6);
    }

    @Test
    void goesOnAfterARestart() throws Exception {
        FloodRunner a = runner(FloodRunnerTest::basin);
        a.start(source());
        // The ground comes from a thread of the lowest priority: on a busy PC long after 60 steps.
        until(() -> a.info().volume() > 0 || stepped(a));
        until(a::idle);
        step(a, 60);
        assertFalse(a.over());
        double before = a.info().volume();
        assertTrue(before > 0);
        FloodShot last = a.shot();
        a.close();
        Path file = dir.resolve("floods/test.dat");
        try (var files = Files.list(file.getParent())) {
            assertEquals(List.of(file), files.toList(), "no half-written file left");
        }
        FloodRunner b = runner(FloodRunnerTest::basin);
        FloodWater w = b.water();
        until(w::refresh);
        assertFalse(b.over());
        assertEquals(before, b.info().volume(), 1e-9);
        for (int z = 0; z < 256; z += 3) for (int x = 0; x < 256; x += 3) assertEquals(last.depth(x, z), w.depth(x, z));
        assertEquals(1, b.info().sources());
        step(b, 5);
        assertTrue(b.info().volume() > before, "the source still runs");
        b.clear();
        until(b::over);
        assertTrue(w.over());
        b.close();
        assertFalse(Files.exists(file), "nothing left to go on with");
        assertEquals(List.of(), problems);
    }

    @Test
    void aDamagedFileEndsTheFlood() throws Exception {
        Path file = dir.resolve("floods/test.dat");
        Files.createDirectories(file.getParent());
        Files.write(file, new byte[] {1, 2, 3, 4, 5});
        FloodRunner r = runner(FloodRunnerTest::basin);
        FloodWater w = r.water();
        until(() -> w.refresh() && r.over());
        assertEquals(0, w.depth(80, 80));
        assertEquals(1, problems.size());
        assertFalse(Files.exists(file));
        assertTrue(Files.exists(dir.resolve("floods/test.dat.broken")));
    }

    @Test
    void groundThatIsNotThereYetIsAWall() throws Exception {
        CountDownLatch go = new CountDownLatch(1);
        FloodRunner r = runner((tx, tz) -> {
            if (tx != 0 || tz != 0) {
                try {
                    go.await();
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
            }
            return basin(tx, tz);
        });
        CompletableFuture<FloodSource> late = new CompletableFuture<>();
        r.start(late);
        step(r, 3);
        assertFalse(r.over(), "it waits for its source");
        late.complete(source().join());
        until(() -> r.info().sources() == 1);
        for (int i = 0; i < 400 && r.info().waiting() == 0; i++) step(r, 1);
        step(r, 100);
        assertEquals(1, r.info().tiles());
        assertTrue(r.info().waiting() > 0);
        go.countDown();
        until(() -> r.info().tiles() > 1 || stepped(r));
    }

    @Test
    void groundThatFailsIsLoggedOnce() throws Exception {
        FloodRunner r = runner((tx, tz) -> {
            if (tx == 1) throw new IllegalStateException("broken map");
            return basin(tx, tz);
        });
        r.start(source());
        until(() -> r.info().tiles() > 0 || stepped(r));
        until(() -> !problems.isEmpty() || stepped(r));
        step(r, 40);
        assertEquals(1, problems.stream().filter(p -> p.contains("blocks from 128 0 to 255 127")).count(), problems.toString());
        assertTrue(problems.stream().distinct().count() == problems.size() && problems.get(0).contains("broken map"), problems.toString());
    }

    private static boolean stepped(FloodRunner r) {
        for (int t = 0; t < FloodRunner.EVERY; t++) r.tick();
        return false;
    }

    @Test
    void aSourceFoundAfterTheEndComesTooLate() throws Exception {
        FloodRunner r = runner(FloodRunnerTest::basin);
        CompletableFuture<FloodSource> late = new CompletableFuture<>();
        r.start(late);
        r.clear();
        late.complete(source().join());
        until(r::over);
        assertEquals(0, r.info().sources());
        r.start(CompletableFuture.failedFuture(new IllegalStateException("no ground")));
        until(r::over);
    }

    @Test
    void findsTheNearestRiverAndItsMiddle() {
        FloodLand land = new FloodLand(FloodRunnerTest::basin, AT_ONCE);
        try {
            for (int x : new int[] {-300, 20, 190, 204, 400}) {
                FloodLand.River v = land.nearestRiver(x, 77).join();
                assertEquals(206, v.x(), 2, "from " + x);
                assertEquals(77, v.z(), 3);
                assertEquals(4, v.depth(), 1e-6);
                assertEquals(12, v.width(), 1.5);
                assertEquals(2 * v.carries(), v.source(2, 1e5).most(), 1e-9);
                assertEquals(50, v.source(1000, 50).most());
            }
            assertNull(land.nearestRiver(5000, 0).join());
        } finally {
            land.close();
        }
    }

    /** The mod's own ground: a river in the valley the checker looks at, and its ground is the one the picture tool draws. */
    @Test
    @Tag("slow")
    void findsARealRiver() throws Exception {
        RiverScan.Source regions = RiverScan.Source.shared(42);
        FloodLand land = FloodLand.of(regions, AT_ONCE);
        try {
            FloodLand.River v = land.nearestRiver(2560, 10240).get(10, TimeUnit.MINUTES);
            assertNotNull(v);
            assertTrue(v.carries() > 1 && v.width() > 2, v.toString());
            Flood f = new Flood(land);
            f.add(v.source(5, 8000));
            long end = System.nanoTime() + 120_000_000_000L;
            while (f.sim.tileCount() < 2 && System.nanoTime() < end) {
                f.advance();
                Thread.sleep(2);
            }
            assertTrue(f.sim.tileCount() >= 2);
        } finally {
            land.close();
        }
    }
}
