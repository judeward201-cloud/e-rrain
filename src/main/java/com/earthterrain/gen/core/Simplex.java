package com.earthterrain.gen.core;

/** Seeded 2D simplex noise (immutable, thread-safe). Output roughly in [-1, 1]. */
public final class Simplex {
    private static final double F2 = 0.5 * (Math.sqrt(3.0) - 1.0);
    private static final double G2 = (3.0 - Math.sqrt(3.0)) / 6.0;
    private static final double[] GX = {1, -1, 1, -1, 1, -1, 0, 0};
    private static final double[] GY = {1, 1, -1, -1, 0, 0, 1, -1};

    private final int[] perm = new int[512];
    /** The gradient of each entry of {@link #perm}: x, y, x, y, ... */
    private final double[] grad = new double[1024];

    public Simplex(long seed) {
        int[] p = new int[256];
        for (int i = 0; i < 256; i++) p[i] = i;
        long s = seed;
        for (int i = 255; i > 0; i--) {
            s = mix(s + 0x9E3779B97F4A7C15L);
            int j = (int) Long.remainderUnsigned(s, i + 1);
            int t = p[i]; p[i] = p[j]; p[j] = t;
        }
        for (int i = 0; i < 512; i++) {
            perm[i] = p[i & 255];
            grad[2 * i] = GX[perm[i] & 7];
            grad[2 * i + 1] = GY[perm[i] & 7];
        }
    }

    public static long mix(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    /** Position hash in [0, 1). */
    public static double hash01(long seed, int x, int z) {
        long h = mix(seed ^ (x * 0x9E3779B97F4A7C15L) ^ (z * 0xC2B2AE3D27D4EB4FL));
        return (h >>> 11) * 0x1.0p-53;
    }

    public double noise(double x, double y) {
        double s = (x + y) * F2;
        double i = Math.floor(x + s), j = Math.floor(y + s);
        double t = (i + j) * G2;
        double x0 = x - (i - t), y0 = y - (j - t);
        int i1 = x0 > y0 ? 1 : 0, j1 = 1 - i1;
        double x1 = x0 - i1 + G2, y1 = y0 - j1 + G2;
        double x2 = x0 - 1 + 2 * G2, y2 = y0 - 1 + 2 * G2;
        int ii = (int) i & 255, jj = (int) j & 255;
        double n = 0;
        double t0 = 0.5 - x0 * x0 - y0 * y0;
        if (t0 > 0) { int g = 2 * (ii + perm[jj]); t0 *= t0; n += t0 * t0 * (grad[g] * x0 + grad[g + 1] * y0); }
        double t1 = 0.5 - x1 * x1 - y1 * y1;
        if (t1 > 0) { int g = 2 * (ii + i1 + perm[jj + j1]); t1 *= t1; n += t1 * t1 * (grad[g] * x1 + grad[g + 1] * y1); }
        double t2 = 0.5 - x2 * x2 - y2 * y2;
        if (t2 > 0) { int g = 2 * (ii + 1 + perm[jj + 1]); t2 *= t2; n += t2 * t2 * (grad[g] * x2 + grad[g + 1] * y2); }
        return 70.0 * n;
    }

    /** Fractal sum, lacunarity 2.03, gain 0.5, normalised by total amplitude. */
    public double fbm(double x, double y, int octaves) {
        double sum = 0, amp = 1, norm = 0, f = 1;
        for (int o = 0; o < octaves; o++) {
            sum += amp * noise(x * f + o * 17.31, y * f - o * 9.73);
            norm += amp;
            amp *= 0.5;
            f *= 2.03;
        }
        return sum / norm;
    }

    /** {@link #fbm}, bit for bit, or infinity as soon as the octaves still to come can't bring it under {@code limit} any more. */
    double fbmBelow(double x, double y, int octaves, double limit) {
        double sum = 0, amp = 1, norm = 0, f = 1, all = 2 - Math.pow(0.5, octaves - 1);
        for (int o = 0; o < octaves; o++) {
            sum += amp * noise(x * f + o * 17.31, y * f - o * 9.73);
            norm += amp;
            if (sum - (all - norm) * MOST > limit * all) return Double.POSITIVE_INFINITY;
            amp *= 0.5;
            f *= 2.03;
        }
        return sum / norm;
    }

    /** No noise value lies further from 0 (the largest found is under 1). */
    static final double MOST = 1.001;

    /** Ridged multifractal: (1-|n|)^2 with weight feedback w = clamp(n*1.6), lacunarity 2.05. Range [0, 1]. */
    public double ridged(double x, double y, int octaves) {
        double sum = 0, amp = 1, norm = 0, f = 1, w = 1;
        for (int o = 0; o < octaves; o++) {
            double n = 1 - Math.abs(noise(x * f + o * 23.1, y * f + o * 7.7));
            n *= n;
            n *= w;
            w = Math.max(0, Math.min(1, n * 1.6));
            sum += n * amp;
            norm += amp;
            amp *= 0.5;
            f *= 2.05;
        }
        return sum / norm;
    }
}
