package com.earthterrain.flood.write;

/** The water a flood should show, one column of blocks at a time. The simulation answers this. */
public interface FloodWater {
    /** Depth of the water over the ground, in blocks; 0 or less where it is dry. */
    double depth(int x, int z);

    /** Height of the ground the depth is counted from. Only asked where there is water. */
    double ground(int x, int z);

    /** False if no column of this chunk has water: it is then only looked at while there is flood water left to take away. */
    default boolean reaches(int chunkX, int chunkZ) {
        return true;
    }
}
