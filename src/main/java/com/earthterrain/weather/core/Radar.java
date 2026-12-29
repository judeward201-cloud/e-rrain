package com.earthterrain.weather.core;

import java.util.ArrayList;
import java.util.List;

/**
 * A weather-radar picture centred on a point: precipitation (intensity and type), cloud cover and land/sea, sampled
 * from the fine active grid where it covers the point and from the background grid beyond, plus the lows and fronts in
 * range. Plain data, so the server can build it off the weather thread's grids and send it to a client.
 */
public final class Radar {
    /** Pixels per side of the picture. */
    public static final int SIZE = 64;
    /** View radius in blocks for each zoom step: local (fine grid), regional, wide (background grid). */
    public static final int[] RANGES = {3000, 8000, 16000};

    public final int centreX, centreZ, radius;
    /** Per pixel, row-major, z downwards: precipitation 0..255 (0 = none, 255 = 2 mm-ish), type, cover 0..255, water. */
    public final byte[] precip, ptype, cover;
    public final boolean[] water;
    public final List<Front> lows;

    /** A low with its fronts, in blocks relative to the centre. Fronts are null for lows without them. */
    public record Front(float x, float z, float depth, boolean tropical, float[] cold, float[] warm) {}

    public Radar(int centreX, int centreZ, int radius, byte[] precip, byte[] ptype, byte[] cover, boolean[] water, List<Front> lows) {
        this.centreX = centreX; this.centreZ = centreZ; this.radius = radius;
        this.precip = precip; this.ptype = ptype; this.cover = cover; this.water = water; this.lows = lows;
    }

    /** Blocks per pixel. */
    public double scale() {
        return 2.0 * radius / SIZE;
    }

    /** Samples the two grids around (cx, cz). */
    public static Radar sample(AtmosphereGrid active, AtmosphereGrid background, int cx, int cz, int radius) {
        return sample((x, z) -> active != null && active.cellAt(x, z) >= 0 ? active : background,
                background != null ? background : active, cx, cz, radius);
    }

    /** Samples the grid {@code grids} gives for each pixel; the lows are those {@code owner} knows. */
    public static Radar sample(WeatherGrids.ByPlace grids, AtmosphereGrid owner, int cx, int cz, int radius) {
        int c = SIZE * SIZE;
        byte[] pr = new byte[c], ty = new byte[c], cv = new byte[c];
        boolean[] wa = new boolean[c];
        double step = 2.0 * radius / SIZE;
        for (int j = 0; j < SIZE; j++) for (int i = 0; i < SIZE; i++) {
            double x = cx - radius + (i + 0.5) * step, z = cz - radius + (j + 0.5) * step;
            AtmosphereGrid g = grids.at(x, z);
            int k = g == null ? -1 : g.cellAt(x, z);
            int p = j * SIZE + i;
            if (k < 0) continue;
            pr[p] = (byte) Math.round(Math.min(1, g.sampleAt(g.precip, x, z) / 2) * 255);
            ty[p] = g.ptype[k] != AtmosphereGrid.NONE || pr[p] == 0 ? g.ptype[k] : kindNear(g, x, z);
            cv[p] = (byte) Math.round(Math.min(1, Math.max(0, g.sampleAt(g.cover, x, z))) * 255);
            wa[p] = g.isWater(k);
        }
        List<Front> lows = new ArrayList<>();
        if (owner != null) {
            int spin = owner.settings.spin();
            for (AtmosphereGrid.Low l : owner.activeLows()) {
                double dx = l.x - cx, dz = l.z - cz;
                if (Math.abs(dx) > radius + 3 * l.radius || Math.abs(dz) > radius + 3 * l.radius) continue;
                float[] cold = null, warm = null;
                if (Fronts.strength(l) > 0.2) {
                    double[][] d = Fronts.directions(l, spin);
                    double s0 = 0.2 * l.radius, lc = Fronts.coldLength(l), lw = Fronts.warmLength(l);
                    cold = new float[] {(float) (dx + d[0][0] * s0), (float) (dz + d[0][1] * s0), (float) (dx + d[0][0] * lc), (float) (dz + d[0][1] * lc)};
                    warm = new float[] {(float) (dx + d[1][0] * s0), (float) (dz + d[1][1] * s0), (float) (dx + d[1][0] * lw), (float) (dz + d[1][1] * lw)};
                }
                lows.add(new Front((float) dx, (float) dz, (float) l.depth, l.tropical, cold, warm));
            }
        }
        return new Radar(cx, cz, radius, pr, ty, cv, wa, lows);
    }

