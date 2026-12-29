package com.earthterrain.gen.region;

import com.earthterrain.EarthTerrain;
import com.earthterrain.gen.core.GenSettings;
import com.earthterrain.gen.core.RegionMaps;
import com.earthterrain.gen.core.RegionPipeline;
import com.earthterrain.gen.core.WorldNoise;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Schedules region jobs on a background pool and keeps finished regions in memory.
 * Regions are deterministic, so evicted regions are simply regenerated (no disk cache yet: see DESIGN.md).
 */
public final class RegionManager implements com.earthterrain.gen.core.RegionSource {
    private static final int MAX_CACHED = 36;
    /** Nearest region to a player first (G5.2.3). */
    private static final ExecutorService POOL = RegionJobs.pool(
            Math.max(1, Runtime.getRuntime().availableProcessors() - 2), "earth_terrain-region");

    private static volatile Long worldSeed;
    private static volatile java.nio.file.Path regionDir;
    /** Set when a saved region doesn't match this world; shown to players. */
    public static volatile String mismatch;
    private static final Map<Long, RegionManager> MANAGERS = new ConcurrentHashMap<>();

    /** regionDir may be null (no saving). */
    public static void setSeed(long seed, java.nio.file.Path dir) {
        worldSeed = seed;
        regionDir = dir;
        mismatch = null;
        MANAGERS.clear();
    }

    public static void clear() {
        worldSeed = null;
        regionDir = null;
        MANAGERS.clear();
    }

    /** Null until the server has started (no seed yet). */
    public static RegionManager get(GenSettings s) {
        Long seed = worldSeed;
        if (seed == null) return null;
        return MANAGERS.computeIfAbsent(s.hash(), h -> new RegionManager(seed, s));
    }

    public final long seed;
    public final GenSettings settings;
    public final WorldNoise noise;
    private final RegionStore store;
    public final AtomicLong loaded = new AtomicLong();
    private record Entry(CompletableFuture<RegionMaps> future, AtomicLong lastUse) {}
    private final ConcurrentHashMap<Long, Entry> cache = new ConcurrentHashMap<>();
    private final AtomicLong clock = new AtomicLong();
    public final AtomicLong generated = new AtomicLong(), totalMs = new AtomicLong(), hits = new AtomicLong();
    public final Map<String, AtomicLong> stageTotals = new ConcurrentHashMap<>();

    private volatile java.util.List<com.earthterrain.gen.core.LostTop> lostTops = java.util.List.of();

    @Override
    public java.util.List<com.earthterrain.gen.core.LostTop> lostTops() {
        return lostTops;
    }

    /** From now on land is made with these volcanoes' tops gone. */
    public void lostTops(java.util.List<com.earthterrain.gen.core.LostTop> all) {
        lostTops = java.util.List.copyOf(all);
    }

    private RegionManager(long seed, GenSettings s) {
        this.seed = seed;
        this.settings = s;
        this.noise = new WorldNoise(seed, s);
        java.nio.file.Path dir = regionDir;
        this.store = dir == null ? null : new RegionStore(dir, seed, s);
    }

    public CompletableFuture<RegionMaps> request(int rx, int rz) {
        long key = ((long) rx << 32) ^ (rz & 0xFFFFFFFFL);
        Entry e = cache.get(key);
        if (e != null) {
            hits.incrementAndGet();
            e.lastUse.set(clock.incrementAndGet());
            return e.future;
        }
        Entry created = cache.computeIfAbsent(key, k -> new Entry(submit(rx, rz), new AtomicLong(clock.incrementAndGet())));
        if (cache.size() > MAX_CACHED) evict();
        return created.future;
    }

    private CompletableFuture<RegionMaps> submit(int rx, int rz) {
        CompletableFuture<RegionMaps> f = new CompletableFuture<>();
        POOL.execute(RegionJobs.job(rx, rz, settings.regionSize(), () -> {
            try {
                f.complete(build(rx, rz));
            } catch (Throwable t) {
                f.completeExceptionally(t);
            }
        }));
        return f;
    }

