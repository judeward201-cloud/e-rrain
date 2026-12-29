package com.earthterrain.weather.core;

/**
 * How thick the rain in the air is over the cloud field's nodes, for the rain veils: followed smoothly like {@link CloudBase},
 * so showers grow and fade without steps. Two numbers per node: thickness per block, and how much of it is snow.
 */
public final class RainMap {
    private static final int N = CloudField.SIZE;
    private static final double FOLLOW = 5;
    /** Less rain than this (simulated units) is not seen at all. */
    static final double LEAST = 0.02;
    /** Blocks one can see in the heaviest rain, and at a rain of 0.5. */
    static final double SIGHT_WORST = 250, SIGHT_MODERATE = 1500;
    /** A thing is lost to the eye when 2% of it is left. */
    private static final double LOST = -Math.log(0.02);
    private static final double POWER = Math.log(SIGHT_MODERATE / SIGHT_WORST) / Math.log(CloudField.MAX_RAIN / 0.5);

    private int originX, originZ;
    private boolean known;
    private float[] texels = new float[N * N * 2], spare = new float[N * N * 2];

    /** Share of the view lost per block, for rain in simulated units; {@code snow} 0..1. Exactly 0 without rain. */
    public static double thickness(double rain, double snow) {
        if (rain <= LEAST) return 0;
        double worst = LOST / SIGHT_WORST, start = Math.min(1, (rain - LEAST) / 0.06);
        // Flakes hide more than drops of the same water, but nothing hides more than the heaviest rain.
        return start * Math.min(worst, worst * Math.pow(rain / CloudField.MAX_RAIN, POWER) * (1 + 0.8 * snow));
    }

    /** Blocks until things are lost in this rain. */
    public static double sight(double rain, double snow) {
        return LOST / thickness(rain, snow);
    }

    /** Moves towards {@code f}, {@code seconds} after the last call. */
    public void follow(CloudField f, double seconds) {
        int di = (f.originX - originX) / CloudField.STEP, dj = (f.originZ - originZ) / CloudField.STEP;
        float share = (float) (1 - Math.exp(-Math.max(0, seconds) / FOLLOW));
        for (int j = 0; j < N; j++) for (int i = 0; i < N; i++) {
            int oi = i + di, oj = j + dj, k = j * N + i, o = oj * N + oi;
            double snow = (f.snow[k] & 255) / 255.0, thick = thickness((f.rain[k] & 255) / 255.0 * CloudField.MAX_RAIN, snow);
            boolean had = known && oi >= 0 && oj >= 0 && oi < N && oj < N;
            for (int c = 0; c < 2; c++) {
                float want = (float) (c == 0 ? thick : thick * snow), old = had ? texels[o * 2 + c] : want;
                // Ends at nothing, not at ever smaller rests.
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

    /** Row-major, z downwards: thickness per block, and that times the share of snow. The nodes are {@link CloudBase}'s. */
    public float[] texels() {
        return texels;
    }

    /** True when it rains nowhere on the map. */
    public boolean dry() {
        for (int k = 0; k < texels.length; k += 2) if (texels[k] > 0) return false;
        return true;
    }
}
