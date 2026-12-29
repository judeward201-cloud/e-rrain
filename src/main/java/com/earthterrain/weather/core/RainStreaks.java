package com.earthterrain.weather.core;

import java.util.Random;

/** The picture of rain close by, one block wide and four high: thin streaks, faint at their upper end and bright at the drop. Repeats without a seam. */
public final class RainStreaks {
    public static final int WIDTH = 64, HEIGHT = 256;
    private static final int COUNT = 20;

    private RainStreaks() {}

    /** Row-major, 0xAABBGGRR: pale, tinted when it is drawn. */
    public static int[] picture() {
        float[] alpha = new float[WIDTH * HEIGHT];
        Random r = new Random(7);
        for (int k = 0; k < COUNT; k++) {
            // One in each strip, so that they never clump.
            float x = (k + 0.15f + 0.7f * r.nextFloat()) * WIDTH / COUNT, near = r.nextFloat();
            int head = (int) ((k * 0.618034 % 1 + 0.06 * r.nextFloat()) * HEIGHT), length = (int) (26 + 50 * near);
            for (int i = 0; i < length; i++) {
                float along = 1 - i / (float) length, a = (0.35f + 0.6f * near) * (float) Math.pow(along, 1.5) + (i < 3 ? 0.15f : 0);
                for (int side = -1; side <= 1; side++) {
                    int px = Math.floorMod((int) x + side, WIDTH), py = Math.floorMod(head - i, HEIGHT);
                    float part = side == 0 ? 1 : 0.22f * near;
                    alpha[py * WIDTH + px] = Math.max(alpha[py * WIDTH + px], a * part);
                }
            }
        }
        int[] out = new int[alpha.length];
        for (int i = 0; i < out.length; i++) out[i] = Math.round(255 * Math.min(1, alpha[i])) << 24 | 0xF5E8DA; // 218, 232, 245
        return out;
    }

    /**
     * A sheet of rain or snow in the column round (x, z), from {@code bottom} to {@code top}, all from the eye: four corners of x, y, z, u, v. (halfX, halfZ)
     * is half its width, {@code u} shifts the picture sideways; it leans by {@code slant} round the height of the eye.
     */
    public static void sheet(float[] out, double x, double z, double halfX, double halfZ, float top, float bottom, double[] slant, float u, float vTop, float vBottom) {
        for (int k = 0; k < 4; k++) {
            boolean high = k < 2, right = k == 1 || k == 2;
            float y = high ? top : bottom;
            out[k * 5] = (float) (x + (right ? halfX : -halfX) - slant[0] * y);
            out[k * 5 + 1] = y;
            out[k * 5 + 2] = (float) (z + (right ? halfZ : -halfZ) - slant[1] * y);
            out[k * 5 + 3] = u + (right ? 1 : 0);
            out[k * 5 + 4] = high ? vTop : vBottom;
        }
    }

    /** Colour of the drops: they gather the light of the whole sky, so they stay brighter than the storm {@code grey} behind them. */
    public static float[] tint(float[] grey, float storm) {
        float[] c = new float[3];
        float t = 0.6f * Math.max(0, Math.min(1, storm));
        for (int i = 0; i < 3; i++) c[i] = Math.min(1, (1 - t) + Math.min(1, grey[i] * 2.1f + 0.06f) * t);
        return c;
    }

    /** Share of the drops' strength in a sheet this many blocks away: right at the eye they would be broad smears. */
    public static float close(double distance) {
        return (float) Math.min(1, 0.15 + distance / 4.5);
    }

    /** How much more of a drop is seen beside a lamp: {@code block} light 0..15. */
    public static float lit(int block) {
        return 1 + 0.6f * Math.max(0, Math.min(15, block)) / 15;
    }

    /** Chance 0..1 that a try makes a streak on a wall: some water always runs down, more where the wind drives rain against it (blocks/s toward the wall). */
    public static float wall(double wind) {
        return (float) Math.max(0.12, Math.min(1, 0.12 + wind / 12));
    }
}
