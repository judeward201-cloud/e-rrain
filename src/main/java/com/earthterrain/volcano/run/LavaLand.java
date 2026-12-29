package com.earthterrain.volcano.run;

import com.earthterrain.EarthTerrain;
import com.earthterrain.gen.chunk.ColumnSampler;
import com.earthterrain.gen.core.BiomeGaps;
import com.earthterrain.gen.region.RegionManager;
import com.earthterrain.volcano.core.Ground;
import com.earthterrain.volcano.core.PyroFlow;
import com.earthterrain.volcano.core.StreamPlan;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import net.minecraft.Util;
import net.minecraft.server.level.ServerLevel;

/**
 * The land a lava flow runs over in the running world (G4.1.1.8): the real blocks of loaded chunks, with builds and what players dug; elsewhere the land as
 * it was made, worked out on a background thread, or as it was when last loaded. Asked on the server thread only; what is not known yet is
 * {@link Ground.Kind#UNKNOWN}.
 */
final class LavaLand implements Ground {
    /** Ticks after which the blocks of a loaded chunk are looked at again. */
    private static final int AGAIN = 200;
    /** Chunks looked at again in a tick at most; a long flow asks for dozens at once. */
    private static final int LOOKS = 3;

    /** The columns of a chunk: heights, or {@link LavaBlocks#WALL} or {@link LavaBlocks#WATER}. */
    private static final class Part {
        final int[] y = new int[256];
        /** Depth of the water lava may fill there. */
        final byte[] water = new byte[256];
        boolean real;
        /** Tick of the last look at the blocks; tick at which it was last asked whether to look again. */
        long looked, asked = Long.MIN_VALUE;
    }

    private final ServerLevel level;
    private final RegionManager rm;
    private final MadeGround made;
    private final Map<Long, Part> parts = new HashMap<>();
    private final Map<Long, Part> arrived = new ConcurrentHashMap<>();
    private final Set<Long> ordered = ConcurrentHashMap.newKeySet();
    private volatile boolean closed;
    private long now, lastKey;
    private Part last;
    private int looks;
    private long unknown, unknownAt = Long.MIN_VALUE;

    LavaLand(ServerLevel level, RegionManager rm) {
        this.level = level;
        this.rm = rm;
        made = made(rm, Beds.of(rm));
    }

    /** The land as made; with {@code beds} lava may fill small streams of it. */
    static MadeGround made(RegionManager rm, Beds beds) {
        int margin = (BiomeGaps.ASK + 3) * rm.settings.cellSize();
        return new MadeGround(new ColumnSampler(rm), k -> {
            int x0 = (int) k << 4, z0 = (int) (k >> 32) << 4;
            return rm.requestArea(x0, z0, x0 + 15, z0 + 15, margin).isDone();
        }, beds);
    }

    void tick(long gameTime) {
        now = gameTime;
        looks = 0;
    }

    void close() {
        closed = true;
    }

    @Override
    public Kind kind(int x, int z) {
        Part p = part(x >> 4, z >> 4);
        if (p == null) return Kind.UNKNOWN;
        int y = p.y[(z & 15) << 4 | x & 15];
        return y == LavaBlocks.WALL ? Kind.WALL : y == LavaBlocks.WATER ? Kind.WATER : Kind.OPEN;
    }

    @Override
    public int height(int x, int z) {
        return part(x >> 4, z >> 4).y[(z & 15) << 4 | x & 15];
    }

    @Override
    public int water(int x, int z) {
        return part(x >> 4, z >> 4).water[(z & 15) << 4 | x & 15];
    }

    private Part part(int cx, int cz) {
        long k = PyroFlow.key(cx, cz);
        Part p = last != null && k == lastKey ? last : parts.get(k);
        if (p == null || p.asked != now) p = look(k, cx, cz, p);
        lastKey = k;
        return last = p;
    }

    private Part look(long k, int cx, int cz, Part p) {
        if ((p == null || !p.real || now - p.looked >= AGAIN && looks++ < LOOKS) && level.getChunkSource().getChunkNow(cx, cz) != null) {
            Part seen = scan(k, cx, cz);
            if (seen != null) parts.put(k, p = seen);
            else if (p == null || !p.real) return null; // its streams are being worked out
        }
        if (p == null) {
            p = arrived.remove(k);
            if (p != null) parts.put(k, p);
            // The neighbours too, or the flow would stop at every edge.
            for (int j = -1; j < 2; j++) for (int i = -1; i < 2; i++) if (!parts.containsKey(PyroFlow.key(cx + i, cz + j))) order(PyroFlow.key(cx + i, cz + j));
        }
        if (p != null) p.asked = now;
        return p;
    }

    /** The blocks of a loaded chunk, or null if its streams are not known yet. */
    private Part scan(long k, int cx, int cz) {
        if (k == unknown && now == unknownAt) return null; // once a tick is enough
        Part p = new Part();
        LavaBlocks b = new LavaBlocks(level, rm);
        StreamPlan plan = null;
        for (int c = 0; c < 256; c++) {
            int x = (cx << 4) + (c & 15), z = (cz << 4) + (c >> 4), y = p.y[c] = b.ground(x, z), top = b.water;
            if (y != LavaBlocks.WATER) continue;
            if (plan == null && (plan = Beds.get(rm, k)) == null) {
                unknown = k;
                unknownAt = now;
                return null;
            }
            if (!plan.lavaFills(c) || top < plan.top[c] || top > Math.max(plan.top[c], plan.fall[c]) || !Buryings.may(level, plan, c, x, z)) continue;
            p.y[c] = plan.top[c];
            p.water[c] = (byte) (plan.top[c] - plan.bed[c]);
        }
        p.real = true;
        p.looked = now;
        return p;
    }

    private void order(long k) {
        if (ordered.add(k)) Util.backgroundExecutor().execute(() -> make(k));
    }

    private void make(long k) {
        if (closed) return;
        Part p = new Part();
        try {
            int x0 = (int) k << 4, z0 = (int) (k >> 32) << 4;
            synchronized (made) {
                for (int c = 0; c < 256; c++) {
                    int y = made.at(x0 + (c & 15), z0 + (c >> 4));
                    if (y == MadeGround.NONE) {
                        CompletableFuture.delayedExecutor(500, TimeUnit.MILLISECONDS, Util.backgroundExecutor()).execute(() -> make(k));
                        return;
                    }
                    p.y[c] = y == MadeGround.WATER ? LavaBlocks.WATER : y;
                    p.water[c] = (byte) made.water(x0 + (c & 15), z0 + (c >> 4));
                }
            }
        } catch (Throwable t) {
            EarthTerrain.LOGGER.error("Land for lava not known at chunk {} {}", (int) k, (int) (k >> 32), t);
            Arrays.fill(p.y, LavaBlocks.WALL);
        }
        arrived.put(k, p);
    }
}
