package com.earthterrain.gen.structure;

import com.earthterrain.gen.underground.OreHeights;

/**
 * The numbers behind {@link StructureFit}: when a structure sits well, and how far to move one that doesn't. No
 * structure or mod is named here. Plain Java, for tests.
 */
public final class StructureRules {
    private StructureRules() {}

    /** Most a level piece may stand above or below the ground at a corner; {@link StructurePads} makes up for it. */
    public static final int MOST_OFF = 7;
    /** The same for structures that ask for no ground of their own (terrain_adaptation none), which nothing evens out. */
    public static final int MOST_OFF_BARE = 4;
    /** Ground kept over the pieces of a structure that belongs underground. */
    public static final int COVER = 8;
    /** Rock kept between a structure and the world's floor. */
    public static final int FLOOR = 8;
    /** How far a structure of the sea floor may stand above the floor before it is let down. */
    public static final int MOST_ABOVE_SEA_FLOOR = 6;
    /** Most the sea floor under such a structure may rise and fall. */
    public static final int MOST_SEA_DROP = 24;
    public static final int CANNOT = Integer.MIN_VALUE;

    /** Whether level pieces off the ground by up to {@code hang} above and {@code bury} below can stay. */
    public static boolean levelEnough(int hang, int bury, boolean adapts) {
        int most = adapts ? MOST_OFF : MOST_OFF_BARE;
        return hang <= most && bury <= most;
    }

    /**
     * Whether ground with this much between its lowest and highest corner carries a building {@code span} blocks across
     * that finds its height by itself (temples, huts, igloos, mansions): 5 blocks for small ones, a quarter of the
     * span for large ones.
     */
    public static boolean flatEnough(int drop, int span) {
        return drop <= Math.max(5, span / 4);
    }

    /**
     * How far to move an underground structure down (0 or less) so it doesn't stick out of the ground or hang in a sea.
     *
     * @param over most any piece's top rises above the ground over it (negative: how deep it lies)
     * @param bottom lowest block
     * @return the move, or {@link #CANNOT} if the world isn't deep enough here
     */
    public static int sink(int over, int bottom, int minY) {
        int down = Math.max(0, over + COVER);
        return bottom - down < minY + FLOOR ? CANNOT : -down;
    }

    /**
     * Moves an underground structure clear of the underground rivers that cross it (G1.6.4.1): further down if that is possible, else up.
     *
     * @param pieces for each piece a river passes over or under: its lowest and highest block, then the river's there
     * @param round blocks kept between them
     * @param dy the move it needs anyway; the answer lies in {@code least}..{@code most}
     * @return the move, or {@link #CANNOT}
     */
    public static int clear(java.util.List<int[]> pieces, int round, int dy, int least, int most) {
        for (int way = -1; way <= 1; way += 2) {
            int at = dy;
            boolean again = true;
            while (again && at >= least && at <= most) {
                again = false;
                for (int[] p : pieces) {
                    if (p[0] + at - round > p[3] || p[1] + at + round < p[2]) continue;
                    at = way < 0 ? p[2] - round - 1 - p[1] : p[3] + round + 1 - p[0];
                    again = true;
                }
            }
            if (at >= least && at <= most) return at;
        }
        return CANNOT;
    }

    /** Move for a structure of the sea made for a fixed height, so it stands on the sea floor: 0 if it is low enough, {@link #CANNOT} on a steep floor. */
    public static int toSeaFloor(int bottom, int floorLow, int floorHigh) {
        if (bottom - floorHigh <= MOST_ABOVE_SEA_FLOOR) return 0;
        if (floorHigh - floorLow > MOST_SEA_DROP) return CANNOT;
        return (floorLow + floorHigh) / 2 + 1 - bottom;
    }

    /**
     * World height for a structure's start height read against a vanilla world: below 0 the depths are stretched as for
     * ores, so a structure of vanilla's deepslate can be anywhere in ours; the rest stays.
     */
    public static int startHeight(OreHeights h, int vanillaY, double u) {
        return vanillaY < OreHeights.VANILLA_MIN || vanillaY >= 0 ? vanillaY : h.pick(vanillaY, u);
    }

    /**
     * Chunk moves to try when a structure doesn't sit well in its own chunk: all within {@code most} chunks, nearest
     * first, the start of the round chosen by {@code turn} so no direction is favoured.
     */
    public static int[][] nearby(int most, int turn) {
        int[][] out = new int[8 * most][];
        int[][] dirs = {{1, 0}, {1, 1}, {0, 1}, {-1, 1}, {-1, 0}, {-1, -1}, {0, -1}, {1, -1}};
        for (int r = 1; r <= most; r++) {
            for (int d = 0; d < 8; d++) {
                int[] v = dirs[(d + turn & 7)];
                out[8 * (r - 1) + d] = new int[]{v[0] * r, v[1] * r};
            }
        }
        return out;
    }
}
