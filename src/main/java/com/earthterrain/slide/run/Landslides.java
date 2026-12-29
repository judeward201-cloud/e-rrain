package com.earthterrain.slide.run;

import com.earthterrain.EarthTerrain;
import com.earthterrain.flood.watch.Sky;
import com.earthterrain.gen.chunk.ColumnSampler;
import com.earthterrain.gen.chunk.TerrainChunkGenerator;
import com.earthterrain.gen.region.RegionManager;
import com.earthterrain.quake.core.Quake;
import com.earthterrain.slide.SlideConfig;
import com.earthterrain.slide.SlideRate;
import com.earthterrain.slide.core.MudRun;
import com.earthterrain.slide.core.SlidePlan;
import com.earthterrain.slide.core.Slides;
import com.earthterrain.weather.WeatherManager;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * The landslides of the running game (G4.3.4), in the overworld: once an hour of the game it looks at the water in the ground round the players, and
 * slopes that no longer hold come down ({@link SlideJob}). Working out runs on threads of its own; the server thread only changes blocks, under
 * a budget. With the setting NEVER nothing runs. Server thread.
 */
public final class Landslides {
    /** Block changes a tick for all slides, and the most time they may take (ns). */
    private static final int BUDGET = 1500;
    private static final long MOST_NANOS = 4_000_000;
    /** Slides on the way at a time: by themselves, and in a quake. */
    private static final int MOST = 2, MOST_QUAKE = 4;
    /** Ticks of signs before a slide by itself, and after a quake. */
    static final int SIGNS = 1200, SIGNS_QUAKE = 60;
    private static final int VERSION = 1;

    private static Landslides running;

    private final ServerLevel level;
    private final RegionManager land;
    private final Path file;
    /** Touched on the {@link #worker} only. */
    private final SlideWatch watch;
    private final ExecutorService worker = thread("E-rrain landslides"), planner = thread("E-rrain landslide run");
    final List<SlideJob> jobs = new ArrayList<>();
    private double day = Double.NaN;
    private volatile boolean broken;
    /** Milliseconds of server time a tick lately and at worst. */
    private double millis, worst;

    private Landslides(ServerLevel level) {
        this.level = level;
        land = ((TerrainChunkGenerator) level.getChunkSource().getGenerator()).manager();
        file = file(level);
        watch = new SlideWatch(land);
        if (Files.exists(file)) read();
    }

