package com.earthterrain.flood.core;

/** The ground water flows over, asked for one tile at a time when water first reaches it. */
@FunctionalInterface
public interface FloodGround {
    /**
     * Fills in the ground of a tile: {@code out[j * TILE + i]} is the height in blocks of cell (tx * TILE + i, tz * TILE + j).
     * Standing water of the world (rivers, lakes) counts as ground: the flood lies on top of it.
     *
     * @return false when the ground is not known yet: the tile's edge is a wall for now, and it is asked for again next step
     */
    boolean fill(int tx, int tz, float[] out);

    /**
     * Levels the water of a tile is held at (the sea, which takes what arrives), NaN in cells that are free; null when none is held.
     * Asked right after {@link #fill} said yes.
     */
    default float[] held(int tx, int tz) {
        return null;
    }

    /**
     * Depth in blocks of the river that runs under the flood in each cell of a tile, 0 where there is none; null when the tile has no river.
     * Asked right after {@link #fill} said yes.
     */
    default float[] river(int tx, int tz) {
        return null;
    }
}