    /**
     * Every region a block box (grown by {@code margin}) needs, as one future (G5.2.4): chunk stages chain onto it
     * instead of blocking a worker thread while a region is built.
     */
    public CompletableFuture<Void> requestArea(int x0, int z0, int x1, int z1, int margin) {
        int[] r = RegionJobs.regionsFor(x0, z0, x1, z1, margin, settings.regionSize());
        CompletableFuture<?>[] fs = new CompletableFuture<?>[r.length / 2];
        boolean done = true;
        for (int i = 0; i < fs.length; i++) {
            fs[i] = request(r[2 * i], r[2 * i + 1]);
            done &= fs[i].isDone();
        }
        return done ? CompletableFuture.completedFuture(null) : CompletableFuture.allOf(fs);
    }

    /** Whether every region that {@link #requestArea} would ask for is in memory. Asks for none. */
    public boolean areaReady(int x0, int z0, int x1, int z1, int margin) {
        int[] r = RegionJobs.regionsFor(x0, z0, x1, z1, margin, settings.regionSize());
        for (int i = 0; i < r.length; i += 2) {
            Entry e = cache.get(((long) r[i] << 32) ^ (r[i + 1] & 0xFFFFFFFFL));
            if (e == null || !e.future.isDone() || e.future.isCompletedExceptionally()) return false;
        }
        return true;
    }

    private synchronized void evict() {
        while (cache.size() > MAX_CACHED) {
            Long oldest = null;
            long best = Long.MAX_VALUE;
            for (var en : cache.entrySet()) {
                long u = en.getValue().lastUse.get();
                if (u < best && en.getValue().future.isDone()) { best = u; oldest = en.getKey(); }
            }
            if (oldest == null) return;
            cache.remove(oldest);
        }
    }

    @Override
    public RegionMaps region(int rx, int rz) {
        return request(rx, rz).join();
    }

    @Override
    public long seed() {
        return seed;
    }

    @Override
    public GenSettings settings() {
        return settings;
    }

    @Override
    public WorldNoise noise() {
        return noise;
    }

    public int queued() {
        return (int) cache.values().stream().filter(e -> !e.future.isDone()).count();
    }

    public int cached() {
        return cache.size();
    }

    private RegionMaps build(int rx, int rz) {
        if (store != null) {
            try {
                RegionMaps saved = store.load(rx, rz);
                if (saved != null) {
                    loaded.incrementAndGet();
                    return saved;
                }
            } catch (RegionStore.MismatchException e) {
                // Never let this escape into worldgen (it stalls chunk loading). Keep the file, use a fresh copy in memory.
                mismatch = e.getMessage();
                EarthTerrain.LOGGER.error("E-rrain did not load region ({}, {}): {}. Using a freshly generated copy (not saved); "
                        + "terrain may not match chunks already made from the old file.", rx, rz, e.getMessage());
                return generate(rx, rz);
            } catch (java.io.IOException e) {
                EarthTerrain.LOGGER.warn("Region ({}, {}) file unreadable, regenerating: {}", rx, rz, e.toString());
            }
        }
        RegionMaps built = generate(rx, rz);
        if (store != null) {
            try {
                store.save(built);
            } catch (java.io.IOException e) {
                EarthTerrain.LOGGER.warn("Could not save region ({}, {}): {}", rx, rz, e.toString());
            }
        }
        return built;
    }

    private RegionMaps generate(int rx, int rz) {
        long t = System.nanoTime();
        RegionMaps m = RegionPipeline.generate(noise, settings, rx, rz);
        long ms = (System.nanoTime() - t) / 1_000_000;
        generated.incrementAndGet();
        totalMs.addAndGet(ms);
        m.stageMs.forEach((k, v) -> stageTotals.computeIfAbsent(k, x -> new AtomicLong()).addAndGet(v));
        EarthTerrain.LOGGER.info("Region ({}, {}) generated in {} ms {}", rx, rz, ms, m.stageMs);
        return m;
    }

    public int regionBlocks() {
        return settings.regionSize();
    }
}
