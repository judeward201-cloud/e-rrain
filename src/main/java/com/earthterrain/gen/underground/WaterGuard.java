package com.earthterrain.gen.underground;

import com.earthterrain.gen.chunk.ColumnSampler;

/**
 * How high caves may reach, per column of a chunk (G1.6.1.1): {@link #GROUND} blocks stay over every cave, and
 * {@link #BED} blocks under a river, lake or sea bed. Each column also answers for the ground and water up to
 * {@link #BESIDE} blocks to its side, so caves don't break out of cliffs or into a channel from the side.
 *
 * <p>A column looks at itself, at every fourth column around it (coordinates divisible by {@link #STEP}) and, as a
 * channel a few blocks wide can lie between those, at blocks along the middle of narrow rivers (G1.9.13) and of
 * rivers with a steep bed (G1.6.1.10), and at every sea cave (G1.7.2.1.2). Dry columns a few blocks from water count as its bed too. That set depends only on world coordinates, so two chunks agree along their border.
 */
public final class WaterGuard {
    public static final int GROUND = 10, BED = 12, BESIDE = 8;
    private static final int STEP = 4; // sampling a column is slow; 2 cost three times as much per chunk
    /**
     * Water that was looked at counts this far: the shore lies up to {@code STEP - 1} blocks nearer than the first
     * looked-at block in the water, so with {@link #BESIDE} a cave could come within 6 blocks of a wide river.
     */
    private static final int WET_BESIDE = BESIDE + STEP - 1;
    /** Rivers with a smaller half-width can slip through the lattice (ragged banks draw them down to ~0.6 of it). */
    private static final double NARROW = 4;
    /** Most a bed is taken to drop between a looked-at block in the water and the blocks around it. */
    private static final int DEEPER = 6;

    private WaterGuard() {}

    /** Highest removable block over a column with this solid top. */
    static int limit(int surfaceY, boolean wet) {
        return surfaceY - (wet ? BED : GROUND);
    }

    /** As {@link #limit}, but with the ground rule lifted (cave entrances, G1.6.1.2): only water limits. */
    public static int waterLimit(int surfaceY, boolean wet) {
        return wet ? surfaceY - BED : Integer.MAX_VALUE / 2;
    }

    /**
     * Highest removable y for each column (dz * 16 + dx) of the chunk at (x0, z0).
     *
     * @param top the solid top of the chunk's own columns, and {@code wet} whether water stands on it
     * @param ground false lifts the ground rule: only the water rule ({@link #waterLimit})
     */
    public static int[] ceilings(ColumnSampler cs, int x0, int z0, int[] top, boolean[] wet, boolean ground) {
        Looked l = (Looked) cs.guardLooked;
        if (l == null || l.x0 != x0 || l.z0 != z0) {
            cs.prepareRivers(x0 - WET_BESIDE, z0 - WET_BESIDE, x0 + 15 + WET_BESIDE, z0 + 15 + WET_BESIDE);
            ColumnSampler.Column c = new ColumnSampler.Column();
            cs.guardLooked = l = new Looked(x0, z0, around(cs, (x, z) -> {
                cs.sample(x, z, c);
                return c;
            }, x0, z0));
        }
        return limits(l.at, top, wet, ground);
    }

    /** What {@link #around} found for a chunk: entrances, caves and the biomes' carvers ask for the same columns one after another (G5.2.12). */
    private record Looked(int x0, int z0, int[] at) {}

    /** Where {@link #ceilings} gets its columns from; the one it gave last may change with the next. */
    interface Columns {
        ColumnSampler.Column at(int x, int z);
    }

    /** As the other, with the columns from {@code from} and the rivers {@code cs} has collected, which have to reach round the chunk. */
    static int[] ceilings(ColumnSampler cs, Columns from, int x0, int z0, int[] top, boolean[] wet, boolean ground) {
        return limits(around(cs, from, x0, z0), top, wet, ground);
    }

    /** Values kept of a column: dx, dz, its limit if only water counts and its reach then, its limit if the ground counts too and its reach then. */
    private static final int KEPT = 6;

