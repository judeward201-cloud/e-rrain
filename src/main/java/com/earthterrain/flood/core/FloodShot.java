package com.earthterrain.flood.core;

import java.util.Map;

/** The water of a {@link FloodSim} at one moment. Never changes, so any thread may read it while the simulation runs on. In blocks. */
public final class FloodShot {
    /** No water anywhere. */
    public static final FloodShot EMPTY = new FloodShot(Map.of(), 1);
    /** Parts along a tile's side for which {@link #wetPart} is kept. */
    public static final int PARTS = 8;
    /** Water thinner than this (blocks) does not count as wet. */
    private static final int WET = (int) (0.03 / FloodSim.UNIT);

    /** @param wet a bit for each of the 8 x 8 parts of the tile that has water */
    record Tile(long changed, int[] ground, int[] water, long wet) {
        static Tile of(FloodTile t) {
            int[] water = t.water.clone();
            long wet = 0;
            int part = FloodTile.N / PARTS;
            for (int k = 0; k < FloodTile.CELLS; k++) if (water[k] > WET) wet |= 1L << k / FloodTile.N / part * PARTS + k % FloodTile.N / part;
            return new Tile(t.changed, t.ground, water, wet);
        }
    }

    final Map<Long, Tile> tiles;
    private final int cell;

    FloodShot(Map<Long, Tile> tiles, float cell) {
        this.tiles = tiles;
        this.cell = (int) cell;
    }

    /** Depth of the water at block (x, z). Cells have to be whole blocks. */
    public double depth(int x, int z) {
        int cx = Math.floorDiv(x, cell), cz = Math.floorDiv(z, cell);
        Tile t = tiles.get(FloodSim.key(Math.floorDiv(cx, FloodTile.N), Math.floorDiv(cz, FloodTile.N)));
        return t == null ? 0 : t.water[in(cx, cz)] * FloodSim.UNIT;
    }

    /** Height of the ground at block (x, z), or NaN where no water has come near. */
    public double ground(int x, int z) {
        int cx = Math.floorDiv(x, cell), cz = Math.floorDiv(z, cell);
        Tile t = tiles.get(FloodSim.key(Math.floorDiv(cx, FloodTile.N), Math.floorDiv(cz, FloodTile.N)));
        return t == null ? Double.NaN : t.ground[in(cx, cz)] * FloodSim.UNIT;
    }

    /** Whether there is water in part (px, pz): squares of an eighth of a tile's side, 16 blocks for cells of 2. */
    public boolean wetPart(int px, int pz) {
        Tile t = tiles.get(FloodSim.key(Math.floorDiv(px, PARTS), Math.floorDiv(pz, PARTS)));
        return t != null && (t.wet >>> Math.floorMod(pz, PARTS) * PARTS + Math.floorMod(px, PARTS) & 1) != 0;
    }

    private static int in(int cx, int cz) {
        return Math.floorMod(cz, FloodTile.N) * FloodTile.N + Math.floorMod(cx, FloodTile.N);
    }
}
