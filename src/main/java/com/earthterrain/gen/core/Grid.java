package com.earthterrain.gen.core;

/** Small helpers for square float grids. */
public final class Grid {
    private Grid() {}

    public static final int[] DX8 = {1, -1, 0, 0, 1, 1, -1, -1};
    public static final int[] DZ8 = {0, 0, 1, -1, 1, -1, 1, -1};
    public static final double[] DIST8 = {1, 1, 1, 1, Math.sqrt(2), Math.sqrt(2), Math.sqrt(2), Math.sqrt(2)};

    public static double smoothstep(double a, double b, double x) {
        double t = Math.max(0, Math.min(1, (x - a) / (b - a)));
        return t * t * (3 - 2 * t);
    }

    public static double lerp(double a, double b, double t) {
        return a + (b - a) * t;
    }

    public static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    /** Bilinear sample with cell-index coordinates (cell i is at x = i), clamped to the edge. */
    public static double sample(float[] a, int n, double x, double z) {
        x = clamp(x, 0, n - 1);
        z = clamp(z, 0, n - 1);
        int i = Math.min((int) x, n - 2), j = Math.min((int) z, n - 2);
        if (n == 1) return a[0];
        return between(a, n, j * n + i, x - i, z - j);
    }

    /** {@link #sample} between cell c and the next ones along both axes. */
    static double between(float[] a, int n, int c, double fx, double fz) {
        double top = a[c] + (a[c + 1] - a[c]) * fx;
        double bot = a[c + n] + (a[c + n + 1] - a[c + n]) * fx;
        return top + (bot - top) * fz;
    }

    /** Separable box blur, edges clamped. */
    public static void boxBlur(float[] a, int n, int r, int passes) {
        if (r <= 0) return;
        float[] tmp = new float[a.length], wide = new float[n + 2 * r];
        // A whole row at a time, so the compiler can use vector instructions. Every cell still adds up its neighbours in the
        // same order: a running sum would round differently and change the world.
        double[] sum = new double[n];
        for (int p = 0; p < passes; p++) {
            for (int j = 0; j < n; j++) {
                for (int i = 0; i < wide.length; i++) wide[i] = a[j * n + Math.max(0, Math.min(n - 1, i - r))];
                java.util.Arrays.fill(sum, 0);
                for (int k = 0; k <= 2 * r; k++) add(sum, wide, k, n);
                for (int i = 0; i < n; i++) tmp[j * n + i] = (float) (sum[i] / (2 * r + 1));
            }
            for (int j = 0; j < n; j++) {
                java.util.Arrays.fill(sum, 0);
                for (int k = -r; k <= r; k++) add(sum, tmp, Math.max(0, Math.min(n - 1, j + k)) * n, n);
                for (int i = 0; i < n; i++) a[j * n + i] = (float) (sum[i] / (2 * r + 1));
            }
        }
    }

    private static void add(double[] sum, float[] a, int from, int n) {
        for (int i = 0; i < n; i++) sum[i] += a[from + i];
    }

    /** Chamfer distance (costs 1 and sqrt 2) in cells from cells where src is true. Infinity if none. */
    public static float[] chamfer(boolean[] src, int n) {
        float[] d = new float[n * n];
        final float inf = Float.POSITIVE_INFINITY, s2 = (float) Math.sqrt(2);
        for (int c = 0; c < d.length; c++) d[c] = src[c] ? 0 : inf;
        for (int j = 0; j < n; j++) {
            for (int i = 0; i < n; i++) {
                int c = j * n + i;
                float v = d[c];
                if (i > 0) v = Math.min(v, d[c - 1] + 1);
                if (j > 0) {
                    v = Math.min(v, d[c - n] + 1);
                    if (i > 0) v = Math.min(v, d[c - n - 1] + s2);
                    if (i < n - 1) v = Math.min(v, d[c - n + 1] + s2);
                }
                d[c] = v;
            }
        }
        for (int j = n - 1; j >= 0; j--) {
            for (int i = n - 1; i >= 0; i--) {
                int c = j * n + i;
                float v = d[c];
                if (i < n - 1) v = Math.min(v, d[c + 1] + 1);
                if (j < n - 1) {
                    v = Math.min(v, d[c + n] + 1);
                    if (i < n - 1) v = Math.min(v, d[c + n + 1] + s2);
                    if (i > 0) v = Math.min(v, d[c + n - 1] + s2);
                }
                d[c] = v;
            }
        }
        return d;
    }

    /** Gradient magnitude in blocks per block. */
    public static void slope(float[] h, int n, double cellSize, float[] out) {
        for (int j = 0; j < n; j++) {
            for (int i = 0; i < n; i++) {
                int c = j * n + i;
                out[c] = (float) Math.hypot(gradX(h, n, i, j, cellSize), gradZ(h, n, i, j, cellSize));
            }
        }
    }

    public static double gradX(float[] h, int n, int i, int j, double cs) {
        int a = Math.max(0, i - 1), b = Math.min(n - 1, i + 1);
        return (h[j * n + b] - h[j * n + a]) / ((b - a) * cs);
    }

    public static double gradZ(float[] h, int n, int i, int j, double cs) {
        int a = Math.max(0, j - 1), b = Math.min(n - 1, j + 1);
        return (h[b * n + i] - h[a * n + i]) / ((b - a) * cs);
    }

    public static double quantile(float[] a, boolean[] mask, double q) {
        int cnt = 0;
        for (int c = 0; c < a.length; c++) if (mask == null || mask[c]) cnt++;
        if (cnt == 0) return Double.NaN;
        float[] v = new float[cnt];
        int k = 0;
        for (int c = 0; c < a.length; c++) if (mask == null || mask[c]) v[k++] = a[c];
        java.util.Arrays.sort(v);
        return v[(int) Math.min(cnt - 1, Math.floor(q * cnt))];
    }
}
