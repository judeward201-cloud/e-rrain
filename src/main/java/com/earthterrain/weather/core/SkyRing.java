package com.earthterrain.weather.core;

/**
 * Cover and storm strength toward 16 points of the compass, from the simulated weather 1 and 3 km away: the sky is dark on
 * the storm's side and bright on the other. Followed smoothly.
 */
public final class SkyRing {
    public static final int POINTS = 16;
    private static final double NEAR = 1000, FAR = 3000, FAR_SHARE = 0.65, FOLLOW = 4;

    /** How grey and how stormy the sky is over a place with this weather, each 0..1. */
    public interface Look {
        float overcast(float cover, float storm);

        float storm(float instability, float precip);
    }

    private final float[] values = new float[POINTS * 2];
    private final CloudShape.Weather w = new CloudShape.Weather();
    private boolean known;

    /** Moves towards the field round (x, z), {@code seconds} after the last call. */
    public void follow(CloudField f, double x, double z, double seconds, Look look) {
        float share = known ? (float) (1 - Math.exp(-Math.max(0, seconds) / FOLLOW)) : 1;
        for (int i = 0; i < POINTS; i++) {
            double a = 2 * Math.PI * i / POINTS;
            float grey = 0, storm = 0;
            for (int k = 0; k < 2; k++) {
                double d = k == 0 ? NEAR : FAR;
                f.at(x + Math.cos(a) * d, z + Math.sin(a) * d, w);
                float part = (float) (k == 0 ? 1 - FAR_SHARE : FAR_SHARE), s = look.storm((float) w.instab, (float) w.rain);
                grey += part * look.overcast((float) w.cover, s);
                storm += part * s;
            }
            values[i * 2] += (grey - values[i * 2]) * share;
            values[i * 2 + 1] += (storm - values[i * 2 + 1]) * share;
        }
        known = true;
    }

    public void reset() {
        known = false;
    }

    /** The same all round: a sky without sides. */
    public void even(float grey, float storm) {
        for (int i = 0; i < POINTS; i++) {
            values[i * 2] = grey;
            values[i * 2 + 1] = storm;
        }
        known = true;
    }

    /** Two numbers per point, grey and storm; point 0 is east (+x), then toward south (+z). */
    public float[] values() {
        return values;
    }

    /** Value {@code c} (0 grey, 1 storm) toward (dx, dz), softly between the points as in sky.fsh. */
    public float toward(double dx, double dz, int c) {
        double p = (Math.atan2(dz, dx) / (2 * Math.PI) + 1) * POINTS;
        int i = (int) Math.floor(p);
        double t = p - i;
        t = t * t * (3 - 2 * t);
        return (float) (values[Math.floorMod(i, POINTS) * 2 + c] * (1 - t) + values[Math.floorMod(i + 1, POINTS) * 2 + c] * t);
    }
}
