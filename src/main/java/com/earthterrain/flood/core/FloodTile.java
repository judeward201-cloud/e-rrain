package com.earthterrain.flood.core;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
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
    /** Never written to once a {@link FloodShot} may share it: a change puts a new array here. */
    int[] ground = new int[CELLS];
    int[] water = new int[CELLS];
    /** Depth of the river under the flood (its top is the ground), 0 elsewhere; null: no river here. */
    int[] river;
    /** Level the water is held at (sea cells), {@link #FREE} elsewhere; null: no such cells. */
    int[] held;
    /** {@link #held} is just what the ground said, so the tile can go away and come back without losing anything. */
    boolean heldByGround;
    /** {@link FloodSim#clock} at the last change of water or ground. */
    long changed;

    /** Everything on the faces between cells: face k lies west (u, tx) or north (v, tz) of cell k. */
    static final class Flow {
        /** Speed through the face in blocks a second, positive to the east and south. */
        final float[] u = new float[CELLS], v = new float[CELLS];
        /** Water that went through in the last step, as depth of one cell. */
        final int[] moveX = new int[CELLS], moveZ = new int[CELLS];
    }

    /** The flow now and the room for the next step's; null while the tile sleeps. */
    Flow now, next;
    /** The step writes the new water here. */
    int[] nextWater;
    /** Steps in a row in which nothing worth mentioning moved. */
    int quiet;
    /** Set by the step: the largest flow counts as movement; any water left. */
    boolean moved, wet;
    /** The most any cell needs of a step: speed of its water (both directions added) and of a wave on it, blocks a second. */
    float need;

    FloodTile(int tx, int tz) {
        this.tx = tx;
        this.tz = tz;
    }

    /** Nothing here is worth keeping: dry, at rest, and no level was set by hand. */
    boolean idle() {
        return !wet && !awake() && (held == null || heldByGround);
    }

    boolean awake() {
        return now != null;
    }

    void wake() {
        quiet = 0;
        if (now != null) return;
        now = new Flow();
        next = new Flow();
        nextWater = new int[CELLS];
    }

    void sleep() {
        now = next = null;
        nextWater = null;
        need = 0;
    }

    /** Takes over the result of the step. */
    void swap() {
        int[] w = water;
        water = nextWater;
        nextWater = w;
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

    /** What water this deep needs of a step: the wave speed with the margin of {@link FloodStep}'s limit. */
    static float wave(int water) {
        return (float) Math.sqrt(WAVE * water);
    }

    static final double WAVE = 2.5 * 9.81 * FloodSim.UNIT;

    // ---- saving: everything the next step reads ----

    void write(DataOutput out) throws IOException {
        out.writeInt(tx);
        out.writeInt(tz);
        out.writeByte((awake() ? 1 : 0) | (held != null ? 2 : 0) | (heldByGround ? 4 : 0) | (moved ? 8 : 0) | (wet ? 16 : 0) | (river != null ? 32 : 0));
        out.writeInt(quiet);
        out.writeFloat(need);
        ints(out, ground);
        ints(out, water);
        if (held != null) ints(out, held);
        if (river != null) ints(out, river);
        if (!awake()) return;
        floats(out, now.u);
        floats(out, now.v);
        ints(out, now.moveX);
        ints(out, now.moveZ);
    }

    static FloodTile read(DataInput in) throws IOException {
        FloodTile t = new FloodTile(in.readInt(), in.readInt());
        int flags = in.readByte();
        if ((flags & 1) != 0) t.wake();
        t.heldByGround = (flags & 4) != 0;
        t.moved = (flags & 8) != 0;
        t.wet = (flags & 16) != 0;
        t.quiet = in.readInt();
        t.need = in.readFloat();
        ints(in, t.ground);
        ints(in, t.water);
        for (int w : t.water) if (w < 0) throw new IOException("depth " + w);
        if ((flags & 2) != 0) ints(in, t.held = new int[CELLS]);
        if ((flags & 32) != 0) ints(in, t.river = new int[CELLS]);
        if (!t.awake()) return t;
        floats(in, t.now.u);
        floats(in, t.now.v);
        ints(in, t.now.moveX);
        ints(in, t.now.moveZ);
        return t;
    }

    /** The bytes of same worth lie together, which packs far better. */
    private static void ints(DataOutput out, int[] a) throws IOException {
        byte[] b = new byte[4 * CELLS];
        for (int k = 0; k < CELLS; k++) for (int n = 0; n < 4; n++) b[n * CELLS + k] = (byte) (a[k] >> 24 - 8 * n);
        out.write(b);
    }

    private static void ints(DataInput in, int[] a) throws IOException {
        byte[] b = new byte[4 * CELLS];
        in.readFully(b);
        for (int k = 0; k < CELLS; k++) for (int n = 0; n < 4; n++) a[k] = a[k] << 8 | b[n * CELLS + k] & 255;
    }

    private static void floats(DataOutput out, float[] a) throws IOException {
        int[] i = new int[CELLS];
        for (int k = 0; k < CELLS; k++) i[k] = Float.floatToRawIntBits(a[k]);
        ints(out, i);
    }

    private static void floats(DataInput in, float[] a) throws IOException {
        int[] i = new int[CELLS];
        ints(in, i);
        for (int k = 0; k < CELLS; k++) {
            a[k] = Float.intBitsToFloat(i[k]);
            if (!(Math.abs(a[k]) < 1e4f)) throw new IOException("speed " + a[k]);
        }
    }
}
