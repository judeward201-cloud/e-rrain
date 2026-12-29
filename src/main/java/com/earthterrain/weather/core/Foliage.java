package com.earthterrain.weather.core;

import java.util.HashMap;
import java.util.Map;

/**
 * Season colours of leaves and grass (G2.2.2.2). Plain Java: the slow per-cell state the server keeps from the
 * simulated weather, the small patch sent to clients, and the colour maths the client's colour handlers use.
 * <p>
 * Per weather cell: {@code leaf} (0 green .. 1 fully turned) follows the temperature and the season, {@code dry}
 * (0 lush .. 1 straw) follows cold and heat without rain, {@code wet} remembers recent rain. All relax over days.
 */
public final class Foliage {
    private Foliage() {}

    /** Leaves and grass move toward their target with this time constant (days). */
    public static final double TURN_DAYS = 3.0;
    /** Rain wets the ground within about half a day; it dries over this many days. */
    public static final double WET_DAYS = 0.5, DRY_DAYS = 5.0;
    /** A jump (season set, a long sleep) longer than this snaps to the target as if the days had passed. */
    public static final double MAX_DT_DAYS = 60;

    /** Year fraction (0 = start of spring). Mid-summer (warmest) is at 0.375, mid-winter at 0.875 (see {@link Season}). */
    static double frac(double day, double yearDays) {
        return ((day % yearDays) + yearDays) % yearDays / yearDays;
    }

    static double clamp01(double v) { return v < 0 ? 0 : v > 1 ? 1 : v; }

    /**
     * How far deciduous leaves should have turned. After mid-summer (cooling half of the year) they turn as the
     * temperature drops from 14 °C to 6 °C; in the warming half they green again above 0..6 °C. Warm places never turn.
     */
    public static double leafTarget(double tempC, double day, double yearDays) {
        double f = frac(day, yearDays);
        if (f >= 0.375) return Math.min(clamp01((18 - tempC) / 10), clamp01((f - 0.45) / 0.15)); // summer to winter's end
        return clamp01((6 - tempC) / 6); // spring: green again as it warms
    }

    /** How dry and pale grass should be: cold browns it below 4 °C; heat browns it above 18 °C unless it rained lately. */
    public static double dryTarget(double tempC, double wet) {
        double cold = clamp01((8 - tempC) / 10);
        double heat = clamp01((tempC - 18) / 12) * (1 - clamp01(wet));
        return Math.max(cold, heat);
    }

    /** Smooth relaxation of {@code v} toward {@code target} over {@code dtDays}. */
    static float relax(float v, double target, double dtDays, double tauDays) {
        return (float) (v + (target - v) * (1 - Math.exp(-dtDays / tauDays)));
    }

    /** The server's per-cell state, keyed by absolute cell coordinates so it survives the grid moving. */
    public static final class Field {
        private Map<Long, float[]> cells = new HashMap<>();
        private double lastDay = Double.NaN;
        private int cs = 256;

        static long key(int ci, int cj) { return ((long) ci << 32) ^ (cj & 0xffffffffL); }

        /**
         * Step every cell of the grids (all of one size and day) toward its target. Cells new to them start at their
         * target. Grids that overlap agree on the cells they share (G2.1.29), so those are taken from the first.
         */
        public void update(java.util.List<AtmosphereGrid> grids) {
            if (grids.isEmpty()) return;
            double dt = elapsed(grids.get(0).day);
            Map<Long, float[]> next = new HashMap<>();
            for (AtmosphereGrid g : grids) step(next, g.originX, g.originZ, g.cs, g.n, g.t, g.precip, g.day, g.settings.yearDays(), dt);
            cells = next;
        }

        private double elapsed(double day) {
            double dt = Double.isNaN(lastDay) ? MAX_DT_DAYS : Math.min(MAX_DT_DAYS, Math.max(0, day - lastDay));
            lastDay = day;
            return dt;
        }

        /** As above, for one grid from raw arrays (tests). */
        public void update(int originX, int originZ, int cs, int n, float[] temp, float[] precip, double day, double yearDays) {
            Map<Long, float[]> next = new HashMap<>(n * n * 2);
            step(next, originX, originZ, cs, n, temp, precip, day, yearDays, elapsed(day));
            cells = next;
        }

