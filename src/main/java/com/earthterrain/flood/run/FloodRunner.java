package com.earthterrain.flood.run;

import com.earthterrain.flood.core.Flood;
import com.earthterrain.flood.core.FloodShot;
import com.earthterrain.flood.core.FloodSource;
import com.earthterrain.flood.write.FloodWater;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;

/**
 * Runs the {@link Flood} of one dimension on a thread of its own and keeps it in one file. Only that thread touches the flood; it leaves a
 * finished picture of the water ({@link FloodShot}) after every step, which is all the server thread reads. The server thread never waits,
 * except in {@link #close}. Plain Java, no Minecraft.
 */
public final class FloodRunner {
    /** Ticks between two steps of {@link Flood#STEP}. */
    static final int EVERY = 5;
    /** Steps that may wait: a flood too large for the thread runs slower than the game instead of queueing up. */
    private static final int BEHIND = 2;
    private static final int CLOSE_SECONDS = 10;

    /**
     * How the flood is doing. {@code volume} and {@code ranOff} (into the sea, dried up or lost at a limit) in blocks³, {@code inflow} in blocks³ a second; {@code millis}: what a step of a quarter second costs
     * lately and at worst; {@code full}: a limit holds it back.
     */
    public record Info(int tiles, int moving, int waiting, double volume, double inflow, double ranOff, int sources, double millis, double worst,
                       double steps, boolean full, int skipped) {}

    private final Path file;
    private final FloodLand land;
    private final BiConsumer<String, Throwable> log;
    private final ExecutorService worker;
    /** Steps handed in and not done, and orders (a new source) still on their way. */
    private final AtomicInteger steps = new AtomicInteger(), orders = new AtomicInteger();
    private volatile FloodShot shot;
    private volatile Info info = new Info(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, false, 0);
    private volatile boolean over, closed;
    /** Counts the orders to stop: a source asked for before the last one comes too late. */
    private volatile int stops;
    private int ticks, skipped; // server thread

    // Worker thread only.
    private Flood flood;
    private double millis, worst, cuts;

