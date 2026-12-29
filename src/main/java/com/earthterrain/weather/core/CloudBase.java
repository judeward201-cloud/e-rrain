package com.earthterrain.weather.core;

/**
 * The height of the cloud deck, followed smoothly: clouds drift over it and new weather changes it, but it never jumps.
 * The cloud shader adds the same heights to the cloud mesh, so what is worked out here and there must match.
 */
public final class CloudBase {
    private static final int N = CloudField.SIZE;
    /** Seconds in which about two thirds of a change of the weather show. */
    private static final double FOLLOW = 5;

    private int originX, originZ;
    private boolean known;
    /** Blocks, per node of the field. */
    private float[] height = new float[N * N], spare = new float[N * N];

    /** Moves the heights towards those of {@code f}, {@code seconds} after the last call. */
    public void follow(CloudField f, double seconds) {
        int di = (f.originX - originX) / CloudField.STEP, dj = (f.originZ - originZ) / CloudField.STEP;
        float share = (float) (1 - Math.exp(-Math.max(0, seconds) / FOLLOW));
        for (int j = 0; j < N; j++) for (int i = 0; i < N; i++) {
            int oi = i + di, oj = j + dj, k = j * N + i;
            float want = (f.base[k] & 255) * CloudField.BASE_UNIT;
            boolean had = known && oi >= 0 && oj >= 0 && oi < N && oj < N;
            float old = had ? height[oj * N + oi] : want;
            spare[k] = old + (want - old) * share;
        }
        float[] t = height; height = spare; spare = t;
        originX = f.originX; originZ = f.originZ;
        known = true;
    }

    public void reset() {
        known = false;
    }

    public int originX() { return originX; }
    public int originZ() { return originZ; }
    /** Row-major, z downwards. Don't change it. */
    public float[] heights() { return height; }

    /** Base at a world position, between the four nodes around it. */
    public double at(double x, double z) {
        double gx = Math.max(0, Math.min(N - 1.001, (x - originX) / CloudField.STEP)), gz = Math.max(0, Math.min(N - 1.001, (z - originZ) / CloudField.STEP));
        int i = (int) gx, j = (int) gz, p = j * N + i;
        return mix(mix(height[p], height[p + 1], gx - i), mix(height[p + N], height[p + N + 1], gx - i), gz - j);
    }

    /**
     * Base under pattern position (px, pz), straight between the corners of its patch: that keeps the edges of large and
     * small quads exactly on each other.
     */
    public double patchAt(double px, double pz, double offsetX, double offsetZ, int patch) {
        double x0 = Math.floor(px / patch) * patch, z0 = Math.floor(pz / patch) * patch, fx = (px - x0) / patch, fz = (pz - z0) / patch;
        double x = x0 + offsetX, z = z0 + offsetZ;
        return mix(mix(at(x, z), at(x + patch, z), fx), mix(at(x, z + patch), at(x + patch, z + patch), fx), fz);
    }

    private static double mix(double a, double b, double f) {
        return a + (b - a) * f;
    }
}
