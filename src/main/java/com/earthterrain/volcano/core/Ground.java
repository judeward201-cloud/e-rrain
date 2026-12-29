package com.earthterrain.volcano.core;

/** The land a lava flow runs over, by block column, without the lava of that flow itself. */
public interface Ground {
    enum Kind {
        /** Natural ground: lava may lie on it. */
        OPEN,
        /** Wide river, lake or sea: lava hardens where it meets it and never fills it, so none is dammed. */
        WATER,
        /** Something lava may not replace or bury, such as a player's build. */
        WALL,
        /** Not known yet: the flow waits. */
        UNKNOWN
    }

    Kind kind(int x, int z);

    /** Y of the highest solid block; asked for OPEN columns only. */
    int height(int x, int z);

    /** Blocks of water in an OPEN column that the first lava hardens in, up to its {@link #height}: a small stream, or the shore of a wide water. */
    default int water(int x, int z) {
        return 0;
    }
}
