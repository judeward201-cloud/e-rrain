package com.earthterrain.flood.core;

import java.util.Arrays;

/**
 * 64 x 64 cells of a {@link FloodSim}. Heights and depths are whole numbers of {@link FloodSim#UNIT}. A tile at rest holds only its
 * ground and water; what moves is there only while it is awake.
 */
final class FloodTile {
    static final int N = FloodSim.TILE, CELLS = N * N;
    /** {@link #held} of a cell whose level is not held. */
    static final int FREE = Integer.MIN_VALUE;

    final int tx, tz;
    final int[] ground = new int[CELLS];
    int[] water = new int[CELLS];
    /** Level the water is held at (sea cells), {@link #FREE} elsewhere; null: no such cells. */
    int[] held;

    /** Everything on the faces between cells: face k lies west (u, tx) or north (v, tz) of cell k. */
    static final class Flow {
        final int[] water = new int[CELLS];
        /** Speed through the face in blocks a second, positive to the east and south. */
        final float[] u = new float[CELLS], v = new float[CELLS];
        /** Water that went through in the last step, as depth of one cell. */
        final int[] moveX = new int[CELLS], moveZ = new int[CELLS];
    }

    /** The flow now and the room for the next step's; null while the tile sleeps. */
    Flow now, next;
    /** Steps in a row in which nothing worth mentioning moved. */
    int quiet;
    /** Set by the step: the largest flow counts as movement; any water left. */
    boolean moved, wet;
    /** Fastest flow through a face (both directions added) and deepest water after the last step. */
    float fastest;
    int deepest;

    FloodTile(int tx, int tz) {
        this.tx = tx;
        this.tz = tz;
    }

    boolean awake() {
        return now != null;
    }

    void wake() {
        quiet = 0;
        if (now != null) return;
        now = new Flow();
        next = new Flow();
    }

    void sleep() {
        now = next = null;
        fastest = 0;
    }

    /** Takes over the result of the step. */
    void swap() {
        System.arraycopy(next.water, 0, water, 0, CELLS);
        Flow f = now;
        now = next;
        next = f;
    }

    void hold(int k, int level) {
        if (held == null) {
            held = new int[CELLS];
            Arrays.fill(held, FREE);
        }
        held[k] = level;
    }
}
