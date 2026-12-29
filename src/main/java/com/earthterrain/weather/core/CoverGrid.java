package com.earthterrain.weather.core;

import java.util.Arrays;

/**
 * Heights of the highest solid thing over a square of 256 x 256 blocks round the player, a chunk at a time, in an array that wraps around: a
 * chunk keeps its place wherever the player goes. No Minecraft classes. {@code client.CoverMap} fills it and hands it to the shaders.
 */
public final class CoverGrid {
    public static final int CHUNKS = 16, SIZE = CHUNKS * 16;
    /** Nothing above, and not looked at yet: that counts as covered, so a cave doesn't darken for a moment after a jump. */
    public static final float OPEN = -1e4f, UNKNOWN = 1e4f;

    /** The world, as far as this class needs it. */
    public interface World {
        boolean loaded(int chunkX, int chunkZ);
        /** Writes the 256 heights of a chunk, x first. */
        void read(int chunkX, int chunkZ, float[] to);
    }

    private static final int NOTHING = 0, WAITING = 1, KNOWN = 2;
    private final int[] ownerX = new int[CHUNKS * CHUNKS], ownerZ = new int[CHUNKS * CHUNKS];
    private final byte[] state = new byte[CHUNKS * CHUNKS];
    private final boolean[] changed = new boolean[CHUNKS * CHUNKS];
    private final float[][] heights = new float[CHUNKS * CHUNKS][256];
    private int turn;

    public CoverGrid() {
        reset();
    }

    public void reset() {
        for (float[] h : heights) Arrays.fill(h, OPEN);
        Arrays.fill(state, (byte) NOTHING);
        Arrays.fill(changed, true);
    }

    /**
     * Follows the player and reads some chunks.
     *
     * @param fresh how many chunks that are new here may be read
     * @param again how many known ones are read again, in turn, because blocks change
     */
    public void update(int centreX, int centreZ, World world, int fresh, int again) {
        for (int j = 0; j < CHUNKS; j++) for (int i = 0; i < CHUNKS; i++) {
            int x = centreX - CHUNKS / 2 + i, z = centreZ - CHUNKS / 2 + j, s = slot(x, z);
            boolean same = state[s] != NOTHING && ownerX[s] == x && ownerZ[s] == z, there = world.loaded(x, z);
            if (there && !same) {
                ownerX[s] = x;
                ownerZ[s] = z;
                fill(s, UNKNOWN, WAITING);
            } else if (!there && state[s] != NOTHING) fill(s, OPEN, NOTHING);
        }
        // Nearest first.
        for (int ring = 0; ring <= CHUNKS / 2 && fresh > 0; ring++) for (int j = -ring; j <= ring; j++) for (int i = -ring; i <= ring; i++) {
            if (Math.max(Math.abs(i), Math.abs(j)) != ring || i == CHUNKS / 2 || j == CHUNKS / 2 || fresh == 0) continue;
            int s = slot(centreX + i, centreZ + j);
            if (state[s] == WAITING) {
                read(s, world);
                fresh--;
            }
        }
        for (int k = 0; k < again; k++) {
            turn = (turn + 1) % state.length;
            if (state[turn] == KNOWN) read(turn, world);
        }
    }

    private void fill(int s, float height, int to) {
        Arrays.fill(heights[s], height);
        state[s] = (byte) to;
        changed[s] = true;
    }

    private final float[] spare = new float[256];

    private void read(int s, World world) {
        world.read(ownerX[s], ownerZ[s], spare);
        if (state[s] == KNOWN && Arrays.equals(spare, heights[s])) return;
        System.arraycopy(spare, 0, heights[s], 0, 256);
        state[s] = KNOWN;
        changed[s] = true;
    }

    /** Which place in the square a chunk has: x + z * CHUNKS. */
    public static int slot(int chunkX, int chunkZ) {
        return Math.floorMod(chunkZ, CHUNKS) * CHUNKS + Math.floorMod(chunkX, CHUNKS);
    }

    /** The heights of a place if they changed since the last call, else null. */
    public float[] takeChanged(int slot) {
        if (!changed[slot]) return null;
        changed[slot] = false;
        return heights[slot];
    }

    public float at(int x, int z) {
        return heights[slot(Math.floorDiv(x, 16), Math.floorDiv(z, 16))][Math.floorMod(z, 16) * 16 + Math.floorMod(x, 16)];
    }
}
