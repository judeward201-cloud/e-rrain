package com.earthterrain.weather.core;

/**
 * What a long jump in time (/tc season set, a slept night) did to the snow on the ground (G2.2.2.10). The simulation plays
 * through skipped days, but nobody lays or melts blocks meanwhile. So each cell keeps, for columns warmer or colder than
 * itself, the layers that would have melted and the layers of new snow that would lie there now. It goes on after the
 * jump, for chunks that load later. Plain arrays; written by the weather thread, read from copies.
 */
final class SkippedDays {
    /** A step longer than this (days) counts as skipped time. */
    static final double SHORTEST = 0.5;
    /** Columns from this much colder than their cell, in steps of STEP °C: a summit 1,000 blocks up is 32 °C colder. */
    static final int COLDEST = -40, STEP = 2, BANDS = 28;
    private static final float MOST = 8;

    /** The jump, so a chunk catches up with it only once: the day it ends at, in thousandths. Never 0. */
    final long id;
    private final int n;
    /** Per band and cell: layers melted in all, and layers of new snow lying now. */
    private final float[][] gone, fresh;
    /** Lowest snowpack (cm) of each cell since the jump began. */
    private final float[] least;

    SkippedDays(double end, int n, float[] snow) {
        this(idOf(end), n, new float[BANDS][n * n], new float[BANDS][n * n], snow.clone());
    }

    private SkippedDays(long id, int n, float[][] gone, float[][] fresh, float[] least) {
        this.id = id; this.n = n; this.gone = gone; this.fresh = fresh; this.least = least;
    }

    static long idOf(double end) {
        long id = Math.round(end * 1000);
        return id == 0 ? 1 : id;
    }

    SkippedDays copy() {
        float[][] g = new float[BANDS][], f = new float[BANDS][];
        for (int b = 0; b < BANDS; b++) { g[b] = gone[b].clone(); f[b] = fresh[b].clone(); }
        return new SkippedDays(id, n, g, f, least.clone());
    }

    /**
     * {@code seconds} of weather over one cell. As the game does it: snow lies at or below 0.5 °C, one layer at once and
     * the rest with its depth; above 1 °C a column loses its layers at the pace of {@link GroundSnow#melts}.
     */
    void add(int k, double tempC, double precip, double snowCm, double seconds) {
        least[k] = (float) Math.min(least[k], snowCm);
        double cm = precip > SurfaceWeather.FALLS ? precip * AtmosphereGrid.SNOW_CM_PER_HOUR * seconds / 50 : 0;
        double rounds = seconds * 20 / (GroundSnow.SLOT_TICKS * GroundSnow.ROUND);
        for (int b = 0; b < BANDS; b++) {
            double t = tempC + COLDEST + b * STEP;
            if (t > 1) {
                float melt = (float) (rounds * Math.min(1, t / 8));
                gone[b][k] = Math.min(MOST, gone[b][k] + melt);
                fresh[b][k] = Math.max(0, fresh[b][k] - melt);
            } else if (cm > 0 && t <= 0.5) {
                fresh[b][k] = (float) Math.min(MOST, Math.max(0.8, fresh[b][k]) + cm / SurfaceWeather.CM_PER_LAYER);
            }
        }
    }

    /** The grid moved by (di, dj) cells: what is known moves along, new cells know nothing. */
    void shift(int di, int dj, float[] snow) {
        float[] old = new float[n * n];
        for (int b = 0; b < BANDS; b++) { move(gone[b], old, di, dj, null); move(fresh[b], old, di, dj, null); }
        move(least, old, di, dj, snow);
    }

    private void move(float[] f, float[] old, int di, int dj, float[] rest) {
        System.arraycopy(f, 0, old, 0, f.length);
        for (int k = 0; k < n * n; k++) {
            int si = k % n + di, sj = k / n + dj;
            f[k] = si >= 0 && sj >= 0 && si < n && sj < n ? old[sj * n + si] : rest == null ? 0 : rest[k];
        }
    }

    /** At cell k and shares (fx, fz) toward the next, for a column {@code warmer} °C than its cell. */
    SurfaceWeather.Skipped at(int k, double fx, double fz, double warmer) {
        double fb = Math.max(0, Math.min(BANDS - 1.001, (warmer - COLDEST) / STEP));
        int b = (int) fb;
        double s = fb - b;
        return new SurfaceWeather.Skipped(lerp(gone[b], k, fx, fz) * (1 - s) + lerp(gone[b + 1], k, fx, fz) * s,
                lerp(fresh[b], k, fx, fz) * (1 - s) + lerp(fresh[b + 1], k, fx, fz) * s);
    }

    double least(int k, double fx, double fz) {
        return lerp(least, k, fx, fz);
    }

    private double lerp(float[] f, int k, double fx, double fz) {
        return (f[k] * (1 - fx) + f[k + 1] * fx) * (1 - fz) + (f[k + n] * (1 - fx) + f[k + n + 1] * fx) * fz;
    }
}
