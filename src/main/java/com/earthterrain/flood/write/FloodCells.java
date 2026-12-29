package com.earthterrain.flood.write;

/** The blocks of the world as the {@link FloodWriter} sees them. */
public interface FloodCells {
    /** Air: water may go here. */
    int OPEN = 0;
    /** Anything else that is not the flood's: ground, builds, plants, any other water; also where nothing is loaded. */
    int CLOSED = -1;

    /** {@link #OPEN}, {@link #CLOSED}, or the height of the flood water there, 1 to 8 eighths of a block. */
    int get(int x, int y, int z);

    /** Sets flood water of this height, 0 for air. Only called where {@link #get} is not {@link #CLOSED}. */
    void put(int x, int y, int z, int eighths);

    /** The lowest height from which the column is open to the sky. */
    int skyFrom(int x, int z);

    /** Whether the chunk can be read and changed right now. */
    boolean ready(int chunkX, int chunkZ);
}
