package com.earthterrain.flood.run;

import com.earthterrain.flood.core.Flood;
import com.earthterrain.flood.core.FloodGround;
import com.earthterrain.flood.core.FloodSim;
import com.earthterrain.flood.core.FloodSource;
import com.earthterrain.gen.chunk.ColumnSampler;
import com.earthterrain.gen.core.RegionSource;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;

/**
 * The land a flood runs over, worked out tile by tile on a thread of its own, and where its rivers are. Nobody waits for it: a tile that
 * is not there yet is a wall for the flood ({@link FloodGround}). Any thread may ask.
 */
public final class FloodLand implements FloodGround {
    /** Cells along a tile's side. */
    static final int N = FloodSim.TILE;
    static final byte DRY = 0, RIVER = 1, LAKE = 2, SEA = 3;
    /** Finished tiles that are kept (24 KB each). */
    private static final int KEPT = 256;
    /** How far a river is looked for, in rings of tiles round the asker's (128 blocks each). */
    private static final int RINGS = 5;
    /** Cells round the source in which its water comes in. */
    private static final int REACH = 12;

    /** @param height ground, or the top of standing water; what lies there; depth of that water (blocks), all by cell */
    record Tile(float[] height, byte[] kind, float[] depth) {}

    /** Works out a tile. Called on one thread only. */
    interface Maker {
        Tile make(int tx, int tz);
    }

    /** Says when the maps a square of blocks needs are in memory, so that the thread never waits for them. */
    public interface Ready {
        CompletableFuture<Void> ask(int x0, int z0, int x1, int z1);
    }

    /** A stretch of river: its middle, the cells of it round there, and what it can carry before it runs over. */
    public record River(int x, int z, double width, double depth, double carries, int[] cellX, int[] cellZ) {
        public FloodSource source(double strength, double most) {
            return new FloodSource(cellX, cellZ, Math.min(most, strength * carries));
        }
    }

