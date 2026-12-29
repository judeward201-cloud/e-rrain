package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.Falls;
import com.earthterrain.gen.core.Grid;
import com.earthterrain.gen.core.RockField;

/**
 * Hollows behind waterfalls (G1.9.15.2.9). Spray and the churning pool wear back the soft rock under a fall's hard lip, while the lip
 * itself still carries the stream: a player can walk in behind the falling water. Nothing is placed: the hollow starts under the
 * lowest hard block of the lip, goes deeper the taller the fall and the softer the rock is beside the lip's, and where that makes less than a
 * hollow of {@link #LEAST} by {@link #LOW} blocks, or no roof of {@link #ROOF} blocks stays under the stream, there is none.
 *
 * <p>The floor is level with the pool's water, so it is dry and the pool keeps its edge. Like a sea cave it is a gap under
 * {@link ColumnSampler.Column#roofLo}: the top of the column, and with it the height map, stays the stream's bed.
 */
final class FallCaves {
    /** Tools and tests switch it off to compare. */
    static volatile boolean ENABLED = true;

    /** Least depth behind the water and height of a hollow, most depth and height, and the rock kept under the stream's bed. */
    static final int LEAST = 3, LOW = 2, DEEPEST = 7, HIGHEST = 6, ROOF = 3;
    /** Lowest fall that wears one, how many times harder the lip must be than the rock under it, and from where on that no longer counts. */
    static final double DROP = 9, CONTRAST = 1.35, FULL_CONTRAST = 2.2;
    /** Depth per block of drop beside the softest rock, and how far the hollow reaches past the stream's edge (blocks). */
    private static final double DEPTH = 0.38, ASIDE = 2;

    /** A fall's hollow: top of the floor, highest block of air at the front, depth in the middle and half-width. */
    record Cave(int floor, int top, double depth, double width) {}

    private FallCaves() {}

    /** The hollow behind a fall, or null. {@code rocks} is set to another column. */
    static Cave of(Falls.Fall f, RockField rocks) {
        double drop = f.top() - f.foot();
        if (drop < DROP) return null;
        rocks.column((int) Math.floor(f.x()), (int) Math.floor(f.z()));
        int floor = ColumnSampler.SEA_TOP + (int) Math.floor(f.foot());
        // The stream runs over the first blocks; the lip is the rock right under them.
        int lip = ColumnSampler.SEA_TOP + (int) Math.floor(f.top()) - 2;
        double hard = 0;
        for (int y = lip; y > lip - ROOF; y--) hard += rocks.blockHardness(y) / ROOF;
        int y = lip;
        while (y > floor && rocks.blockHardness(y) * CONTRAST > hard) y--;
        // Spray reaches the lower half of the face.
        int top = Math.min(y, floor + (int) Math.min(HIGHEST, 0.5 * drop));
        if (top - floor < LOW) return null;
        double soft = 0;
        for (int q = floor + 1; q <= top; q++) soft += rocks.blockHardness(q) / (top - floor);
        double depth = Math.min(DEEPEST, DEPTH * drop * Grid.clamp((hard / soft - 1) / (FULL_CONTRAST - 1), 0, 1));
        return depth < LEAST ? null : new Cave(floor, top, depth, f.halfWidth() + ASIDE);
    }

    /**
     * Highest block of air in a column, or MIN_VALUE where the hollow doesn't reach.
     *
     * @param beyond distance downstream of the fall's face (negative: behind the water)
     * @param across distance from the middle of the stream
     */
    static int air(Cave c, double beyond, double across) {
        double b = across / c.width;
        if (beyond > 0 || b >= 1) return Integer.MIN_VALUE;
        // Round at the back and the sides, lower towards the back.
        double in = -beyond / (c.depth * Math.sqrt(1 - b * b));
        if (in >= 1) return Integer.MIN_VALUE;
        return c.floor + Math.max(LOW, (int) Math.round((c.top - c.floor) * (1 - 0.6 * in * in)));
    }
}
