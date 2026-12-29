package com.earthterrain.weather.core;

/**
 * Snow that flies past in a blizzard. The flakes fill a box that goes with the eye and comes out of one side where they leave the other, so nothing is
 * stored for them: where a flake is follows from its number and from how far the wind has come. Each is drawn as a short streak along its way.
 */
public final class BlownFlakes {
    /** The box in blocks: half its width and half its height. */
    static final double HALF = 13, HIGH = 7;
    public static final int MOST = 2800;
    /** Seconds of flight that a streak shows. */
    private static final double SHOWN = 0.035;

    /** Whether a place is under the open sky. */
    public interface Open {
        boolean at(double x, double y, double z);
    }

    private BlownFlakes() {}

    /** Flakes for a blizzard of this power, 0 to 1. */
    public static int count(double power) {
        double p = Math.max(0, Math.min(1, power));
        return (int) (MOST * Math.min(1, p * 8) * (0.35 + 0.65 * p));
    }

    /**
     * @param corners for each flake four times x, y, z from the eye, u, v
     * @param alpha   one for each flake
     * @param cameX   blocks the wind has come so far
     * @param fallen  blocks that a flake has sunk so far
     * @param windX   blocks a second
     * @return flakes written
     */
    public static int fill(float[] corners, float[] alpha, int count, double eyeX, double eyeY, double eyeZ, double cameX, double cameZ, double fallen, double windX, double windZ,
                           Gusts gusts, double partial, Open open) {
        int n = 0;
        for (int i = 0; i < count; i++) {
            double own = 0.8 + 0.4 * unit(i, 3), sink = 0.6 + 0.8 * unit(i, 4);
            double x = wrap(unit(i, 0) * 2 * HALF + cameX * own - eyeX, HALF), z = wrap(unit(i, 1) * 2 * HALF + cameZ * own - eyeZ, HALF);
            double y = wrap(unit(i, 2) * 2 * HIGH - fallen * sink - eyeY, HIGH);
            y += 0.25 * Math.sin((cameX + cameZ) * 0.5 + i);
            double far = Math.sqrt(x * x + y * y + z * z);
            if (far < 0.8) continue;
            double edge = Math.max(Math.max(Math.abs(x), Math.abs(z)) / HALF, Math.abs(y) / (HIGH + 0.25));
            double a = Math.min(1, (1 - edge) * 5) * Math.min(1, (far - 0.8) / 1.5) * Math.min(1, Math.max(0.2, 1.6 * gusts.at(eyeX + x, eyeZ + z, partial, 1) - 0.8));
            if (a < 0.02 || !open.at(eyeX + x, eyeY + y, eyeZ + z)) continue;
            double size = 0.014 + 0.034 * unit(i, 5) * unit(i, 6);
            streak(corners, n * 20, x, y, z, windX * own * SHOWN, -sink * 1.5 * SHOWN, windZ * own * SHOWN, size);
            alpha[n++] = (float) (0.9 * a);
        }
        return n;
    }

    /** A quad round (x, y, z), seen from (0, 0, 0): (dx, dy, dz) long, never shorter than wide, {@code size} is half its width. */
    public static void streak(float[] out, int at, double x, double y, double z, double dx, double dy, double dz, double size) {
        // Only the part of its way across the view is seen; coming straight at the eye it is a dot.
        double far = Math.sqrt(x * x + y * y + z * z), toward = (dx * x + dy * y + dz * z) / (far * far);
        dx -= toward * x; dy -= toward * y; dz -= toward * z;
        double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (length < 1e-6) {
            double flat = Math.hypot(x, z);
            dx = flat < 1e-6 ? 1e-6 : z / flat * 1e-6; dy = 0; dz = flat < 1e-6 ? 0 : -x / flat * 1e-6;
            length = 1e-6;
        }
        double half = (length / 2 + size) / length;
        dx *= half; dy *= half; dz *= half;
        double sx = dy * z - dz * y, sy = dz * x - dx * z, sz = dx * y - dy * x, s = size / Math.sqrt(sx * sx + sy * sy + sz * sz);
        sx *= s; sy *= s; sz *= s;
        for (int k = 0; k < 4; k++) {
            int e = k == 1 || k == 2 ? 1 : -1, w = k >= 2 ? 1 : -1, c = at + k * 5;
            out[c] = (float) (x + e * dx + w * sx);
            out[c + 1] = (float) (y + e * dy + w * sy);
            out[c + 2] = (float) (z + e * dz + w * sz);
            out[c + 3] = (e + 1) / 2f;
            out[c + 4] = (w + 1) / 2f;
        }
    }

    /** Colour of the flakes in fog of this colour: a little brighter by day and by night, or nobody would see them. */
    public static float[] tint(float[] fog) {
        float[] c = new float[3];
        for (int i = 0; i < 3; i++) c[i] = Math.min(1, fog[i] * 1.4f + 0.05f);
        return c;
    }

    /** What a gust makes of the sight in a blizzard: x1 on average wind, less in a gust, up to nearly double in a lull. */
    public static double sight(double gust) {
        double d = gust - 1;
        return Math.max(0.62, Math.min(1.9, d < 0 ? 1 - 1.9 * d : 1 - 0.8 * d));
    }

    private static double wrap(double v, double half) {
        return v - Math.floor(v / (2 * half)) * 2 * half - half;
    }

    private static double unit(int i, int k) {
        return (Gusts.hash(i, k, 11) + 1) / 2;
    }
}
