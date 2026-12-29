package com.earthterrain.flood.write;

import java.util.Arrays;
import java.util.BitSet;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Turns the water depths of a flood into blocks and takes them away again (G3.1.3), a bounded number of changes per tick.
 *
 * <p>Water goes only into air, and only what is flood water is ever changed or removed, so builds, ponds and rivers stay as they
 * were. Flood water is a block of its own: whose water it is stands in the world itself, and nothing else needs saving. After a
 * restart or when a chunk loads, tell the writer which flood water the chunk holds ({@link #found}) and it carries on.
 *
 * <p>Water comes in under the open sky and creeps on through openings, one block per look, so a closed room stays dry. Plain
 * Java, no Minecraft; one thread.
 */
public final class FloodWriter {
    /** Water thinner than this is not shown. */
    static final double FILM = 0.03;
    /** How far below the ground of its column water runs into holes and cellars. Keeps floods out of the deep caves. */
    static final int BELOW = 6;
    /** A height in eighths changes only when the water is this far from it, so ripples don't cost blocks. */
    private static final double SLACK = 0.75;

    /** Heights between which each column has flood water ({@code hi < lo}: none). */
    private static final class Chunk {
        final int x, z;
        final int[] lo = new int[256], hi = new int[256];
        int held;

        Chunk(int x, int z) {
            this.x = x;
            this.z = z;
            Arrays.fill(lo, Integer.MAX_VALUE);
            Arrays.fill(hi, Integer.MIN_VALUE);
        }

        void include(int column, int y) {
            if (hi[column] < lo[column]) held++;
            lo[column] = Math.min(lo[column], y);
            hi[column] = Math.max(hi[column], y);
        }

        void none(int column) {
            if (hi[column] >= lo[column]) held--;
            lo[column] = Integer.MAX_VALUE;
            hi[column] = Integer.MIN_VALUE;
        }
    }

    private final FloodCells cells;
    /** Null: no flood, only leftovers to take away. */
    private FloodWater water;
    /** In the order they are looked at: the first is taken off and put at the end. */
    private final Map<Long, Chunk> chunks = new LinkedHashMap<>();
    private int column;
    private final BitSet fill = new BitSet();
    private double surface;
    private int bed;
    private int left;

    public FloodWriter(FloodCells cells, FloodWater water) {
        this.cells = cells;
        this.water = water;
    }

    /** Other water from now on; null when there is none any more: chunks are then forgotten once they are dry. */
    public void show(FloodWater water) {
        this.water = water;
    }

    /** Whether there is nothing to do: no flood and no chunk with flood water in it. */
    public boolean idle() {
        return water == null && chunks.isEmpty();
    }

    /** A chunk may be written from now on. */
    public void load(int chunkX, int chunkZ) {
        chunks.putIfAbsent(key(chunkX, chunkZ), new Chunk(chunkX, chunkZ));
    }

    /** Flood water that is in a chunk already, from before it was unloaded. Call {@link #load} first. */
    public void found(int x, int y, int z) {
        chunks.get(key(x >> 4, z >> 4)).include(column(x, z), y);
    }

    /** The chunk goes away with the water in it. */
    public void unload(int chunkX, int chunkZ) {
        Map.Entry<Long, Chunk> first = chunks.isEmpty() ? null : chunks.entrySet().iterator().next();
        if (first != null && first.getKey() == key(chunkX, chunkZ)) column = 0;
        chunks.remove(key(chunkX, chunkZ));
    }

    /** Whether no loaded chunk holds flood water. */
    public boolean dry() {
        return chunks.values().stream().allMatch(c -> c.held == 0);
    }

    /** Brings blocks closer to the water: at most {@code budget} changes, and at most {@code looks} columns looked at. Returns the changes. */
    public int tick(int budget, int looks) {
        left = budget;
        int skipped = 0;
        while (left > 0 && looks-- > 0 && skipped < chunks.size()) {
            Chunk c = chunks.values().iterator().next();
            if (water == null && c.held == 0) {
                unload(c.x, c.z);
                continue;
            }
            if (!cells.ready(c.x, c.z) || c.held == 0 && !water.reaches(c.x, c.z)) {
                skipped++;
                next(c);
                continue;
            }
            skipped = 0;
            if (!settle(c, column)) break; // out of budget: goes on here next tick
            if (++column == 256) next(c);
        }
        return budget - left;
    }

    private void next(Chunk c) {
        column = 0;
        chunks.remove(key(c.x, c.z));
        chunks.put(key(c.x, c.z), c);
    }

    /** One column. False if the budget ran out before it was done. */
    private boolean settle(Chunk c, int column) {
        int x = c.x << 4 | column & 15, z = c.z << 4 | column >> 4;
        double depth = water == null ? 0 : water.depth(x, z);
        boolean wet = depth > FILM; // not for NaN either
        if (!wet && c.hi[column] < c.lo[column]) return true;
        double ground = wet ? water.ground(x, z) : 0;
        surface = wet ? ground + depth : Double.NEGATIVE_INFINITY;
        bed = (int) Math.floor(ground + 1e-6);

        // What is too high goes first, from the top, so that water sinks.
        for (int y = c.hi[column]; y >= c.lo[column]; y--) {
            int have = cells.get(x, y, z);
            if (have <= 0) continue;
            int want = eighths(y, have, wet);
            if (want < have && !put(x, y, z, want)) return false;
        }
        if (wet && !rise(c, column, x, z)) return false;
        shrink(c, column, x, z);
        return true;
    }

    private boolean rise(Chunk c, int column, int x, int z) {
        int top = (int) Math.ceil(surface) - 1, bottom = bed - BELOW, sky = cells.skyFrom(x, z);
        top = Math.max(top, bed);
        fill.clear();
        boolean above = false;
        for (int y = top; y >= bottom; y--) {
            int have = cells.get(x, y, z);
            if (have == FloodCells.CLOSED) {
                above = false;
                continue;
            }
            above = above || have > 0 || y >= sky || beside(x, y, z);
            if (above && eighths(y, have, true) > have) fill.set(y - bottom);
        }
        // From the bottom, so that water never hangs in the air when the budget runs out.
        for (int i = fill.nextSetBit(0); i >= 0; i = fill.nextSetBit(i + 1)) {
            int y = bottom + i;
            if (!put(x, y, z, eighths(y, cells.get(x, y, z), true))) return false;
            c.include(column, y);
        }
        return true;
    }

    private boolean beside(int x, int y, int z) {
        return cells.get(x - 1, y, z) > 0 || cells.get(x + 1, y, z) > 0 || cells.get(x, y, z - 1) > 0 || cells.get(x, y, z + 1) > 0;
    }

    /** Height the water at y should have, given what it has. */
    private int eighths(int y, int have, boolean wet) {
        if (!wet) return 0;
        double v = (surface - y) * 8;
        if (v >= 8) return 8;
        int want = have > 0 && Math.abs(v - have) < SLACK ? have : (int) Math.max(0, Math.round(v));
        return want == 0 && y == bed ? 1 : want;
    }

    private boolean put(int x, int y, int z, int eighths) {
        if (left == 0) return false;
        cells.put(x, y, z, eighths);
        left--;
        return true;
    }

    /** Forgets heights that hold no flood water any more, also where somebody else took it away. */
    private void shrink(Chunk c, int column, int x, int z) {
        int lo = c.lo[column], hi = c.hi[column];
        while (lo <= hi && cells.get(x, hi, z) <= 0) hi--;
        while (lo <= hi && cells.get(x, lo, z) <= 0) lo++;
        if (hi < lo) {
            c.none(column);
        } else {
            c.lo[column] = lo;
            c.hi[column] = hi;
        }
    }

    private static int column(int x, int z) {
        return (z & 15) << 4 | x & 15;
    }

    private static long key(int chunkX, int chunkZ) {
        return (long) chunkX << 32 | chunkZ & 0xffffffffL;
    }
}
