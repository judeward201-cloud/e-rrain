package com.earthterrain.weather.core;

/**
 * The fog lying on the land over the cloud field's nodes: how thick it is and how high it reaches. Followed smoothly like
 * {@link CloudBase}, so fog rises and thins out without steps. Two numbers per node: thickness per block, and the Y of its top.
 */
public final class FogMap {
    private static final int N = CloudField.SIZE;
    private static final double FOLLOW = 12;
    /** Less fog than this (0..1) is not seen. */
    static final double LEAST = 0.04;
    /** Blocks one can see in the densest fog. */
    static final double SIGHT_WORST = 60;
    /** Blocks over the lowest ground: the thinnest steam on water, and what full fog adds. */
    static final double THIN = 7, DEEP = 48;
    private static final double LOST = -Math.log(0.02);

    private int originX, originZ;
    private boolean known;
    private float[] texels = new float[N * N * 2], spare = new float[N * N * 2];

    /** Share of the view lost per block in fog 0..1. Exactly 0 without fog. */
    public static double thickness(double fog) {
        return fog <= LEAST ? 0 : LOST / SIGHT_WORST * Math.pow((Math.min(1, fog) - LEAST) / (1 - LEAST), 1.4);
    }

    /** Y of the top of fog 0..1 over ground at {@code floor}. */
    public static double top(double fog, double floor) {
        return floor + THIN + DEEP * Math.max(0, Math.min(1, fog));
    }

    /** Moves towards {@code f}, {@code seconds} after the last call. */
    public void follow(CloudField f, double seconds) {
        int di = (f.originX - originX) / CloudField.STEP, dj = (f.originZ - originZ) / CloudField.STEP;
        float share = (float) (1 - Math.exp(-Math.max(0, seconds) / FOLLOW));
        for (int j = 0; j < N; j++) for (int i = 0; i < N; i++) {
            int oi = i + di, oj = j + dj, k = j * N + i, o = oj * N + oi;
            double fog = (f.fog[k] & 255) / 255.0;
            boolean had = known && oi >= 0 && oj >= 0 && oi < N && oj < N;
            for (int c = 0; c < 2; c++) {
                float want = (float) (c == 0 ? thickness(fog) : top(fog, (f.floor[k] & 255) * CloudField.BASE_UNIT)), old = had ? texels[o * 2 + c] : want;
                float now = old + (want - old) * share;
                spare[k * 2 + c] = want == 0 && now < 1e-6f ? 0 : now;
            }
        }
        float[] t = texels; texels = spare; spare = t;
        originX = f.originX; originZ = f.originZ;
        known = true;
    }

    public void reset() {
        known = false;
    }

    /** Row-major, z downwards: thickness per block, Y of the top. The nodes are {@link CloudBase}'s. */
    public float[] texels() {
        return texels;
    }

    /** The highest Y fog reaches on the map, or negative infinity without any. */
    public float highest() {
        float h = Float.NEGATIVE_INFINITY;
        for (int k = 0; k < texels.length; k += 2) if (texels[k] > 0) h = Math.max(h, texels[k + 1]);
        return h;
    }
}
