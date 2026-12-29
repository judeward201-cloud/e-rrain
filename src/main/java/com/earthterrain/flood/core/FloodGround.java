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
}
