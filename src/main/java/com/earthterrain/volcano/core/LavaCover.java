package com.earthterrain.volcano.core;

import java.nio.ByteBuffer;
import java.util.Arrays;

/**
 * How much of a {@link LavaFlow} is in the blocks of one chunk (G4.1.1.8), kept with the chunk. The flow runs on without the chunk; {@link #sync}
 * brings the blocks up to it whenever the chunk is loaded.
 */
public final class LavaCover {
    /** Blocks from the top of a column that are hot with it; deeper ones are rock at once, as nobody sees them. */
    static final int GLOWS = 4;
    /** The column has no ground lava may lie on (a build that is spared, water). */
    public static final int BLOCKED = Integer.MIN_VALUE;

    /** The blocks of the chunk. Heat: see {@link LavaFlow#heat}. */
    public interface Blocks {
        /** Clears a column of what burns or gets in the way, down to the ground. Y of the ground, or {@link #BLOCKED}. */
        int open(int x, int z);

        /** Lays a new block of lava. */
        void lay(int x, int y, int z, int heat);

        /** A block laid earlier cools, or gets hot again. {@code top}: nothing lies on it. */
        void turn(int x, int y, int z, int heat, boolean top);
    }

    /** The flow; higher ones are later. */
    public final long id;
    private boolean closed;
    /** Blocks laid per column, -1 if it is blocked; ground under them; heat they show. */
    private final byte[] laid = new byte[256], heat = new byte[256];
    private final short[] base = new short[256];

    public LavaCover(long id) {
        this.id = id;
    }

    /** Whether the chunk has all of this flow, cold. */
    public boolean closed() {
        return closed;
    }

    /** Changes up to about {@code budget} blocks; if it returns less, the chunk is up to date. */
    public int sync(LavaFlow f, int chunkX, int chunkZ, long now, int budget, Blocks w) {
        int done = 0;
        for (int c = 0; c < 256 && done < budget; c++) {
            int x = (chunkX << 4) + (c & 15), z = (chunkZ << 4) + (c >> 4), d = f.depth(x, z);
            if (d == 0 || laid[c] < 0) continue;
            if (laid[c] == 0) {
                int y = w.open(x, z);
                done++;
                if (y == BLOCKED) {
                    laid[c] = -1;
                    continue;
                }
                base[c] = (short) y;
            }
            f.rebase(x, z, base[c]);
            int h = f.heat(x, z, now), was = laid[c], top = Math.max(was, d);
            for (int k = Math.max(1, was - GLOWS + 1); k <= was; k++) {
                int to = k > top - GLOWS ? h : LavaFlow.ROCK;
                if (to == heat[c]) continue;
                w.turn(x, base[c] + k, z, to, k == top);
                done++;
            }
            for (int k = was + 1; k <= d; k++) {
                w.lay(x, base[c] + k, z, k > d - GLOWS ? h : LavaFlow.ROCK);
                done++;
            }
            laid[c] = (byte) top;
            heat[c] = (byte) h;
        }
        return done;
    }

    /** Closes the chunk if all is laid and cold. */
    public boolean close(LavaFlow f, int chunkX, int chunkZ) {
        for (int c = 0; c < 256; c++) {
            if (heat[c] != LavaFlow.ROCK || laid[c] >= 0 && laid[c] < f.depth((chunkX << 4) + (c & 15), (chunkZ << 4) + (c >> 4))) return false;
        }
        return closed = true;
    }

    public byte[] toBytes() {
        ByteBuffer b = ByteBuffer.allocate(closed ? 8 : 8 + 256 * 4).putLong(id);
        if (!closed) for (int c = 0; c < 256; c++) b.put(laid[c]).put(heat[c]).putShort(base[c]);
        return b.array();
    }

    public static LavaCover fromBytes(byte[] bytes) {
        ByteBuffer b = ByteBuffer.wrap(bytes);
        LavaCover l = new LavaCover(b.remaining() < 8 ? 0 : b.getLong());
        l.closed = b.remaining() < 256 * 4;
        if (!l.closed) for (int c = 0; c < 256; c++) {
            l.laid[c] = b.get();
            l.heat[c] = b.get();
            l.base[c] = b.getShort();
        }
        return l;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof LavaCover l && Arrays.equals(toBytes(), l.toBytes());
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(toBytes());
    }
}
