package com.earthterrain.gen.core;

/**
 * Smooth fields worked out at the corners of a world-aligned lattice and interpolated between them, with the last few
 * cells kept: neighbouring columns often lie on both sides of a cell border. Not thread-safe.
 */
final class Lattice {
    interface Node { void at(int x, int z, double[] out); }

    private static final int SIDE = 4; // a power of two
    private final int cell, fields;
    private final Node node;
    private final double[][] cells = new double[SIDE * SIDE][];
    private final int[] cellX = new int[SIDE * SIDE], cellZ = new int[SIDE * SIDE];
    private final double[] corner;

    Lattice(int cell, int fields, Node node) {
        this.cell = cell;
        this.fields = fields;
        this.node = node;
        corner = new double[fields];
    }

    void at(int x, int z, double[] out) {
        int cx = Math.floorDiv(x, cell), cz = Math.floorDiv(z, cell), slot = (cx & SIDE - 1) + SIDE * (cz & SIDE - 1);
        double[] v = cells[slot];
        if (v == null || cellX[slot] != cx || cellZ[slot] != cz) {
            if (v == null) v = cells[slot] = new double[4 * fields];
            for (int k = 0; k < 4; k++) {
                node.at((cx + (k & 1)) * cell, (cz + (k >> 1)) * cell, corner);
                System.arraycopy(corner, 0, v, k * fields, fields);
            }
            cellX[slot] = cx;
            cellZ[slot] = cz;
        }
        double tx = (x - cx * cell) / (double) cell, tz = (z - cz * cell) / (double) cell;
        for (int f = 0; f < fields; f++) {
            double a = v[f] + (v[fields + f] - v[f]) * tx, b = v[2 * fields + f] + (v[3 * fields + f] - v[2 * fields + f]) * tx;
            out[f] = a + (b - a) * tz;
        }
    }
}