    private final Maker maker;
    private final Ready ready;
    private final ExecutorService worker;
    private final Map<Long, CompletableFuture<Tile>> tiles = new LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, CompletableFuture<Tile>> e) {
            return size() > KEPT && e.getValue().isDone();
        }
    };

    private volatile BiConsumer<String, Throwable> log = (what, e) -> {};
    private final AtomicInteger failed = new AtomicInteger();

    /** Where to say that a tile could not be worked out: once for each tile, the error itself only with the first ones. */
    void log(BiConsumer<String, Throwable> log) {
        this.log = log;
    }

    private void failed(int tx, int tz, Throwable e) {
        if (worker.isShutdown()) return; // the world closes, nothing is wrong
        int side = N * Flood.CELL;
        log.accept("No ground for the blocks from " + tx * side + " " + tz * side + " to " + (tx * side + side - 1) + " " + (tz * side + side - 1)
                + ": the flood stops at a wall there" + (failed.incrementAndGet() <= 3 ? "" : " (" + e + ")"), failed.get() <= 3 ? e : null);
    }

    FloodLand(Maker maker, Ready ready) {
        this.maker = maker;
        this.ready = ready;
        worker = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "E-rrain flood ground");
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            return t;
        });
    }

    /** The mod's own ground. */
    public static FloodLand of(RegionSource regions, Ready ready) {
        ColumnSampler sampler = new ColumnSampler(regions);
        return new FloodLand((tx, tz) -> sample(sampler, tx, tz), ready);
    }

    private static Tile sample(ColumnSampler sampler, int tx, int tz) {
        float[] height = new float[N * N], depth = new float[N * N];
        byte[] kind = new byte[N * N];
        ColumnSampler.Column c = new ColumnSampler.Column();
        int x0 = tx * N * Flood.CELL, z0 = tz * N * Flood.CELL;
        for (int cz = 0; cz < N * Flood.CELL; cz += 16) for (int cx = 0; cx < N * Flood.CELL; cx += 16) {
            sampler.prepareRivers(x0 + cx, z0 + cz, x0 + cx + 15, z0 + cz + 15);
            for (int z = cz; z < cz + 16; z++) for (int x = cx; x < cx + 16; x++) {
                sampler.sample(x0 + x, z0 + z, c);
                int k = z / Flood.CELL * N + x / Flood.CELL;
                height[k] += (Math.max(c.waterTop, c.surfaceY) + 1) / (float) (Flood.CELL * Flood.CELL);
                if (c.waterTop <= c.surfaceY) continue;
                kind[k] = c.river ? RIVER : c.waterTop > ColumnSampler.SEA_TOP ? LAKE : SEA;
                depth[k] = Math.max(depth[k], c.waterTop - c.surfaceY);
            }
        }
        return new Tile(height, kind, depth);
    }

    private CompletableFuture<Tile> tile(int tx, int tz) {
        CompletableFuture<Tile> f;
        synchronized (tiles) {
            CompletableFuture<Tile> old = tiles.get(key(tx, tz));
            if (old != null) return old;
            tiles.put(key(tx, tz), f = new CompletableFuture<>());
        }
        int x = tx * N * Flood.CELL, z = tz * N * Flood.CELL;
        ready.ask(x, z, x + N * Flood.CELL - 1, z + N * Flood.CELL - 1).whenComplete((ok, e) -> {
            if (e != null) {
                failed(tx, tz, e);
                f.completeExceptionally(e);
                return;
            }
            try {
                worker.execute(() -> {
                    try {
                        f.complete(maker.make(tx, tz));
                    } catch (Throwable t) {
                        failed(tx, tz, t);
                        f.completeExceptionally(t);
                    }
                });
            } catch (RejectedExecutionException closed) {
                f.completeExceptionally(closed);
            }
        });
        return f;
    }

    private static long key(int tx, int tz) {
        return (long) tx << 32 | tz & 0xffffffffL;
    }

    /** The tile if it is finished, else null. One that failed stays a wall ({@link #failed} said so). */
    private Tile now(int tx, int tz) {
        CompletableFuture<Tile> f = tile(tx, tz);
        return f.isDone() && !f.isCompletedExceptionally() ? f.join() : null;
    }

    @Override
    public boolean fill(int tx, int tz, float[] out) {
        Tile t = now(tx, tz);
        if (t == null) return false;
        System.arraycopy(t.height, 0, out, 0, out.length);
        return true;
    }

    @Override
    public float[] held(int tx, int tz) {
        Tile t = now(tx, tz);
        float[] out = null;
        for (int k = 0; t != null && k < N * N; k++) {
            if (t.kind[k] != SEA) continue;
            if (out == null) java.util.Arrays.fill(out = new float[N * N], Float.NaN);
            out[k] = t.height[k];
        }
        return out;
    }

    @Override
    public float[] river(int tx, int tz) {
        Tile t = now(tx, tz);
        float[] out = null;
        for (int k = 0; t != null && k < N * N; k++) {
            if (t.kind[k] != RIVER) continue;
            if (out == null) out = new float[N * N];
            out[k] = t.depth[k];
        }
        return out;
    }

    /** Tiles that are being worked out. */
    public int waiting() {
        synchronized (tiles) {
            return (int) tiles.values().stream().filter(f -> !f.isDone()).count();
        }
    }

    /** The river nearest to a block, or null if there is none within about 700 blocks. */
    public CompletableFuture<River> nearestRiver(int blockX, int blockZ) {
        return ring(Math.floorDiv(blockX, Flood.CELL), Math.floorDiv(blockZ, Flood.CELL), 0, null);
    }

    /** Looks at the ring of tiles this far out; {@code best} is the nearest river cell so far {x, z, distance²}. */
    private CompletableFuture<River> ring(int x, int z, int r, long[] best) {
        int tx = Math.floorDiv(x, N), tz = Math.floorDiv(z, N);
        List<int[]> at = new ArrayList<>();
        for (int j = -r; j <= r; j++) for (int i = -r; i <= r; i++) if (Math.max(Math.abs(i), Math.abs(j)) == r) at.add(new int[] {tx + i, tz + j});
        return all(at).thenCompose(found -> {
            long[] b = best;
            for (int n = 0; n < at.size(); n++) for (int k = 0; k < N * N; k++) {
                if (found.get(n).kind[k] != RIVER) continue;
                long cx = at.get(n)[0] * (long) N + k % N, cz = at.get(n)[1] * (long) N + k / N, d = (cx - x) * (cx - x) + (cz - z) * (cz - z);
                if (b == null || d < b[2]) b = new long[] {cx, cz, d};
            }
            // Cells nearer than this have all been seen.
            long seen = r * N + Math.min(Math.min(x - tx * N, tx * N + N - 1 - x), Math.min(z - tz * N, tz * N + N - 1 - z));
            if (b != null && b[2] <= seen * seen || r == RINGS) return b == null ? CompletableFuture.completedFuture(null) : stretch((int) b[0], (int) b[1]);
            return ring(x, z, r + 1, b);
        });
    }

    private CompletableFuture<List<Tile>> all(List<int[]> at) {
        List<CompletableFuture<Tile>> f = at.stream().map(t -> tile(t[0], t[1])).toList();
        return CompletableFuture.allOf(f.toArray(CompletableFuture[]::new)).thenApply(v -> f.stream().map(CompletableFuture::join).toList());
    }

    private CompletableFuture<River> stretch(int x, int z) {
        int far = 3 * REACH, tx = Math.floorDiv(x - far, N), tz = Math.floorDiv(z - far, N);
        int wide = Math.floorDiv(x + far, N) - tx + 1, high = Math.floorDiv(z + far, N) - tz + 1;
        List<int[]> at = new ArrayList<>();
        for (int j = 0; j < high; j++) for (int i = 0; i < wide; i++) at.add(new int[] {tx + i, tz + j});
        return all(at).thenApply(t -> {
            float level = t.get((Math.floorDiv(z, N) - tz) * wide + Math.floorDiv(x, N) - tx).height[Math.floorMod(z, N) * N + Math.floorMod(x, N)];
            int mx = x, mz = z;
            List<int[]> cells = new ArrayList<>();
            double depth = 0;
            // The nearest cell lies at the bank: move to the middle of the river's cells round it, twice.
            for (int turn = 0; turn < 3; turn++) {
                cells.clear();
                depth = 0;
                long sx = 0, sz = 0;
                for (int j = -REACH; j <= REACH; j++) for (int i = -REACH; i <= REACH; i++) {
                    if (i * i + j * j > REACH * REACH) continue;
                    int cx = mx + i, cz = mz + j, n = (Math.floorDiv(cz, N) - tz) * wide + Math.floorDiv(cx, N) - tx;
                    int k = Math.floorMod(cz, N) * N + Math.floorMod(cx, N);
                    Tile o = t.get(n);
                    if (o.kind[k] != RIVER || Math.abs(o.height[k] - level) > 1.5) continue; // not the other side of a waterfall
                    cells.add(new int[] {cx, cz});
                    depth += o.depth[k];
                    sx += cx;
                    sz += cz;
                }
                if (turn < 2) {
                    mx = (int) Math.round((double) sx / cells.size());
                    mz = (int) Math.round((double) sz / cells.size());
                }
            }
            depth /= cells.size();
            double width = cells.size() * Flood.CELL / (2.0 * REACH + 1);
            // Manning's speed in a clean, gently falling channel (1 in 1000).
            double carries = width * depth * Math.pow(depth, 2 / 3.0) * Math.sqrt(0.001) / 0.04;
            return new River(mx * Flood.CELL, mz * Flood.CELL, width, depth, carries,
                    cells.stream().mapToInt(c -> c[0]).toArray(), cells.stream().mapToInt(c -> c[1]).toArray());
        });
    }

    /** The land is no longer what it was: finished tiles are worked out again when asked for. */
    void forget() {
        synchronized (tiles) {
            tiles.values().removeIf(CompletableFuture::isDone);
        }
    }

    /** Ends the thread; tiles still asked for never come. Waits a moment for the one being worked out. */
    void close() {
        worker.shutdownNow();
        try {
            worker.awaitTermination(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