    /** The zoom step {@code closer} steps nearer than {@code range} (negative = further out), stopping at both ends. */
    public static int zoomed(int range, int closer) {
        return Math.max(0, Math.min(RANGES.length - 1, range - closer));
    }

    /**
     * The picture as ARGB pixels, {@code px} of them per radar pixel each way: ground, cloud and echoes. Rain and cloud run smoothly
     * from one radar pixel to the next; the coast stays where it is, with a lighter edge.
     */
    public int[] picture(int px) {
        int w = SIZE * px;
        int[] out = new int[w * w];
        double[] by = new double[6];
        for (int y = 0; y < w; y++) for (int x = 0; x < w; x++) {
            int k = y / px * SIZE + x / px;
            double fx = Math.max(0, Math.min(SIZE - 1, (x + 0.5) / px - 0.5)), fy = Math.max(0, Math.min(SIZE - 1, (y + 0.5) / px - 0.5));
            int i = Math.min(SIZE - 2, (int) fx), j = Math.min(SIZE - 2, (int) fy);
            fx -= i; fy -= j;
            double rain = 0, cloud = 0;
            java.util.Arrays.fill(by, 0);
            for (int c = 0; c < 4; c++) {
                int n = (j + (c >> 1)) * SIZE + i + (c & 1);
                double share = ((c & 1) == 0 ? 1 - fx : fx) * (c < 2 ? 1 - fy : fy), pr = share * (precip[n] & 255);
                rain += pr;
                cloud += share * (cover[n] & 255) / 255;
                // Kinds cannot be mixed: the one that gives most here counts.
                if (ptype[n] > 0 && ptype[n] < by.length) by[ptype[n]] += pr;
            }
            int type = AtmosphereGrid.NONE;
            for (int t = 1; t < by.length; t++) if (by[t] > by[type]) type = t;
            int echo = colour((int) Math.round(rain), type);
            int colour = echo != 0 ? echo : lerp(water[k] ? 0xFF14233A : 0xFF1F2B20, 0xFF5A626A, cloud * 0.45);
            boolean coast = x % px == 0 && x > 0 && water[k] != water[k - 1] || y % px == 0 && y > 0 && water[k] != water[k - SIZE];
            out[y * w + x] = coast ? lerp(colour, 0xFFA0B0C0, 0.5) : colour;
        }
        return out;
    }

    /**
     * The intensity runs smoothly between the grid's cells and so reaches into dry ones: the kind there is that of the wettest cell
     * beside them, or the edge of a snowfall would show in the colour of rain.
     */
    private static byte kindNear(AtmosphereGrid g, double x, double z) {
        byte type = AtmosphereGrid.NONE;
        float most = 0;
        for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
            int o = g.cellAt(x + dx * g.cs, z + dz * g.cs);
            if (o >= 0 && g.ptype[o] != AtmosphereGrid.NONE && g.precip[o] > most) { most = g.precip[o]; type = g.ptype[o]; }
        }
        return type;
    }

    /** Radar colour (ARGB) for a precipitation byte and type, or 0 for none: green-yellow-red rain, blue-white snow. */
    public static int colour(int precip, int type) {
        if (precip < 4) return 0;
        double f = precip / 255.0;
        if (type == AtmosphereGrid.SNOW) return lerp(0xFF8FB8FF, 0xFFFFFFFF, f);
        if (type == AtmosphereGrid.SLEET || type == AtmosphereGrid.FREEZING_RAIN) return lerp(0xFFC080FF, 0xFFFF60C0, f);
        if (type == AtmosphereGrid.HAIL) return 0xFFFF30FF;
        if (f < 0.25) return lerp(0xFF2E8B3A, 0xFF3CD24A, f / 0.25);
        if (f < 0.5) return lerp(0xFF3CD24A, 0xFFF0E040, (f - 0.25) / 0.25);
        if (f < 0.75) return lerp(0xFFF0E040, 0xFFF08020, (f - 0.5) / 0.25);
        return lerp(0xFFF08020, 0xFFE02020, (f - 0.75) / 0.25);
    }

    static int lerp(int a, int b, double f) {
        f = Math.max(0, Math.min(1, f));
        int r = 0;
        for (int s = 0; s <= 24; s += 8) {
            int x = (a >>> s) & 255, y = (b >>> s) & 255;
            r |= ((int) Math.round(x + (y - x) * f) & 255) << s;
        }
        return r;
    }
}