    private static ExecutorService thread(String name) {
        return Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, name);
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            return t;
        });
    }

    public static void register(IEventBus game) {
        game.addListener((LevelEvent.Load e) -> {
            if (e.getLevel() instanceof ServerLevel l && possible(l) && Files.exists(file(l))) of(l);
        });
        game.addListener((LevelEvent.Save e) -> {
            if (running != null && e.getLevel() == running.level) running.save();
        });
        game.addListener((LevelEvent.Unload e) -> {
            if (running != null && e.getLevel() == running.level) end();
        });
        game.addListener((ServerStoppedEvent e) -> {
            if (running != null) end();
        });
        game.addListener((ServerTickEvent.Post e) -> {
            ServerLevel l = e.getServer().overworld();
            if (e.getServer().getTickCount() % 20 == 7 && SlideConfig.howOften() != SlideRate.NEVER && possible(l)) of(l).look();
            if (running != null && running.level.tickRateManager().runsNormally()) running.tick();
        });
    }

    /** Whether slides can happen in this dimension. */
    public static boolean possible(ServerLevel level) {
        return level.dimension() == Level.OVERWORLD && level.getChunkSource().getGenerator() instanceof TerrainChunkGenerator;
    }

    private static Path file(ServerLevel level) {
        return level.getServer().getWorldPath(LevelResource.ROOT).resolve(EarthTerrain.MODID).resolve("landslides.dat");
    }

    /** The one of this level, started if need be. */
    private static Landslides of(ServerLevel level) {
        if (running != null && running.level != level) end();
        if (running == null) running = new Landslides(level);
        return running;
    }

    // ---- what sets them off ----

    /** Once an hour of the game (50 s): the weather goes into the ground, and slopes that held until now may give way. */
    private void look() {
        WeatherManager w = WeatherManager.get();
        if (w == null || w.stepping() || WeatherManager.frozen(level) || !level.tickRateManager().runsNormally()) return;
        double now = w.day(level);
        if (now - day < 1 / 24.0 && now >= day) return;
        List<GroundWater.Sample> samples = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        Sky.Reading r = new Sky.Reading();
        List<int[]> players = new ArrayList<>();
        for (ServerPlayer p : level.players()) {
            if (!ready(p.getBlockX(), p.getBlockZ(), SlideWatch.RADIUS)) continue;
            players.add(new int[] {p.getBlockX(), p.getBlockZ()});
            for (int[] at : GroundWater.around(p.getBlockX(), p.getBlockZ(), SlideWatch.RADIUS)) {
                if (!seen.add((long) at[0] << 32 | at[1] & 0xffffffffL)) continue;
                w.withBackground(p.getX(), p.getZ(), g -> {
                    if (g != null && g.cellAt(at[0], at[1]) >= 0) {
                        Sky.of(g).read(at[0], at[1], r);
                        samples.add(new GroundWater.Sample(at[0], at[1], r.rain, r.snow, r.temp));
                    }
                    return null;
                });
            }
        }
        day = now;
        if (samples.isEmpty()) return;
        SlideRate rate = SlideConfig.howOften();
        work("the water in the ground", () -> {
            watch.water.advance(samples, now);
            for (int[] p : players) {
                List<Slides.Slide> all = watch.byWater(p[0], p[1], rate);
                if (!all.isEmpty()) offer(all.get(0), SIGNS, MOST);
            }
        });
    }

    /** Whether the maps round a place are in memory; asks for them if not. */
    private boolean ready(int x, int z, int radius) {
        if (land.areaReady(x - radius, z - radius, x + radius, z + radius, 64)) return true;
        land.requestArea(x - radius, z - radius, x + radius, z + radius, 64);
        return false;
    }

    /**
     * For earthquakes: slopes round every player that this quake shakes loose come down a few seconds later, the two largest for each. Call it
     * when the shaking arrives. Does nothing with the setting NEVER.
     */
    public static void quake(ServerLevel level, Quake quake) {
        SlideRate rate = SlideConfig.howOften();
        if (rate == SlideRate.NEVER || !possible(level)) return;
        Landslides l = of(level);
        for (ServerPlayer p : level.players()) {
            int x = p.getBlockX(), z = p.getBlockZ();
            if (!l.ready(x, z, SlideWatch.RADIUS)) continue;
            l.work("a quake's landslides", () -> {
                List<Slides.Slide> all = l.watch.byQuake(x, z, rate, quake);
                for (Slides.Slide s : all.subList(0, Math.min(2, all.size()))) l.offer(s, SIGNS_QUAKE, MOST_QUAKE);
            });
        }
    }

    /**
     * Lets the slope nearest to a place come down, whatever the setting says, if there is one within 400 blocks that enough rain could bring down.
     * The answer comes on the server thread: the slide, or null.
     */
    public static CompletableFuture<Slides.Slide> start(ServerLevel level, int x, int z, int signTicks) {
        if (!possible(level)) throw new IllegalStateException("not the mod's own ground");
        Landslides l = of(level);
        CompletableFuture<Slides.Slide> out = new CompletableFuture<>();
        int radius = 400;
        l.land.requestArea(x - radius, z - radius, x + radius, z + radius, 64).thenRunAsync(() -> {
            Slides.Slide s = l.watch.nearest(x, z, radius, Double.NaN);
            if (s != null) l.watch.slides.slid(s);
            level.getServer().execute(() -> {
                if (s != null) l.jobs.add(new SlideJob(l, s, signTicks));
                out.complete(s);
            });
        }, l.worker).exceptionally(e -> {
            level.getServer().execute(() -> out.completeExceptionally(e));
            return null;
        });
        return out;
    }

    /** Unstable ground round a place, worst first; the answer comes on the server thread. */
    public static CompletableFuture<List<SlideWatch.Spot>> spots(ServerLevel level, int x, int z, int radius) {
        Landslides l = of(level);
        return l.land.requestArea(x - radius, z - radius, x + radius, z + radius, 64)
                .thenApplyAsync(v -> l.watch.spots(x, z, radius, 0.3), l.worker).whenCompleteAsync((v, e) -> { }, level.getServer());
    }

    /** Test tool: so many mm of water into the ground round all players. False if no water is followed. */
    public static boolean rain(ServerLevel level, double mm) {
        SlideRate rate = SlideConfig.howOften();
        if (running == null || rate == SlideRate.NEVER || !possible(level)) return false;
        Landslides l = running;
        for (ServerPlayer p : level.players()) if (!l.ready(p.getBlockX(), p.getBlockZ(), SlideWatch.RADIUS)) return false;
        List<int[]> players = level.players().stream().map(p -> new int[] {p.getBlockX(), p.getBlockZ()}).toList();
        l.work("test rain", () -> {
            l.watch.water.pour(mm);
            for (int[] p : players) {
                List<Slides.Slide> all = l.watch.byWater(p[0], p[1], rate);
                if (!all.isEmpty()) l.offer(all.get(0), SIGNS, MOST);
            }
        });
        return true;
    }

    /** On the worker: a slope gives way, unless enough are on the way. Its ground cannot slide again. */
    private void offer(Slides.Slide s, int signs, int most) {
        // Counted on the server thread, so the slope is only noted as gone when the slide is taken.
        level.getServer().execute(() -> {
            if (running != this || jobs.stream().filter(j -> !j.waits()).count() >= most) return;
            jobs.add(new SlideJob(this, s, signs));
            work("a slide", () -> watch.slides.slid(s));
        });
    }

    private void work(String what, Runnable r) {
        if (worker.isShutdown()) return;
        worker.execute(() -> {
            try {
                r.run();
            } catch (Throwable t) {
                if (!worker.isShutdown()) EarthTerrain.LOGGER.error("Landslides: {} failed", what, t);
            }
        });
    }

    /** Works out where a slide runs, over the ground that was looked at in the world and, where nothing is loaded, the generator's. */
    CompletableFuture<SlidePlan> plan(Slides.Slide s, SlideScan scan) {
        return CompletableFuture.supplyAsync(() -> {
            MudRun.Land l = scan.land(new ColumnSampler(land));
            SlidePlan p = SlidePlan.of(s, l, SlideScan.SIDE / 2, 2);
            return p.atEdge ? SlidePlan.of(s, l, SlideScan.SIDE, 2) : p;
        }, planner);
    }

    // ---- ticks ----

    private void tick() {
        if (jobs.isEmpty()) return;
        long t0 = System.nanoTime();
        int left = BUDGET;
        for (SlideJob j : List.copyOf(jobs)) {
            try {
                left -= j.tick(level, left, t0 + MOST_NANOS);
            } catch (RuntimeException e) {
                EarthTerrain.LOGGER.error("Landslide at {} {} given up", (int) j.slide.x(), (int) j.slide.z(), e);
                jobs.remove(j);
                continue;
            }
            if (j.over()) jobs.remove(j);
        }
        double ms = (System.nanoTime() - t0) / 1e6;
        millis += (ms - millis) * 0.02;
        worst = Math.max(worst * 0.9995, ms);
    }

    /** What goes on, as text. */
    public static List<String> info(ServerLevel level) {
        List<String> out = new ArrayList<>();
        out.add("How often: " + SlideConfig.howOften() + ", damage to builds: " + SlideConfig.builds());
        if (running == null || running.level != level) return out;
        for (SlideJob j : running.jobs) out.add(j.toString());
        out.add(String.format("%.2f ms a tick on the server thread (worst %.1f)", running.millis, running.worst));
        return out;
    }

    // ---- saving ----

    /** Writes on the worker, so that saves and what they hold keep their order. */
    private void save() {
        if (broken) return;
        byte[] now;
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(b);
            out.writeInt(jobs.size());
            for (SlideJob j : jobs) j.write(out);
            now = b.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e); // memory only
        }
        work("saving", () -> {
            try {
                SlideFile.write(file, VERSION, watch, now);
            } catch (IOException e) {
                EarthTerrain.LOGGER.error("Landslides could not be saved to {}", file, e);
            }
        });
    }

    private void read() {
        try {
            SlideFile.read(file, VERSION, watch, in -> {
                int n = in.readInt();
                for (int i = 0; i < n; i++) jobs.add(SlideJob.read(this, in));
            });
        } catch (IOException | RuntimeException e) {
            jobs.clear();
            Path aside = file.resolveSibling("landslides.dat.bad");
            EarthTerrain.LOGGER.error("Landslides: {} can't be read and is kept as {}; slides that were on their way stay as they are", file, aside, e);
            try {
                Files.move(file, aside, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException f) {
                broken = true; // then don't write over it either
            }
        }
    }

    private static void end() {
        Landslides l = running;
        running = null;
        l.save();
        l.planner.shutdownNow();
        l.worker.shutdown();
        try {
            if (!l.worker.awaitTermination(20, TimeUnit.SECONDS)) EarthTerrain.LOGGER.error("Landslides: saving takes too long and was left");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    ServerLevel level() {
        return level;
    }
}
