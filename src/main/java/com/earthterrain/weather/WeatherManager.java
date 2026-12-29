package com.earthterrain.weather;

import com.earthterrain.EarthTerrain;
import com.earthterrain.gen.chunk.TerrainChunkGenerator;
import com.earthterrain.gen.region.RegionManager;
import com.earthterrain.weather.core.AtmosphereGrid;
import com.earthterrain.weather.core.RegionClimateSource;
import com.earthterrain.weather.core.SurfaceWeather;
import com.earthterrain.weather.core.WeatherGrids;
import com.earthterrain.weather.core.WeatherSave;
import com.earthterrain.weather.core.WeatherSettings;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Runs the live atmosphere for the overworld: steps it every 2 s of game time on a background thread, keeps a grid
 * around every player ({@link WeatherGrids}) and sends each player the weather at their position. The grids are only read on the server thread while no
 * step is running, so there are no data races.
 */
public final class WeatherManager {
    public static final int UPDATE_TICKS = 40;
    private static WeatherManager instance;

    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "E-rrain weather");
        t.setDaemon(true);
        t.setPriority(Thread.NORM_PRIORITY - 1);
        return t;
    });
    /** The forecasts have a thread of their own, so neither the server nor the weather waits for them. */
    private final ExecutorService forecastWorker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "E-rrain forecast");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });
    private final com.earthterrain.weather.core.Forecaster forecaster = new com.earthterrain.weather.core.Forecaster(forecastWorker);
    /** Counts the commands that changed the weather. */
    private int changes;
    private WeatherGrids grids;
    private Future<?> running;
    /** Added to the world day for /tc season set. */
    public double dayOffset;
    public long lastStepMicros;
    private boolean failed;
    /** The cloud map is bigger than the rest, so it goes out with every second update. */
    private static final int CLOUD_SYNC_EVERY = 2;
    /** Blocks around a player that the cloud map samples, with its blurred border. */
    private static final int CLOUD_REACH = 8192;
    /** Season colours (G2.2.2.2): every 5 syncs (10 s), 9 x 9 cells of 256 blocks around each player. */
    private static final int FOLIAGE_SYNC_EVERY = 5, FOLIAGE_HALF = 4;
    private final com.earthterrain.weather.core.Foliage.Field foliage = new com.earthterrain.weather.core.Foliage.Field();
    private int syncs;
    /** Copy of the last finished step for the ground effects (server thread only). */
    private SurfaceWeather.Snapshots surface;
    /** Regions the weather is waiting for (worker thread only). */
    private com.earthterrain.weather.core.RegionGate gate;
    /** World time the weather last waited for regions instead of moving (for /tc weather), 0 if never. */
    public volatile long waitingSince;

    /** earth_terrain/weather.dat in the world folder. */
    private final Path file;
    /** There is saved weather to read (worker thread only after start). */
    private boolean saved;

    private WeatherManager(Path file) {
        this.file = file;
        WeatherSave.Start s = WeatherSave.start(file);
        saved = s.saved();
        dayOffset = s.dayOffset();
        if (s.problem() != null) EarthTerrain.LOGGER.warn("Could not read the saved weather, starting fresh with the season {} days ahead of the world's day: {}",
                dayOffset, s.problem());
    }

    public static WeatherManager get() {
        return instance;
    }

    public static void start(Path file) {
        stop();
        instance = new WeatherManager(file);
    }

    public static void stop() {
        WeatherManager m = instance;
        instance = null;
        GameWeather.clear();
        if (m == null) return;
        m.forecaster.stop();
        m.forecastWorker.shutdown();
        m.save();
        m.worker.shutdown();
        try {
            // A step that still waits for regions must not hold up the server's shutdown for long.
            if (!m.worker.awaitTermination(5, TimeUnit.SECONDS)) m.worker.shutdownNow();
        } catch (InterruptedException e) {
            m.worker.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Writes the weather to the world folder. The worker first copies it in memory; until then this counts as a step
     * ({@link #stepping}), so no command changes the weather meanwhile. The server thread never waits for the disk.
     */
    public synchronized void save() {
        if (worker.isShutdown()) return;
        running = WeatherSave.submit(worker, () -> failed ? null : grids, file, dayOffset, e -> EarthTerrain.LOGGER.error("Could not save the weather", e));
    }

    private boolean started() {
        return grids != null && !grids.actives().isEmpty();
    }

    /** True once the weather runs somewhere. */
    public synchronized boolean running() {
        waitForStep();
        return started();
    }

    /** Asks the active grid at (x, z), or the nearest one while there is none yet; null before the first step. */
    public synchronized <T> T withGrid(double x, double z, java.util.function.Function<AtmosphereGrid, T> f) {
        waitForStep();
        return started() ? f.apply(grids.activeNear(x, z)) : null;
    }

    /** Same as {@link #withGrid} for the background grid. */
    public synchronized <T> T withBackground(double x, double z, java.util.function.Function<AtmosphereGrid, T> f) {
        waitForStep();
        return started() ? f.apply(grids.backgroundNear(x, z)) : null;
    }

    /** The weather at block (x, z) from the active grid there, else the background grid; null where none is simulated. */
    public synchronized com.earthterrain.weather.core.Instruments.Reading reading(double x, double y, double z) {
        waitForStep();
        AtmosphereGrid g = started() ? grids.at(x, z) : null;
        return g == null ? null : com.earthterrain.weather.core.Instruments.Reading.of(g, x, y, z);
    }

    /** Radar picture around (x, z) with view radius {@code radius}; null when not running. */
    public synchronized com.earthterrain.weather.core.Radar radar(double x, double z, int radius) {
        waitForStep();
        if (!started()) return null;
        return com.earthterrain.weather.core.Radar.sample(grids.view(x, z, radius), grids.backgroundNear(x, z),
                (int) Math.floor(x), (int) Math.floor(z), radius);
    }

    /** Sim day of the last finished step (0 before the first). */
    public synchronized double lastDay() {
        waitForStep();
        return started() ? grids.day() : 0;
    }

    /** Length of the simulated year, days. */
    public synchronized double yearDays() {
        waitForStep();
        return started() ? grids.actives().get(0).settings.yearDays() : WeatherConfig.yearDays();
    }

    /** "2 active + 1 background grids", for /tc weather. */
    public synchronized String gridCount() {
        waitForStep();
        return !started() ? "none" : grids.actives().size() + " active + " + grids.backgrounds().size() + " background"
                + (grids.stepEvery() > 1 ? ", stepped every " + grids.stepEvery() * UPDATE_TICKS / 20 + " s" : "");
    }

    /** True while a step runs on the worker; reading now would block the server thread until it ends. */
    public synchronized boolean stepping() {
        return running != null && !running.isDone();
    }

    private void waitForStep() {
        if (running == null) return;
        try {
            running.get();
        } catch (Exception e) {
            EarthTerrain.LOGGER.error("Weather step failed", e);
        }
    }

    /** Copy of the last finished step, or null before the first one. Server thread only; never waits. */
    public SurfaceWeather.Snapshots snapshot() {
        return surface;
    }

    /** Test tool (/tc weather storm): a deep low beside (x, z). Call only while no step runs. */
    public synchronized boolean storm(double x, double z) {
        boolean done = !stepping() && started() && grids.addStorm(x, z);
        if (done) changes++;
        return done;
    }

    /**
     * The forecast for (x, y, z) as text, {@link com.earthterrain.weather.core.Forecast#LINES} lines a day, or one line that says why
     * there is none; empty while it is being made. Call only while no step runs.
     */
    public synchronized List<String> forecast(ServerLevel level, double x, double y, double z) {
        if (stepping() || !started()) return List.of();
        if (frozen(level) || !level.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_DAYLIGHT))
            return List.of("The weather stands still (a gamerule), so it stays as it is.");
        if (forecaster.stopped()) return List.of("No forecast: it stopped after an error, see the log.");
        com.earthterrain.weather.core.Forecast f = forecaster.get(grids, x, y, z, changes);
        return f == null ? List.of() : f.lines();
    }

    /** "copied in 90 µs, made in 700 ms", for /tc weather. */
    public String forecastCost() {
        return String.format("copied in %d µs, made in %d ms on its own thread", forecaster.lastCopyMicros, forecaster.lastRunMicros / 1000);
    }

    /** /weather: changes the weather around (x, z), see {@link WeatherGrids#order}. Call only while no step runs. */
    public synchronized boolean order(double x, double z, WeatherGrids.Order order, int ticks, java.util.UUID who) {
        boolean done = !stepping() && started() && grids.order(x, z, order, Math.max(0, ticks) / 24000.0, who);
        if (done) changes++;
        return done;
    }

    /** The weather /weather holds over (x, z) as text, or "" (for /tc weather). */
    public synchronized String held(double x, double z) {
        waitForStep();
        WeatherGrids.Hold h = started() ? grids.heldAt(x, z) : null;
        return h == null ? "" : String.format("\n held by /weather: %s for %.1f more minutes", h.order().name().toLowerCase(java.util.Locale.ROOT), h.left() * 20);
    }

    /** Test tool (/tc weather wind), see {@link WeatherGrids#fixWind}. Call only while no step runs. */
    public synchronized boolean fixWind(double speed, double towardDeg) {
        if (stepping() || !started()) return false;
        grids.fixWind(speed, towardDeg);
        return true;
    }

    /** Ends {@link #fixWind}; false when no wind was fixed. Call only while no step runs. */
    public synchronized boolean letWindGo() {
        return !stepping() && started() && grids.letWindGo();
    }

    public synchronized boolean windFixed() {
        waitForStep();
        return started() && grids.windFixed();
    }

    private final com.earthterrain.weather.core.WatchedPlace watched = new com.earthterrain.weather.core.WatchedPlace();

    /** Runs the weather around (x, z) while the overworld has no players. Server thread. */
    public void watch(double x, double z) {
        watched.ask((int) Math.floor(x), (int) Math.floor(z));
    }

    /** True while the weather stays as it is (the gamerule doWeatherCycle is false). */
    public static boolean frozen(ServerLevel level) {
        return !level.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_WEATHER_CYCLE);
    }

    public double day(ServerLevel level) {
        return level.getDayTime() / 24000.0 + dayOffset;
    }

    public synchronized void tick(MinecraftServer server) {
        if (failed) {
            GameWeather.clear();
            return;
        }
        GameWeather.update(server.overworld(), surface);
        if (surface != null && WeatherConfig.seasonalSnow()) {
            if (server.getTickCount() % UPDATE_TICKS == 0) SeasonalSurface.retryWaiting();
            SeasonalSurface.tick(server.overworld(), surface, WeatherConfig.maxSnowLayers());
        } else if (!WeatherConfig.seasonalSnow()) SeasonalSurface.clear();
        if (server.getTickCount() % UPDATE_TICKS != 0) return;
        ServerLevel level = server.getLevel(Level.OVERWORLD);
        if (level == null || !(level.getChunkSource().getGenerator() instanceof TerrainChunkGenerator g)) return;
        if (running != null && !running.isDone()) return; // a slow step: skip this update rather than queue up
        waitForStep();
        List<ServerPlayer> players = level.players();
        List<WeatherGrids.Player> where = watched.where(players.stream()
                .map(p -> new WeatherGrids.Player(p.getUUID(), p.getBlockX(), p.getBlockZ())).toList());
        if (where.isEmpty()) return;
        if (started()) {
            sync(players);
            surface = new SurfaceWeather.Snapshots(grids.actives());
            com.earthterrain.hazard.BlizzardWatch.look(level, grids, surface, forecastWorker);
        }
        double day = day(level);
        boolean frozen = frozen(level);
        RegionManager rm = g.manager();
        running = worker.submit(() -> {
            try {
                long t0 = System.nanoTime();
                if (gate == null) gate = new com.earthterrain.weather.core.RegionGate(rm::request, rm.regionBlocks());
                if (grids == null) grids = create(rm);
                boolean first = grids.backgrounds().isEmpty();
                // Never block on region generation: the gate asks for a few regions at a time and a grid moves once they are
                // ready (a long teleport used to queue ~25 regions ahead of the player's chunks and stall the server, G2.1.13).
                if (grids.advance(where, day, gate::ready, frozen)) waitingSince = 0;
                else if (waitingSince == 0) waitingSince = System.currentTimeMillis();
                if (first && !grids.backgrounds().isEmpty()) EarthTerrain.LOGGER.info("E-rrain weather started at day {} (world day {}) in {} ms",
                        String.format("%.2f", grids.day()), String.format("%.2f", day), (System.nanoTime() - t0) / 1_000_000);
                if (grids.stepped()) lastStepMicros = (System.nanoTime() - t0) / 1000;
            } catch (Throwable e) {
                failed = true;
                EarthTerrain.LOGGER.error("E-rrain weather stopped after an error", e);
            }
        });
    }

    /** The weather with its saved grids, if any; each comes back when a player turns up on it. Worker thread. */
    private WeatherGrids create(RegionManager rm) {
        WeatherGrids w = empty(rm);
        if (saved) {
            saved = false;
            try {
                WeatherSave.read(file, w);
            } catch (IOException e) {
                EarthTerrain.LOGGER.warn("Could not read the saved weather, starting fresh: {}", e.toString());
                w = empty(rm);
            }
        }
        w.setJet(com.earthterrain.weather.core.JetStream.of(rm.noise, rm.settings));
        return w;
    }

    private static WeatherGrids empty(RegionManager rm) {
        double year = WeatherConfig.yearDays();
        return new WeatherGrids(new RegionClimateSource(rm::region, rm.settings.cellSize(), rm.settings.cellsPerRegion()),
                WeatherSettings.DEFAULT.withYearDays(year), WeatherSettings.BACKGROUND.withYearDays(year), rm.seed ^ System.nanoTime());
    }

    private void sync(List<ServerPlayer> players) {
        boolean clouds = syncs++ % CLOUD_SYNC_EVERY == 0;
        boolean foliageNow = syncs % FOLIAGE_SYNC_EVERY == 1;
        if (foliageNow) foliage.update(grids.actives());
        for (ServerPlayer p : players) {
            if (foliageNow) PacketDistributor.sendToPlayer(p, new FoliageSync(foliage.patch(p.getX(), p.getZ(), FOLIAGE_HALF)));
            if (clouds) PacketDistributor.sendToPlayer(p, new CloudSync(com.earthterrain.weather.core.CloudField.sample(
                    grids.view(p.getX(), p.getZ(), CLOUD_REACH), p.getX(), p.getZ())));
            PacketDistributor.sendToPlayer(p, at(grids.activeNear(p.getX(), p.getZ()), p.getX(), p.getY(), p.getZ()));
        }
    }

    private static final int SEA_LEVEL = 63;

    static WeatherSync at(AtmosphereGrid g, double x, double y, double z) {
        int k = g.cellAt(x, z);
        byte type = k < 0 ? AtmosphereGrid.NONE : g.ptype[k];
        float[] w = g.windAt(x, y, z); // the wind at the player's height (jet high up)
        return new WeatherSync(g.sampleAt(g.cover, x, z), g.sampleAt(g.precip, x, z), type, w[0], w[1],
                (float) SurfaceWeather.tempAt(g, x, y - SEA_LEVEL, z), g.sampleAt(g.fog, x, z), g.sampleAt(g.cloudBase, x, z),
                g.sampleAt(g.instab, x, z));
    }
}