    /**
     * @param file where the flood is kept; one that is there goes on
     * @param log  what went wrong, with the error (or null)
     */
    public FloodRunner(Path file, FloodLand land, BiConsumer<String, Throwable> log) {
        this.file = file;
        this.land = land;
        this.log = log;
        land.log(log);
        worker = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "E-rrain flood");
            t.setDaemon(true);
            t.setPriority(Thread.NORM_PRIORITY - 1);
            return t;
        });
        submit(this::load);
    }

    private void submit(Runnable work) {
        try {
            worker.execute(() -> {
                try {
                    work.run();
                } catch (Throwable t) {
                    fail("The flood ends after an error; its water goes away", t);
                }
            });
        } catch (RejectedExecutionException e) {
            // Closed: the flood is saved already.
        }
    }

    private void load() {
        flood = new Flood(land);
        if (Files.exists(file)) {
            try {
                flood = Flood.read(Files.readAllBytes(file), land);
            } catch (IOException e) {
                log.accept("Could not read the saved flood, so it ends and its water goes away. The file is kept as " + broken().getFileName(), e);
                try {
                    Files.move(file, broken(), StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException e2) {
                    log.accept("Could not rename " + file, e2);
                }
            }
        }
        publish();
    }

    private Path broken() {
        return file.resolveSibling(file.getFileName() + ".broken");
    }

    private void fail(String what, Throwable t) {
        log.accept(what, t);
        flood = new Flood(land);
        publish();
    }

    /** Hands the state of the flood to the other threads. */
    private void publish() {
        FloodShot before = shot;
        shot = flood.sim.shot(before);
        info = new Info(flood.sim.tileCount(), flood.sim.awakeTiles(), land.waiting(), flood.sim.added() - flood.sim.removed(), flood.inflow(), flood.sim.removed(),
                flood.sources(), millis, worst, cuts, flood.sim.full(), 0);
        over = flood.over() && orders.get() == 0;
    }

    private void step() {
        long t0 = System.nanoTime();
        int n = flood.advance();
        publish();
        double ms = (System.nanoTime() - t0) / 1e6;
        millis += (ms - millis) * (millis == 0 ? 1 : 0.05);
        cuts += (n - cuts) * (cuts == 0 ? 1 : 0.05);
        worst = Math.max(worst * 0.995, ms);
    }

    // ---- server thread ----

    /** Once per tick while the game runs (not while it is paused or frozen). */
    public void tick() {
        if (++ticks % EVERY != 0) return;
        if (steps.get() >= BEHIND) {
            skipped++;
            return;
        }
        steps.incrementAndGet();
        submit(() -> {
            try {
                step();
            } finally {
                steps.decrementAndGet();
            }
        });
    }

    /** Adds a source as soon as it is known; until then the flood does not count as over. Null or a failure: nothing happens. */
    public void start(CompletableFuture<FloodSource> source) {
        orders.incrementAndGet();
        over = false;
        int asked = stops;
        source.whenComplete((s, e) -> submit(() -> {
            if (s != null && asked == stops) {
                flood.add(s);
                over = false;
            }
            orders.decrementAndGet();
            publish();
        }));
    }

    /** No more water comes in. */
    public void endSources() {
        stops++;
        submit(() -> {
            flood.endSources();
            publish();
        });
    }

    /** All water goes away at once. */
    public void clear() {
        stops++;
        submit(() -> {
            flood = new Flood(land);
            publish();
        });
    }

    /** For tests: whether every step handed in is done. */
    boolean idle() {
        return steps.get() == 0;
    }

    public FloodLand land() {
        return land;
    }

    public Info info() {
        Info i = info;
        return new Info(i.tiles, i.moving, i.waiting, i.volume, i.inflow, i.ranOff, i.sources, i.millis, i.worst, i.steps, i.full, skipped);
    }

    /** The water after the last step; null until a saved flood is read. */
    FloodShot shot() {
        return shot;
    }

    /** Nothing comes in, nothing is ordered, and all water is gone. */
    public boolean over() {
        return over && orders.get() == 0;
    }

    /** Writes the flood to its file, or deletes the file when it is over. */
    public void save() {
        submit(() -> {
            try {
                if (over) Files.deleteIfExists(file);
                else write(flood.write());
            } catch (IOException e) {
                log.accept("Could not save the flood", e);
            }
        });
    }

    private void write(byte[] bytes) throws IOException {
        Files.createDirectories(file.getParent());
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.write(tmp, bytes);
        if (closed) return; // given up waiting for us: the world may be open again elsewhere
        try {
            Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /** Saves, ends both threads and waits for them, so that nothing writes to the world folder any more. */
    public void close() {
        save();
        worker.shutdown();
        try {
            if (!worker.awaitTermination(CLOSE_SECONDS, TimeUnit.SECONDS)) {
                closed = true;
                worker.shutdownNow();
                log.accept("The flood was not saved in " + CLOSE_SECONDS + " seconds; the one saved before stays", null);
            }
        } catch (InterruptedException e) {
            closed = true;
            worker.shutdownNow();
            Thread.currentThread().interrupt();
        }
        land.close();
    }

    /** The water for the block writer. */
    public FloodWater water() {
        return new FloodWater() {
            private FloodShot now = FloodShot.EMPTY;

            @Override
            public boolean refresh() {
                FloodShot s = shot;
                if (s != null) now = s;
                return s != null;
            }

            @Override
            public double depth(int x, int z) {
                return now.depth(x, z);
            }

            @Override
            public double ground(int x, int z) {
                return now.ground(x, z);
            }

            @Override
            public boolean reaches(int chunkX, int chunkZ) {
                return now.wetPart(chunkX, chunkZ); // a part is 8 cells of 2 blocks
            }

            @Override
            public boolean over() {
                return FloodRunner.this.over();
            }
        };
    }
}