        private void step(Map<Long, float[]> next, int originX, int originZ, int cs, int n, float[] temp, float[] precip,
                          double day, double yearDays, double dt) {
            this.cs = cs;
            int ci0 = Math.floorDiv(originX, cs), cj0 = Math.floorDiv(originZ, cs);
            for (int j = 0; j < n; j++) for (int i = 0; i < n; i++) {
                int k = j * n + i;
                long key = key(ci0 + i, cj0 + j);
                if (next.containsKey(key)) continue;
                float[] s = cells.get(key);
                boolean fresh = s == null;
                if (fresh) s = new float[3];
                double t = temp[k];
                boolean raining = precip[k] > 0.02f;
                s[2] = fresh ? (raining ? 1 : 0) : relax(s[2], raining ? 1 : 0, dt, raining ? WET_DAYS : DRY_DAYS);
                double lt = leafTarget(t, day, yearDays), dtg = dryTarget(t, s[2]);
                s[0] = fresh ? (float) lt : relax(s[0], lt, dt, TURN_DAYS);
                s[1] = fresh ? (float) dtg : relax(s[1], dtg, dt, TURN_DAYS);
                next.put(key, s);
            }
        }

        /** (2·half+1)² cells around the cell holding (x, z), quantised to bytes. Cells the grid lacks read 0. */
        public Patch patch(double x, double z, int half) {
            int w = 2 * half + 1;
            int ci0 = Math.floorDiv((int) Math.floor(x), cs) - half, cj0 = Math.floorDiv((int) Math.floor(z), cs) - half;
            float[] leaf = new float[w * w], dry = new float[w * w];
            for (int j = 0; j < w; j++) for (int i = 0; i < w; i++) {
                float[] s = cells.get(key(ci0 + i, cj0 + j));
                if (s == null) continue;
                leaf[j * w + i] = quant(s[0]);
                dry[j * w + i] = quant(s[1]);
            }
            return new Patch(ci0, cj0, cs, w, leaf, dry);
        }

        public float[] at(int ci, int cj) { return cells.get(key(ci, cj)); }
    }

    static float quant(float v) { return Math.round(clamp01(v) * 255) / 255f; }

    /**
     * A square of cells around a player: origin cell (ci0, cj0), cell size, width, leaf and dry values. Immutable, so
     * the client's chunk-meshing threads can read it while the main thread swaps in a new one.
     */
    public record Patch(int ci0, int cj0, int cs, int w, float[] leaf, float[] dry) {
        public static final Patch EMPTY = new Patch(0, 0, 256, 0, new float[0], new float[0]);

        public float leafAt(int x, int z) { return sample(leaf, x, z); }
        public float dryAt(int x, int z) { return sample(dry, x, z); }

        /** Bilinear between cell centres, clamped at the edge; 0 (vanilla colour) when empty. */
        float sample(float[] f, int x, int z) {
            if (w == 0) return 0;
            double gx = (x + 0.5) / cs - ci0 - 0.5, gz = (z + 0.5) / cs - cj0 - 0.5;
            gx = Math.max(0, Math.min(w - 1, gx));
            gz = Math.max(0, Math.min(w - 1, gz));
            int i = Math.min(w - 2 < 0 ? 0 : w - 2, (int) gx), j = Math.min(w - 2 < 0 ? 0 : w - 2, (int) gz);
            if (w == 1) return f[0];
            double fx = gx - i, fz = gz - j;
            double a = f[j * w + i] + (f[j * w + i + 1] - f[j * w + i]) * fx;
            double b = f[(j + 1) * w + i] + (f[(j + 1) * w + i + 1] - f[(j + 1) * w + i]) * fx;
            return (float) (a + (b - a) * fz);
        }

        float cell(float[] f, int ci, int cj) {
            int i = ci - ci0, j = cj - cj0;
            return i < 0 || j < 0 || i >= w || j >= w ? Float.NaN : f[j * w + i];
        }

