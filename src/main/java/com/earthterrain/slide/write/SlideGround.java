package com.earthterrain.slide.write;

/** The blocks of the world, as the {@link SlideWriter} sees them. Only columns of a {@link #ready} chunk are asked for. */
public interface SlideGround {
    /** Whether the chunk is loaded, so that its blocks may change. */
    boolean ready(int chunkX, int chunkZ);

    /** Y of the highest ground block of a column: earth or rock, no plant, no trunk, nothing a player placed. */
    int top(int x, int z);

    /** Whether the column must stay as it is: a build that may not be harmed, a river or a lake. */
    boolean spared(int x, int z);

    /** Mud comes over the column: trees, plants, snow and what is too weak go. {@code hard}: it comes fast enough to smash builds. */
    void sweep(int x, int z, boolean hard);

    /** Takes the ground above {@code y} away, and returns how many blocks of ground that were. */
    int cut(int x, int z, int y);

    /** Fills the column with rubble up to {@code y}, and returns how many blocks were put down. */
    int fill(int x, int z, int y);

    /** The top block becomes rubble: mud lies here, but not a block deep. */
    void churn(int x, int z);

    /** Lays a felled trunk on the rubble from here along x or z, if there is one left and it lies even. */
    void trunk(int x, int z, boolean alongX);

    /** Blocks changed since this was last asked. */
    int changed();
}
