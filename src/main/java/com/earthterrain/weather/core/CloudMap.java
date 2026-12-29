package com.earthterrain.weather.core;

/**
 * The clouds around a point as a picture: one texel per column, for the volumetric clouds. Pattern space wraps around
 * the map, so a column keeps its texel wherever the player goes. Heights are relative to the cloud base.
 */
public final class CloudMap {
    /** Texels per side and blocks per texel: covers 4,096 blocks each way. */
    public static final int SIZE = 512, CELL = 16, SPAN = SIZE * CELL;
    /** Height of the anvil's top above the cloud base. */
    public static final double ANVIL_TOP = CloudShape.TOWER + CloudShape.ANVIL;

    private CloudMap() {}

    /**
     * Four half floats per column: underside, thickness, thickness of the anvil, brightness of the underside.
     *
     * @return the highest top above the cloud base, 0 for a clear sky
     */
    public static double fill(CloudMesher.State s, short[] out) {
        if (out.length != SIZE * SIZE * 4) throw new IllegalArgumentException("cloud map size");
        CloudShape.Weather w = new CloudShape.Weather();
        CloudShape.Column c = new CloudShape.Column();
        int ci = Math.floorDiv(s.x(), CELL) - SIZE / 2, cj = Math.floorDiv(s.z(), CELL) - SIZE / 2;
        double highest = 0;
        for (int j = cj; j < cj + SIZE; j++) for (int i = ci; i < ci + SIZE; i++) {
            double x = (i + 0.5) * CELL, z = (j + 0.5) * CELL;
            s.field().at(x + s.offsetX(), z + s.offsetZ(), w);
            w.base = 0;
            CloudShape.column(x, z, w, c);
            int k = texel(i, j);
            out[k] = Float.floatToFloat16((float) c.low);
            out[k + 1] = Float.floatToFloat16((float) (c.high - c.low));
            out[k + 2] = Float.floatToFloat16((float) (c.anvilHigh - c.anvilLow));
            out[k + 3] = Float.floatToFloat16(c.under);
            highest = Math.max(highest, Math.max(c.high, c.anvilHigh));
        }
        return highest;
    }

    /** Index of column (i, j)'s first value; columns are counted in pattern space. */
    static int texel(int i, int j) {
        return (Math.floorMod(j, SIZE) * SIZE + Math.floorMod(i, SIZE)) * 4;
    }
}
