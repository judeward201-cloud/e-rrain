package com.earthterrain.volcano.core;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;

/**
 * The water of a crater lake that sinks while the volcano is restless (G4.1.1.22), with the stream that runs out of it as far as that would stand open. Worked out
 * from the land as it was made; {@link Restless#sunk} says how far down it is.
 */
public final class CraterLake {
    /** Water as the land was made with. */
    public interface Water {
        /** Y of the highest water block at x, z, or {@link Integer#MIN_VALUE} if it is dry. */
        int top(int x, int z);

        /** Blocks of water one over the other from there down. */
        int depth(int x, int z);
    }

    public static final CraterLake NONE = new CraterLake(0, 0, Map.of());
    /** Largest lake that is changed, columns. */
    static final int LARGEST = 300_000;

    /** Y of the lake's highest water, and the most blocks it can sink: fewer where a flat stream would have to run dry for long. */
    public final int top, most;
    /** By chunk ({@link PyroFlow#key}), for each column (z * 16 + x): 0, or 1 + 2 * how far its water stands under the top + 8 * how deep it is, at most {@link Restless#SINKS}. */
    public final Map<Long, byte[]> columns;

    private CraterLake(int top, int most, Map<Long, byte[]> columns) {
        this.top = top;
        this.most = most;
        this.columns = columns;
    }

    public boolean has(int x, int z) {
        byte[] b = columns.get(PyroFlow.key(x >> 4, z >> 4));
        return b != null && b[(z & 15) * 16 + (x & 15)] != 0;
    }

    /** Whether the land has water of the lake at a height in a column (its number in {@link #columns}) that could sink away. */
    public boolean wet(int column, int y) {
        int own = top - (column >> 1 & 3);
        return column != 0 && y <= own && y > own - (column >> 3) && y > top - most;
    }

    /** The lake in the crater round x, z, or {@link #NONE}. */
    public static CraterLake of(int x, int z, double crater, Water w) {
        int sx = x, sz = z, top = w.top(x, z);
        // The middle may be an island.
        search:
        for (int r = 8; top == Integer.MIN_VALUE && r < 0.8 * crater; r += 8) for (int k = 0; k < 16; k++) {
            sx = x + (int) Math.round(r * Math.cos(k * Math.PI / 8));
            sz = z + (int) Math.round(r * Math.sin(k * Math.PI / 8));
            top = w.top(sx, sz);
            if (top != Integer.MIN_VALUE) break search;
        }
        if (top == Integer.MIN_VALUE) return NONE;
        for (int most = Restless.SINKS; most > 0; most--) {
            Map<Long, byte[]> c = body(sx, sz, x, z, top, most, 1.5 * crater, w);
            if (c != null) return new CraterLake(top, most, c);
        }
        return NONE;
    }

    /** All water that hangs together and stands less than {@code most} under the top; null if it goes on past {@code reach}. */
    private static Map<Long, byte[]> body(int sx, int sz, int x0, int z0, int top, int most, double reach, Water w) {
        Map<Long, byte[]> out = new HashMap<>();
        ArrayDeque<int[]> open = new ArrayDeque<>();
        open.add(new int[]{sx, sz});
        int n = 0;
        while (!open.isEmpty()) {
            int[] p = open.poll();
            int t = w.top(p[0], p[1]);
            if (t == Integer.MIN_VALUE || t > top || t <= top - most) continue;
            byte[] b = out.computeIfAbsent(PyroFlow.key(p[0] >> 4, p[1] >> 4), k -> new byte[256]);
            int c = (p[1] & 15) * 16 + (p[0] & 15);
            if (b[c] != 0) continue;
            if (Math.hypot(p[0] - x0, p[1] - z0) > reach || ++n > LARGEST) return null;
            b[c] = (byte) (1 | top - t << 1 | Math.min(Restless.SINKS, Math.max(1, w.depth(p[0], p[1]))) << 3);
            for (int d = 0; d < 4; d++) open.add(new int[]{p[0] + (d == 0 ? 1 : d == 1 ? -1 : 0), p[1] + (d == 2 ? 1 : d == 3 ? -1 : 0)});
        }
        return out;
    }
}
