package com.earthterrain.flood.run;

import com.earthterrain.flood.core.Flood;
import com.earthterrain.flood.core.FloodShot;
import com.earthterrain.flood.core.FloodSource;
import com.earthterrain.flood.watch.FloodRate;
import com.earthterrain.flood.watch.Sky;
import com.earthterrain.flood.write.FloodWater;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;

/**
 * Runs the {@link Flood} of one dimension on a thread of its own and keeps it in one file. Only that thread touches the flood; it leaves a
 * finished picture of the water ({@link FloodShot}) after every step, which is all the server thread reads. The server thread never waits,
 * except in {@link #close}. The {@link RiverWatch}, when the setting asks for one, runs on the same thread and is saved in the same file.
 * Plain Java, no Minecraft.
 */
public final class FloodRunner {
    /** Ticks between two steps of {@link Flood#STEP}. */
    static final int EVERY = 5;
    /** Steps that may wait: a flood too large for the thread runs slower than the game instead of queueing up. */
    private static final int BEHIND = 4;
    /** Threads that help with the tiles of a large flood: a quarter of the processor's, at most this many. */
    private static final int HELPERS = Math.min(3, Runtime.getRuntime().availableProcessors() / 4);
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
    /** Its threads end when a flood has not needed them for some seconds. */
    private final ThreadPoolExecutor helpers;
    /** Steps handed in and not done, and orders (a new source) still on their way. */
    private final AtomicInteger steps = new AtomicInteger(), orders = new AtomicInteger();
    private volatile FloodShot shot;
    private volatile Info info = new Info(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, false, 0);
    private volatile boolean over, closed;
    /** Null: this dimension can't watch its rivers. */
    private final RiverWatch.Finder finder;
    private final int mapCell;
    /** The rivers are watched; the watch ended after an error. */
    private volatile boolean watching, watchFailed;
    private volatile List<RiverWatch.Status> rivers = List.of();
    private volatile double watchMillis, watchWorst;
    private final Queue<RiverWatch.Warning> warnings = new ConcurrentLinkedQueue<>();
    /** Counts the orders to stop: a source asked for before the last one comes too late. */
    private volatile int stops;
    private int ticks, skipped; // server thread

    // Worker thread only.
    private Flood flood;
    private double millis, worst, cuts;
    private RiverWatch watch;

    /**
     * @param file where the flood is kept; one that is there goes on
     * @param log  what went wrong, with the error (or null)
     */
    public FloodRunner(Path file, FloodLand land, BiConsumer<String, Throwable> log) {
        this(file, land, null, 32, log);
    }