        /**
         * This patch (what the client shows) moved toward {@code target} by at most {@code maxStep} per cell, laid on
         * the target's cells. Cells this patch lacks take the target's value at once (they were not drawn yet).
         */
        public Patch stepToward(Patch target, float maxStep) {
            int n = target.w * target.w;
            float[] l = new float[n], d = new float[n];
            for (int j = 0; j < target.w; j++) for (int i = 0; i < target.w; i++) {
                int k = j * target.w + i;
                l[k] = step(cell(leaf, target.ci0 + i, target.cj0 + j), target.leaf[k], maxStep);
                d[k] = step(cell(dry, target.ci0 + i, target.cj0 + j), target.dry[k], maxStep);
            }
            return new Patch(target.ci0, target.cj0, target.cs, target.w, l, d);
        }

        private static float step(float from, float to, float max) {
            if (Float.isNaN(from)) return to;
            return from + Math.max(-max, Math.min(max, to - from));
        }

        /** Largest difference to {@code other} over the cells both hold. */
        public float maxDiff(Patch other) {
            float m = 0;
            for (int j = 0; j < w; j++) for (int i = 0; i < w; i++) {
                float a = other.cell(other.leaf, ci0 + i, cj0 + j), b = other.cell(other.dry, ci0 + i, cj0 + j);
                if (!Float.isNaN(a)) m = Math.max(m, Math.abs(a - leaf[j * w + i]));
                if (!Float.isNaN(b)) m = Math.max(m, Math.abs(b - dry[j * w + i]));
            }
            return m;
        }
    }

    // ---- colours (0xRRGGBB) ----

    static final int YELLOW = 0xE3B425, ORANGE = 0xD9701C, RED = 0xB3301E, BROWN = 0x8A6A3A;
    static final int EVERGREEN_WINTER = 0x4C5C3E, STRAW = 0xB9A869;

    public static int mix(int a, int b, double t) {
        t = clamp01(t);
        int r = (int) Math.round(((a >> 16) & 255) * (1 - t) + ((b >> 16) & 255) * t);
        int g = (int) Math.round(((a >> 8) & 255) * (1 - t) + ((b >> 8) & 255) * t);
        int bl = (int) Math.round((a & 255) * (1 - t) + (b & 255) * t);
        return (r << 16) | (g << 8) | bl;
    }

    static double smooth(double t) { t = clamp01(t); return t * t * (3 - 2 * t); }

    /** A stable 0..1 per small block group (about one tree), so a forest turns in several colours. */
    public static double treeHash(int x, int y, int z) {
        long h = (x >> 2) * 0x9E3779B97F4A7C15L ^ (z >> 2) * 0xC2B2AE3D27D4EB4FL ^ (y >> 3) * 0x165667B19E3779F9L;
        h ^= h >>> 29; h *= 0xBF58476D1CE4E5B9L; h ^= h >>> 32;
        return (h >>> 11) * 0x1.0p-53;
    }

    /**
     * Deciduous leaf colour: the biome's colour turning to yellow, orange or red (picked by {@code hash}); past
     * 0.92 the turned colour browns a little (late autumn, winter).
     */
    public static int leaf(int base, double turn, double hash) {
        if (turn <= 0) return base;
        int autumn = hash < 0.4 ? YELLOW : hash < 0.75 ? ORANGE : RED;
        // each tree turns at a slightly different time
        double t = smooth((turn - hash * 0.15) / 0.5);
        int c = mix(base, autumn, t);
        return turn > 0.92 ? mix(c, BROWN, (turn - 0.92) / 0.08 * 0.35) : c;
    }

    /** Birch: always yellow in autumn. */
    public static int birch(int base, double turn, double hash) { return leaf(base, turn, hash * 0.4); }

    /** Evergreens (spruce, pine) barely change: a little duller in the cold. */
    public static int evergreen(int base, double turn) { return turn <= 0 ? base : mix(base, EVERGREEN_WINTER, 0.2 * turn); }

    /** Grass: the biome's colour going pale toward straw as it dries or gets cold. */
    public static int grass(int base, double dry) { return dry <= 0 ? base : mix(base, STRAW, 0.8 * smooth(dry)); }
}
