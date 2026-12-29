package com.earthterrain.client.falls;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Waterfalls read from blocks (G1.9.15.2.11): columns of falling water, grouped into falls, and how strong each is.
 * Plain Java, no Minecraft, so it can be tested. {@link FallEffects} feeds it.
 */
public final class Falls {
    /** Blocks the water drops, the lip block included; lower steps are rapids. */
    static final int MIN_HEIGHT = 4;
    /** More columns than this are left out (a drained ocean is not a waterfall). */
    static final int MAX_COLUMNS = 4096;
    /** Sound is never heard further than this, so nothing further needs to be searched. */
    static final int MAX_RANGE = 192;

    private Falls() {}

    /** One block column of falling water: from {@code top} down to {@code bottom}, both falling water. */
    record Column(int x, int z, int top, int bottom) {
        /** The lip (flowing water, not falling yet) counts too. */
        int height() { return top - bottom + 2; }
    }

    /** Whether a fall can end on the block at this place: a pool or the ground, not air it is still falling through. */
    interface Foot { boolean at(int x, int y, int z); }

    /** Collects the falling-water blocks of one chunk, which must come from the top down within each column. */
    static final class ChunkColumns {
        private final int[] top = new int[256], bottom = new int[256];
        private final int chunkX, chunkZ;
        private final Foot foot;
        private final List<Column> out = new ArrayList<>();

        ChunkColumns(int chunkX, int chunkZ, Foot foot) {
            this.chunkX = chunkX;
            this.chunkZ = chunkZ;
            this.foot = foot;
            Arrays.fill(top, Integer.MIN_VALUE);
        }

        /** x and z within the chunk, 0..15. */
        void falling(int x, int y, int z) {
            int i = z << 4 | x;
            if (top[i] != Integer.MIN_VALUE && y == bottom[i] - 1) { bottom[i] = y; return; }
            close(i);
            top[i] = bottom[i] = y;
        }

        List<Column> finish() {
            for (int i = 0; i < 256; i++) close(i);
            return out;
        }

        private void close(int i) {
            if (top[i] == Integer.MIN_VALUE) return;
            Column c = new Column((chunkX << 4) + (i & 15), (chunkZ << 4) + (i >> 4), top[i], bottom[i]);
            if (c.height() >= MIN_HEIGHT && foot.at(c.x, c.bottom - 1, c.z)) out.add(c);
            top[i] = Integer.MIN_VALUE;
        }
    }

    /** A waterfall: its columns, the middle of its foot, its height and its width in blocks. */
    record Fall(List<Column> columns, double x, double y, double z, int height, int width) {
        double strength() { return Falls.strength(height, width); }

        double distance(double px, double py, double pz) {
            double dx = px - x, dy = py - y, dz = pz - z;
            // From the edge of the water, not its middle: a wide fall is as loud along its whole width.
            return Math.max(0, Math.sqrt(dx * dx + dy * dy + dz * dz) - width / 2.0);
        }
    }

    /** Columns up to 2 blocks apart whose water overlaps in height and whose feet are nearly level are one fall. */
    static List<Fall> group(List<Column> columns) {
        List<Column> all = columns.size() > MAX_COLUMNS ? columns.subList(0, MAX_COLUMNS) : columns;
        Map<Long, List<Column>> at = new HashMap<>();
        for (Column c : all) at.computeIfAbsent(key(c.x, c.z), k -> new ArrayList<>(1)).add(c);
        List<Fall> falls = new ArrayList<>();
        ArrayDeque<Column> open = new ArrayDeque<>();
        for (Column first : all) {
            if (!take(at, first)) continue;
            List<Column> in = new ArrayList<>();
            open.add(first);
            while (!open.isEmpty()) {
                Column c = open.poll();
                in.add(c);
                for (int dz = -2; dz <= 2; dz++) for (int dx = -2; dx <= 2; dx++) {
                    List<Column> near = at.get(key(c.x + dx, c.z + dz));
                    if (near == null) continue;
                    for (int i = near.size() - 1; i >= 0; i--) {
                        Column n = near.get(i);
                        if (n.bottom <= c.top && c.bottom <= n.top && Math.abs(n.bottom - c.bottom) <= 3) { near.remove(i); open.add(n); }
                    }
                }
            }
            falls.add(fall(in));
        }
        return falls;
    }

    private static boolean take(Map<Long, List<Column>> at, Column c) {
        return at.get(key(c.x, c.z)).remove(c);
    }

    private static long key(int x, int z) { return (long) x << 32 | z & 0xffffffffL; }

    private static Fall fall(List<Column> in) {
        double x = 0, z = 0;
        int height = 0, bottom = Integer.MAX_VALUE;
        int x0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, z0 = x0, z1 = x1;
        for (Column c : in) {
            x += c.x + 0.5;
            z += c.z + 0.5;
            height = Math.max(height, c.height());
            bottom = Math.min(bottom, c.bottom);
            x0 = Math.min(x0, c.x); x1 = Math.max(x1, c.x);
            z0 = Math.min(z0, c.z); z1 = Math.max(z1, c.z);
        }
        // Never wider than there are columns: a slanting thread of water is not a wide fall.
        int width = Math.min(in.size(), Math.max(x1 - x0, z1 - z0) + 1);
        return new Fall(List.copyOf(in), x / in.size(), bottom, z / in.size(), height, width);
    }

    /** 0..1, rising smoothly with both: about 0.2 for a fall 5 high and 3 wide, 0.8 for one 25 high and 8 wide. */
    static double strength(int height, int width) {
        return 1 - Math.exp(-height * Math.sqrt(width) / 40.0);
    }

    /** How far the roar is heard, in blocks: ~35 for a small fall, ~155 for a big one. */
    static double soundRange(double strength) {
        return 12 + (MAX_RANGE - 12) * Math.pow(strength, 1.3);
    }

    /** How far the mist is drawn, in blocks. */
    static double mistRange(double strength) {
        return 24 + 104 * strength;
    }

    /** 0..1, 0 at the range and beyond, with no step there. */
    static double volume(double strength, double distance) {
        return Math.sqrt(strength) * fade(distance, soundRange(strength));
    }

    /** Big falls are deep, small ones splash. */
    static double pitch(double strength) {
        return 1.3 - 0.7 * strength;
    }

    /** How many times larger the puffs of a wide fall are: they cover its whole width with no more of them. */
    static double mistSize(int width) {
        return Math.clamp(Math.sqrt(width / 14.0), 1, 3);
    }

    /** Mist puffs per tick, before the particle setting. */
    static double mistRate(double strength, double distance) {
        return 8 * strength * fade(distance, mistRange(strength));
    }

    private static double fade(double distance, double range) {
        double f = Math.max(0, 1 - distance / range);
        return f * f;
    }
}
