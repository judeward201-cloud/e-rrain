package com.earthterrain.weather.core;

/**
 * Tiling 3D noise that gives the volumetric clouds their billows. Four bytes per texel: big round billows, small ones,
 * and two smooth values that bend the cloud's sides. Made once, on the cloud worker.
 */
public final class CloudNoise {
    public static final int SIZE = 64;

    private CloudNoise() {}

    public static byte[] make() {
        byte[] out = new byte[SIZE * SIZE * SIZE * 4];
        float[][] points = {points(4, 1), points(8, 2), points(16, 3)};
        int k = 0;
        for (int z = 0; z < SIZE; z++) for (int y = 0; y < SIZE; y++) for (int x = 0; x < SIZE; x++) {
            double u = (x + 0.5) / SIZE, v = (y + 0.5) / SIZE, w = (z + 0.5) / SIZE;
            double a = 1 - cells(points[0], 4, u, v, w), b = 1 - cells(points[1], 8, u, v, w), c = 1 - cells(points[2], 16, u, v, w);
            double soft = 0.6 * smooth(u, v, w, 3, 4) + 0.4 * smooth(u, v, w, 6, 5);
            out[k++] = unit(0.5 * a + 0.25 * b + 0.25 * soft);
            out[k++] = unit(0.6 * b + 0.4 * c);
            out[k++] = unit(0.65 * smooth(u, v, w, 2, 6) + 0.35 * smooth(u, v, w, 5, 7));
            out[k++] = unit(0.65 * smooth(u, v, w, 2, 8) + 0.35 * smooth(u, v, w, 5, 9));
        }
        return out;
    }

    private static byte unit(double v) {
        return (byte) Math.round(Math.max(0, Math.min(1, v)) * 255);
    }

    /** One random point in each of n³ boxes. */
    private static float[] points(int n, int seed) {
        float[] p = new float[n * n * n * 3];
        for (int i = 0; i < p.length; i++) p[i] = (float) hash(i, 0, 0, seed);
        return p;
    }

    /** Distance to the nearest point, in boxes, cut at 1. */
    private static double cells(float[] points, int n, double u, double v, double w) {
        double x = u * n, y = v * n, z = w * n, best = 1;
        int i = (int) x, j = (int) y, k = (int) z;
        for (int c = k - 1; c <= k + 1; c++) for (int b = j - 1; b <= j + 1; b++) for (int a = i - 1; a <= i + 1; a++) {
            int p = ((Math.floorMod(c, n) * n + Math.floorMod(b, n)) * n + Math.floorMod(a, n)) * 3;
            double dx = a + points[p] - x, dy = b + points[p + 1] - y, dz = c + points[p + 2] - z;
            best = Math.min(best, dx * dx + dy * dy + dz * dz);
        }
        return Math.sqrt(best);
    }

    /** Value noise with n values along each side of the cube. */
    private static double smooth(double u, double v, double w, int n, int seed) {
        double x = u * n, y = v * n, z = w * n;
        int i = (int) x, j = (int) y, k = (int) z;
        double fx = CloudShape.smooth(x - i), fy = CloudShape.smooth(y - j), fz = CloudShape.smooth(z - k), s = 0;
        for (int c = 0; c < 2; c++) for (int b = 0; b < 2; b++) for (int a = 0; a < 2; a++)
            s += hash((i + a) % n, (j + b) % n, (k + c) % n, seed) * (a == 0 ? 1 - fx : fx) * (b == 0 ? 1 - fy : fy) * (c == 0 ? 1 - fz : fz);
        return s;
    }

    private static double hash(int i, int j, int k, int seed) {
        int h = i * 0x27d4eb2d ^ j * 0x165667b1 ^ k * 0x5bd1e995 ^ seed * 0x9e3779b9;
        h = (h ^ (h >>> 15)) * 0x85ebca6b;
        h = (h ^ (h >>> 13)) * 0xc2b2ae35;
        return ((h ^ (h >>> 16)) >>> 1) / (double) Integer.MAX_VALUE;
    }
}
