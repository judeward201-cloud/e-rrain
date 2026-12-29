package com.earthterrain.weather.core;

/**
 * The shape of the cloud in one column: flat stratus under an overcast sky, puffy cumulus when the sky is partly
 * cloudy, towers with an anvil over strong, unstable rain. The pattern is noise in "pattern space", which the wind
 * carries over the world; the weather decides how much of the pattern is cloud and how tall it grows. Pure maths.
 */
public final class CloudShape {
    /** Heights snap to this many blocks, like vanilla's 4-block-thick clouds but suited to the larger cells. */
    public static final int SNAP = 8;
    /** Height of a fully grown storm tower above the cloud base, and the thickness of its anvil. */
    static final double TOWER = 900, ANVIL = 64;
    /** Below this cover the sky is clear. */
    static final double MIN_COVER = 0.06;

    private CloudShape() {}

    /** The weather a column is shaped by. Reused by callers. */
    public static final class Weather {
        public double cover, rain, instab, base;
    }

    /** One column: the main cloud [bottom, top) and the anvil [anvilBottom, anvilTop), empty when top <= bottom. */
    public static final class Column {
        public int bottom, top, anvilBottom, anvilTop;
        /** The same heights before they snap to blocks, for the volumetric clouds. */
        public double low, high, anvilLow, anvilHigh;
        /** Brightness of the underside and of the top, 0..1. */
        public float under, over;

        public boolean empty() {
            return top <= bottom && anvilTop <= anvilBottom;
        }
    }

    /** 0 = fair, 1 = a fully grown thunderstorm: needs both heavy precipitation and unstable air. */
    public static double storm(double rain, double instab) {
        return smooth((rain - 0.2) / 0.8) * smooth((instab - 4) / 8);
    }

    /** Shapes the column at pattern position (px, pz) under weather {@code w}. */
    public static void column(double px, double pz, Weather w, Column out) {
        out.bottom = out.top = out.anvilBottom = out.anvilTop = 0;
        out.low = out.high = out.anvilLow = out.anvilHigh = 0;
        out.under = out.over = 1;
        if (w.cover < MIN_COVER) return;
        double storm = storm(w.rain, w.instab), overcast = smooth((w.cover - 0.6) / 0.35), wet = Math.min(1, w.rain);
        double base = w.base;
        out.under = (float) Math.max(0.16, 1 - 0.12 - 0.24 * overcast - 0.4 * Math.sqrt(wet) - 0.15 * storm);
        out.over = (float) (1 - 0.06 * overcast);

        double n = pattern(px, pz);
        double edge = 1 - Math.min(1, w.cover * 1.05); // the share of the pattern that stays clear
        if (n > edge) {
            double grown = (n - edge) / Math.max(0.25, 1 - edge); // 0 at the cloud's rim, 1 at its heart
            double puff = 12 + (50 + 110 * Math.min(1, w.instab / 8)) * Math.sqrt(grown);
            double sheet = 32 + 24 * n + 150 * wet;
            double h = puff + (sheet - puff) * overcast;
            if (storm > 0.15) h += TOWER * storm * smooth((noise(px / 420, pz / 420, 11) + storm - 0.65) / 0.35);
            out.low = base - 24 * wet * noise(px / 70, pz / 70, 5);
            out.high = base + h;
            out.bottom = snap(out.low);
            out.top = Math.max(out.bottom + SNAP, snap(out.high));
        }
        // The anvil spreads past the tower: it needs only the storm's outer part.
        if (storm > 0.12 && storm + 0.3 * (noise(px / 300, pz / 300, 23) - 0.5) > 0.25) {
            out.anvilHigh = base + TOWER + ANVIL;
            out.anvilLow = out.anvilHigh - ANVIL * smooth((storm - 0.1) / 0.4);
            out.anvilTop = snap(out.anvilHigh);
            out.anvilBottom = snap(out.anvilLow);
            if (out.top > out.anvilBottom) out.top = Math.max(out.top, out.anvilTop);
        }
    }

    /** Cloud pattern at a point, spread so that values are about evenly distributed over 0..1. */
    public static double pattern(double x, double z) {
        double n = 0.5 * noise(x / 560, z / 560, 1) + 0.32 * noise(x / 210, z / 210, 2) + 0.18 * noise(x / 80, z / 80, 3);
        return 1 / (1 + Math.exp(-(n - 0.5) * 11.5));
    }

    private static int snap(double y) {
        return (int) Math.round(y / SNAP) * SNAP;
    }

    static double smooth(double t) {
        t = Math.max(0, Math.min(1, t));
        return t * t * (3 - 2 * t);
    }

    /** Value noise, 0..1. */
    static double noise(double x, double z, int seed) {
        int i = (int) Math.floor(x), j = (int) Math.floor(z);
        double fx = smooth(x - i), fz = smooth(z - j);
        double a = hash(i, j, seed) * (1 - fx) + hash(i + 1, j, seed) * fx;
        double b = hash(i, j + 1, seed) * (1 - fx) + hash(i + 1, j + 1, seed) * fx;
        return a * (1 - fz) + b * fz;
    }

    private static double hash(int i, int j, int seed) {
        int h = i * 0x27d4eb2d ^ j * 0x165667b1 ^ seed * 0x9e3779b9;
        h = (h ^ (h >>> 15)) * 0x85ebca6b;
        h = (h ^ (h >>> 13)) * 0xc2b2ae35;
        return ((h ^ (h >>> 16)) >>> 1) / (double) Integer.MAX_VALUE;
    }
}
