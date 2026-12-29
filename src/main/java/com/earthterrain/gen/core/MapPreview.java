package com.earthterrain.gen.core;

import java.awt.image.BufferedImage;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Background maps for the world-creation preview. Regions are built off the calling thread by the normal
 * {@link RegionPipeline}, first on a coarse grid (64 blocks/cell, 4,096-block regions: well under a second each),
 * then at the chosen settings. Changing the seed or settings drops every queued job and every cached tile.
 */
public final class MapPreview implements AutoCloseable {
    public static final List<String> LAYERS = List.of("height", "temperature", "rain", "biomes");

    /** A finished region image. Pixels are ARGB for the inner (non-margin) area; world extent x0..x0+size. */
    public record Tile(boolean fine, int rx, int rz, int x0, int z0, int size, int px, Map<String, int[]> layers) {}

    private final ThreadPoolExecutor coarse = pool("coarse");
    private final ThreadPoolExecutor fine = pool("fine");
    private final Map<String, Tile> tiles = new ConcurrentHashMap<>();
    private final Map<String, Boolean> queued = new ConcurrentHashMap<>();
    private volatile long generation;
    private volatile long seed;
    private volatile GenSettings settings = GenSettings.DEFAULT;
    private volatile WorldNoise coarseNoise, fineNoise;
    /** Bumped whenever a tile is added, so the screen knows to upload textures. */
    public volatile int version;

    private static ThreadPoolExecutor pool(String name) {
        ThreadPoolExecutor ex = new ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), r -> {
            Thread t = new Thread(r, "earth_terrain map preview " + name);
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            return t;
        });
        ex.allowCoreThreadTimeOut(true);
        return ex;
    }

    public static GenSettings coarse(GenSettings s) {
        Map<String, Double> m = s.toMap();
        m.put("cellSize", 64.0);
        m.put("regionSize", 4096.0);
        return GenSettings.fromMap(m);
    }

    /** Sets seed and settings; on any change, cancels queued work and forgets old tiles. */
    public synchronized void configure(long seed, GenSettings s) {
        if (seed == this.seed && s.equals(settings) && coarseNoise != null) return;
        generation++;
        coarse.getQueue().clear();
        fine.getQueue().clear();
        tiles.clear();
        queued.clear();
        this.seed = seed;
        this.settings = s;
        coarseNoise = new WorldNoise(seed, coarse(s));
        fineNoise = new WorldNoise(seed, s);
        version++;
    }

    public GenSettings settings() { return settings; }

    /** Asks for a region of the coarse ({@code fine=false}) or chosen grid. Cheap if it is done or queued. */
    public void request(boolean fineGrid, int rx, int rz) {
        String key = (fineGrid ? "f" : "c") + rx + "," + rz;
        if (queued.putIfAbsent(key, true) != null) return;
        long gen = generation;
        GenSettings s = fineGrid ? settings : coarse(settings);
        WorldNoise wn = fineGrid ? fineNoise : coarseNoise;
        (fineGrid ? fine : coarse).execute(() -> {
            if (gen != generation) return;
            Tile t = build(wn, s, fineGrid, rx, rz, () -> gen != generation);
            if (t != null && gen == generation) {
                tiles.put(key, t);
                version++;
            }
        });
    }

    public Tile tile(boolean fineGrid, int rx, int rz) {
        return tiles.get((fineGrid ? "f" : "c") + rx + "," + rz);
    }

    public int queuedJobs() {
        return coarse.getQueue().size() + fine.getQueue().size() + coarse.getActiveCount() + fine.getActiveCount();
    }

    /** Builds one tile. Public for tests. */
    public static Tile build(WorldNoise wn, GenSettings s, boolean fineGrid, int rx, int rz, java.util.function.BooleanSupplier cancelled) {
        RegionMaps m = RegionPipeline.generate(wn, s, rx, rz);
        if (cancelled.getAsBoolean()) return null;
        int inner = m.inner, margin = m.margin;
        Map<String, int[]> layers = new java.util.HashMap<>();
        for (String layer : LAYERS) {
            BufferedImage img = MapExport.render(m, layer);
            layers.put(layer, img.getRGB(margin, margin, inner, inner, null, 0, inner));
        }
        int x0 = m.originX + margin * m.cellSize, z0 = m.originZ + margin * m.cellSize;
        return new Tile(fineGrid, rx, rz, x0, z0, inner * m.cellSize, inner, layers);
    }

    @Override
    public void close() {
        generation++;
        coarse.shutdownNow();
        fine.shutdownNow();
        tiles.clear();
    }
}