    /** @param finder finds the rivers to watch, or null; @param mapCell blocks along a cell of the maps it reads */
    public FloodRunner(Path file, FloodLand land, RiverWatch.Finder finder, int mapCell, BiConsumer<String, Throwable> log) {
        this.finder = finder;
        this.mapCell = mapCell;
        this.file = file;
        this.land = land;
        this.log = log;
        land.log(log);
        worker = Executors.newSingleThreadExecutor(r -> thread(r, "E-rrain flood"));
        helpers = new ThreadPoolExecutor(Math.max(1, HELPERS), Math.max(1, HELPERS), 10, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), r -> thread(r, "E-rrain flood helper"));
        helpers.allowCoreThreadTimeOut(true);
        submit(this::load);
    }

    /** Not below the threads that make chunks: with a busy processor the flood would then stand still now and then (0.3 s measured). The server thread stands above both. */
    private static Thread thread(Runnable r, String name) {
        Thread t = new Thread(r, name);
        t.setDaemon(true);
        t.setPriority(Thread.NORM_PRIORITY);
        return t;
    }

    private Flood helped(Flood f) {
        f.sim.setHelpers(helpers, HELPERS);
        return f;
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
        flood = helped(new Flood(land));
        if (Files.exists(file)) {
            try {
                flood = helped(Flood.read(Files.readAllBytes(file), land));
            } catch (IOException e) {
                log.accept("Could not read the saved flood, so it ends and its water goes away. The file is kept as " + broken().getFileName(), e);
                try {
                    Files.move(file, broken(), StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException e2) {
                    log.accept("Could not rename " + file, e2);
                }
            }
        }
        byte[] saved = flood.watch;
        flood.watch = new byte[0];
        if (finder == null || saved.length == 0) flood.endLed();
        else {
            try {
                watch = RiverWatch.read(saved, finder, mapCell, land::nearestRiver, warnings::add);
                rivers = watch.status();
                watching = true;
            } catch (IOException e) {
                log.accept("Could not read which rivers were watched; they are looked for again", e);
                flood.endLed();
            }
        }
        publish();
    }

    private Path broken() {
        return file.resolveSibling(file.getFileName() + ".broken");
    }

    private void fail(String what, Throwable t) {
        log.accept(what, t);
        flood = helped(new Flood(land));
        if (watch != null) watch.quiet();
        publish();
    }

    /** Hands the state of the flood to the other threads. */
    private void publish() {
        info = new Info(flood.sim.tileCount(), flood.sim.awakeTiles(), land.waiting(), flood.sim.added() - flood.sim.removed(), flood.inflow(), flood.sim.removed(),
                flood.sources(), millis, worst, cuts, flood.sim.full(), 0);
        over = flood.over() && orders.get() == 0;
        // Last: whoever sees the new water also finds numbers as new.
        shot = flood.sim.shot(shot);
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
        if (++ticks % EVERY != 0 || over()) return;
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
            if (watch != null) watch.quiet();
            publish();
        });
    }

    /** All water goes away at once. */
    public void clear() {
        stops++;
        submit(() -> {
            flood = helped(new Flood(land));
            if (watch != null) watch.quiet();
            publish();
        });
    }

    // ---- the flood watch: called on the server thread, done on the flood's ----

    /** Work with the watch. An error in it ends the watch, not the flood. */
    private void watch(Runnable work) {
        submit(() -> {
            if (watch == null) return;
            long t0 = System.nanoTime();
            try {
                work.run();
                rivers = watch.status();
            } catch (RuntimeException e) {
                log.accept("The flood watch stops after an error; no more floods start by themselves", e);
                watchFailed = true;
                dropWatch();
            }
            double ms = (System.nanoTime() - t0) / 1e6;
            watchMillis = ms;
            watchWorst = Math.max(watchWorst, ms);
            publish();
        });
    }

    private void dropWatch() {
        watch = null;
        watching = false;
        rivers = List.of();
        warnings.clear();
        flood.endLed();
    }

    /** Watches the rivers from now on, or no longer: then the floods the watch started get no more water and run off. */
    public void setWatching(boolean on) {
        if (on == watching || on && (watchFailed || finder == null)) return;
        watching = on;
        submit(() -> {
            if (!on) {
                if (watch != null) dropWatch();
                publish();
            } else if (watch == null) {
                watch = new RiverWatch(finder, mapCell, land::nearestRiver, warnings::add);
            }
        });
    }

    public boolean watching() {
        return watching;
    }

    /** See {@link RiverWatch#follow}. */
    public void follow(int[] players, double day) {
        watch(() -> watch.follow(players, day));
    }

    /** See {@link RiverWatch#hour}. */
    public void hour(Sky sky, double hours, double day, FloodRate rate, int[] players) {
        watch(() -> watch.hour(flood, sky, hours, day, rate, players));
    }

    /** See {@link RiverWatch#rain}. */
    public void rain(double mm, double day, FloodRate rate, int[] players) {
        watch(() -> watch.rain(flood, mm, day, rate, players));
    }

    /** The rivers watched, as of the last hour. */
    public List<RiverWatch.Status> rivers() {
        return rivers;
    }

    /** A river that is about to flood and that nobody was told of yet, or null. */
    public RiverWatch.Warning nextWarning() {
        return warnings.poll();
    }

    /** What the watch's last work and its longest took, ms on the flood's thread. */
    public double[] watchCost() {
        return new double[] {watchMillis, watchWorst};
    }

    /** No flood and no watch: the runner may end. */
    public boolean done() {
        return over() && !watching && !watchFailed;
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

    /** Writes the flood and the watch to their file, or deletes it when there is neither. */
    public void save() {
        submit(() -> {
            try {
                if (over && watch == null) Files.deleteIfExists(file);
                else {
                    flood.watch = watch == null ? new byte[0] : watch.write();
                    write(flood.write());
                }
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
        helpers.shutdownNow();
        land.close();
    }

    /** The water for the block writer. */
    public FloodWater water() {
        return water;
    }

    private final FloodWater water = new FloodWater() {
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
