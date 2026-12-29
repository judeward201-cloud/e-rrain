package com.earthterrain.volcano.run;

import com.earthterrain.EarthTerrain;
import com.earthterrain.gen.chunk.ColumnSampler;
import com.earthterrain.gen.core.BiomeGaps;
import com.earthterrain.gen.region.RegionManager;
import com.earthterrain.volcano.core.PyroFlow;
import com.earthterrain.volcano.core.StreamPlan;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.LongPredicate;
import net.minecraft.Util;

/** The {@link StreamPlan} of each chunk, worked out from the land as it was made when first asked for. */
public final class Beds {
    /** Chunks round one that its plan looks at; plans and chunks of land kept. */
    private static final int ROUND = StreamPlan.MARGIN / 16, PLANS = 4096, LANDS = 2048;
    private static final StreamPlan DRY = StreamPlan.dry();

    /** Waters of a chunk: bed, top and falling water by turns, and which are rivers; null of a chunk without water. */
    private record Waters(int[] y, boolean[] river, float rain) {}

    private static final Waters NONE = new Waters(null, null, 0);

    private final ColumnSampler sampler;
    /** Whether the land of a chunk ({@link PyroFlow#key}) and those round it is ready; asks for it if not. */
    private final LongPredicate ready;
    private final ColumnSampler.Column column = new ColumnSampler.Column();
    private final Map<Long, Waters> lands = kept(LANDS);
    private final Map<Long, StreamPlan> made = kept(PLANS);

    // Of the running world: plans for the server thread, and those being worked out.
    private static final Map<Long, StreamPlan> plans = new ConcurrentHashMap<>();
    private static final Set<Long> ordered = ConcurrentHashMap.newKeySet();
    private static RegionManager world;
    private static volatile Beds beds;

    public Beds(ColumnSampler sampler, LongPredicate ready) {
        this.sampler = sampler;
        this.ready = ready;
    }

    private static <V> Map<Long, V> kept(int most) {
        return new LinkedHashMap<>(64, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<Long, V> e) {
                return size() > most;
            }
        };
    }

    /** The plan of a chunk, or null if its land is not ready. Never waits for a region; some milliseconds of work where there is water. */
    public synchronized StreamPlan plan(int cx, int cz) {
        long k = PyroFlow.key(cx, cz);
        StreamPlan p = made.get(k);
        if (p != null) return p;
        if (!ready.test(k)) return null;
        Waters here = waters(cx, cz);
        if (here == NONE) p = DRY;
        else {
            StreamPlan.Land l = new StreamPlan.Land();
            for (int j = -ROUND; j <= ROUND; j++) for (int i = -ROUND; i <= ROUND; i++) {
                Waters w = waters(cx + i, cz + j);
                for (int c = 0; c < 256; c++) {
                    int at = ((j + ROUND) * 16 + (c >> 4)) * StreamPlan.SIDE + (i + ROUND) * 16 + (c & 15);
                    l.top[at] = w == NONE ? Integer.MIN_VALUE : w.y[c * 3 + 1];
                    l.bed[at] = w == NONE ? 0 : w.y[c * 3];
                    l.fall[at] = w == NONE ? Integer.MIN_VALUE : w.y[c * 3 + 2];
                    l.river[at] = w != NONE && w.river[c];
                }
            }
            p = new StreamPlan(cx, cz, l, here.rain);
        }
        made.put(k, p);
        return p;
    }

    private Waters waters(int cx, int cz) {
        long k = PyroFlow.key(cx, cz);
        Waters w = lands.get(k);
        if (w != null) return w;
        int x0 = cx << 4, z0 = cz << 4;
        sampler.prepareRivers(x0, z0, x0 + 15, z0 + 15);
        w = NONE;
        for (int c = 0; c < 256; c++) {
            sampler.sample(x0 + (c & 15), z0 + (c >> 4), column);
            if (w == NONE) {
                if (column.waterTop <= column.surfaceY) continue;
                w = new Waters(new int[768], new boolean[256], (float) column.rain);
                for (int n = 0; n < 256; n++) w.y[n * 3 + 1] = Integer.MIN_VALUE;
            }
            w.y[c * 3] = column.surfaceY;
            w.y[c * 3 + 1] = column.waterTop > column.surfaceY ? column.waterTop : Integer.MIN_VALUE;
            w.y[c * 3 + 2] = column.fallTop;
            w.river[c] = column.river && !column.lake;
        }
        lands.put(k, w);
        return w;
    }

    static Beds of(RegionManager rm) {
        int margin = (BiomeGaps.ASK + 3) * rm.settings.cellSize();
        return new Beds(new ColumnSampler(rm), k -> {
            int x0 = (int) k - ROUND << 4, z0 = (int) (k >> 32) - ROUND << 4;
            return rm.requestArea(x0, z0, x0 + StreamPlan.SIDE - 1, z0 + StreamPlan.SIDE - 1, margin).isDone();
        });
    }

    // ---- the running world ----

    /** The plan of a chunk ({@link PyroFlow#key}) if it is known; else it is worked out in the background, and this returns null. Server thread. */
    static StreamPlan get(RegionManager rm, long chunk) {
        if (rm != world) {
            forget();
            world = rm;
            beds = of(rm);
        }
        StreamPlan p = plans.get(chunk);
        if (p == null && ordered.add(chunk)) {
            if (plans.size() > PLANS) plans.clear(); // asked for again when needed
            Beds b = beds;
            Util.backgroundExecutor().execute(() -> make(b, chunk));
        }
        return p;
    }

    private static void make(Beds b, long chunk) {
        if (b != beds) return;
        StreamPlan p;
        try {
            p = b.plan((int) chunk, (int) (chunk >> 32));
        } catch (Throwable t) {
            EarthTerrain.LOGGER.error("Streams not known at chunk {} {}: they stay open", (int) chunk, (int) (chunk >> 32), t);
            p = DRY;
        }
        if (p == null) {
            CompletableFuture.delayedExecutor(500, TimeUnit.MILLISECONDS, Util.backgroundExecutor()).execute(() -> make(b, chunk));
            return;
        }
        if (b != beds) return;
        plans.put(chunk, p);
        ordered.remove(chunk);
    }

    static void forget() {
        beds = null;
        world = null;
        plans.clear();
        ordered.clear();
    }
}