    /** All columns a chunk's limits depend on, {@link #KEPT} values each. */
    private static int[] around(ColumnSampler cs, Columns from, int x0, int z0) {
        int side = (15 + WET_BESIDE + BESIDE) / STEP + 1, n = 0;
        int[] out = new int[KEPT * side * side];
        for (int dz = -BESIDE; dz <= 15 + WET_BESIDE; dz += STEP) {
            for (int dx = -BESIDE; dx <= 15 + WET_BESIDE; dx += STEP) n = look(from.at(x0 + dx, z0 + dz), dx, dz, out, n);
        }
        int[] river = cs.narrowRiverBlocks(x0 - WET_BESIDE, z0 - WET_BESIDE, x0 + 15 + WET_BESIDE, z0 + 15 + WET_BESIDE, NARROW, STEP);
        int[] sea = cs.seaCaveBlocks(x0 - WET_BESIDE, z0 - WET_BESIDE, x0 + 15 + WET_BESIDE, z0 + 15 + WET_BESIDE);
        out = java.util.Arrays.copyOf(out, n + KEPT * (river.length + sea.length) / 2);
        for (int[] at : new int[][]{river, sea}) for (int k = 0; k < at.length; k += 2) n = look(from.at(at[k], at[k + 1]), at[k] - x0, at[k + 1] - z0, out, n);
        return out;
    }

    private static int[] limits(int[] around, int[] top, boolean[] wet, boolean ground) {
        int[] out = new int[256];
        for (int i = 0; i < 256; i++) out[i] = ground ? limit(top[i], wet[i]) : waterLimit(top[i], wet[i]);
        for (int k = 0; k < around.length; k += KEPT) {
            int dx = around[k], dz = around[k + 1], lim = around[ground ? k + 4 : k + 2], reach = around[ground ? k + 5 : k + 3];
            if (lim == Integer.MAX_VALUE) continue;
            for (int z = Math.max(0, dz - reach); z <= Math.min(15, dz + reach); z++) {
                for (int x = Math.max(0, dx - reach); x <= Math.min(15, dx + reach); x++) {
                    if (lim < out[z * 16 + x]) out[z * 16 + x] = lim;
                }
            }
        }
        return out;
    }

    /** Keeps the ground rule under overhangs and where they grow from (G1.9.8), so carvers opening at the surface leave none in the air. */
    public static int[] keepLips(ColumnSampler cs, int x0, int z0, int[] ground, int[] limits) {
        for (int i = 0; i < 256; i++) if (cs.holdsLip(x0 + (i & 15), z0 + (i >> 4))) limits[i] = Math.min(limits[i], limit(ground[i], false));
        return limits;
    }

    /** The limits that {@code c}, the column at (dx, dz), sets for the columns around it. */
    private static int look(ColumnSampler.Column c, int dx, int dz, int[] out, int n) {
        int t = c.groundY(); // under an overhang, not its top (G1.9.8)
        boolean w = c.waterTop > t || c.seaCave; // a sea cave's floor is under water
        // The middle of a channel may be a few blocks away and deeper than here (G1.6.1.10).
        if (w && c.channelBed < t) t = Math.max(t - DEEPER, c.channelBed);
        out[n] = dx;
        out[n + 1] = dz;
        for (int k = 0; k < 2; k++) {
            int lim = w || k == 1 ? limit(t, w) : Integer.MAX_VALUE, reach = w ? WET_BESIDE : BESIDE;
            if (!w && c.waterBeside != Integer.MIN_VALUE) {
                // Dry, but water lies within a few blocks: a tip of it may be between the looked-at blocks (G1.6.1.10).
                lim = Math.min(lim, Math.min(t, c.waterBeside) - BED);
                reach = WET_BESIDE;
            }
            out[n + 2 + 2 * k] = lim;
            out[n + 3 + 2 * k] = reach;
        }
        return n + KEPT;
    }

    /** Patches of {@link #OPEN_CELL} blocks where the biomes' carvers may open at the surface, a share {@link #OPEN_SHARE}. */
    static final int OPEN_CELL = 64;
    static final double OPEN_SHARE = 0.35;

    /** Whether the chunk at (x0, z0) lies in an open patch; whole chunks, so a function of world position only. */
    public static boolean opens(long seed, int x0, int z0) {
        long h = seed ^ 0x5DEECE66DL;
        h ^= Math.floorDiv(x0, OPEN_CELL) * 0x9E3779B97F4A7C15L;
        h ^= Math.floorDiv(z0, OPEN_CELL) * 0xC2B2AE3D27D4EB4FL;
        h ^= h >>> 31; h *= 0xBF58476D1CE4E5B9L; h ^= h >>> 29; h *= 0x94D049BB133111EBL; h ^= h >>> 32;
        return (h >>> 11) * 0x1.0p-53 < OPEN_SHARE;
    }
}
