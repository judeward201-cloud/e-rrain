package com.earthterrain.weather.core;

import com.earthterrain.gen.core.GenSettings;
import com.earthterrain.gen.core.Simplex;
import com.earthterrain.gen.core.Terrain;
import com.earthterrain.gen.core.WorldNoise;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The seasonal jet stream (spec "Jet stream"): a fast upper wind along the seed's polar front. Deterministic: it
 * depends only on the seed, the position and the day, never on the grid window or the save.
 *
 * <p>Large-scale temperature T = smoothed unclamped sun map - lapse × smoothed base height (height sampled a few km
 * upstream, which leaves a trough in the lee of ranges). The core is the contour T = seasonal threshold, shifted
 * across the jet by slow seeded meanders. The wind blows along the contour with the cold side on the Coriolis spin
 * side, and falls off across the core.
 */
public final class JetStream {
    /** Region-free fields the jet is built from. Must be thread-safe and deterministic. */
    public interface Fields {
        /** Unclamped sun value (~0-1). */
        double sun(double x, double z);
        /** Base ground height above sea level, blocks (≤ 0 is sea). */
        double height(double x, double z);
    }

    /** Smoothing lattice spacing and Gaussian width, blocks. */
    public static double LATTICE = 1024, SMOOTH_SIGMA = 6000;
    /** Seasonal threshold in sun units: mean, and how far it moves (winter higher = toward warm ground). */
    public static double THRESHOLD = 0.80, THRESHOLD_SWING = 0.12;
    /** Core speed in winter, weather units (1 ≈ 10 m/s); summer is SUMMER_STRENGTH × that. */
    public static double CORE_SPEED = 4.0, SUMMER_STRENGTH = 0.6;
    /** Gaussian half-width of the jet across its core, blocks. */
    public static double WIDTH = 2500;
    /** How far upstream the height term is sampled, blocks. */
    public static double UPSTREAM = 3000;
    /** Meanders: wavelength, amplitude (blocks), and how many days a wave takes to drift one wavelength. */
    public static double MEANDER_WAVELENGTH = 20000, MEANDER_AMPLITUDE = 3000, MEANDER_DAYS = 6;

    /**
     * Gradient (sun units per block) that gives the full core speed: thermal wind grows with the temperature contrast,
     * so a contour through nearly flat temperature carries little wind (and its noisy direction does not matter).
     */
    public static double FULL_GRADIENT = 1.6e-5;

    private final Fields fields;
    private final double lapsePerBlock;
    private final int spin;
    /** The world's seed. */
    final long seed;
    private final Simplex meander;
    /**
     * Direction the meander waves drift, fixed per seed. Drifting along the local jet direction multiplied a direction
     * that turns by a drift of hundreds of km, which tore the jet into noise.
     */
    private final double driftX, driftZ;
    private final ConcurrentHashMap<Long, double[]> smooth = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, double[]> raw = new ConcurrentHashMap<>();

    /**
     * @param lapsePerKm temperature drop per 1,000 blocks, sun units ({@link GenSettings#lapseRate()})
     * @param spin       Coriolis side: +1 deflects right (cold air on the left of the wind), -1 left
     */
    public JetStream(Fields fields, double lapsePerKm, int spin, long seed) {
        this.fields = fields;
        this.lapsePerBlock = lapsePerKm / 1000;
        this.spin = spin >= 0 ? 1 : -1;
        this.seed = seed;
        this.meander = new Simplex(seed ^ 0x1E7_57E4L);
        double a = 2 * Math.PI * Simplex.hash01(seed ^ 0xD81F7L, 0, 0);
        this.driftX = Math.cos(a);
        this.driftZ = Math.sin(a);
    }

    /** The jet of a world: the generator's sun noise (unclamped) and base height. */
    public static JetStream of(WorldNoise wn, GenSettings s) {
        Fields f = new Fields() {
            @Override
            public double sun(double x, double z) {
                double zs = s.sunZoneSize();
                return 0.86 + s.globalWarmth() + 1.15 * wn.sun.fbm(x / zs, z / zs, 3);
            }

            @Override
            public double height(double x, double z) {
                return Terrain.heightAt(wn, s, x, z, 0);
            }
        };
        return new JetStream(f, s.lapseRate(), wn.coriolisSign, wn.seed);
    }

    /** Jet at one point. */
    public static final class Sample {
        /** Upper wind added by the jet, weather units (1 ≈ 10 m/s). */
        public double u, v, speed;
        /** Signed distance from the core, blocks: positive on the warm side. Large when there is no jet nearby. */
        public double distance;
        /** Large-scale temperature here (sun units) and the season's threshold. */
        public double temp, threshold;
        /** Large-scale temperature gradient, sun units per block. */
        public double gradient;
    }

    /** Threshold for a day: higher in winter (the cold side expands), lower in summer. */
    public static double threshold(double day, double yearDays) {
        return THRESHOLD - THRESHOLD_SWING * Season.factor(day, yearDays);
    }

    /** Core strength for a day: 1 in mid-winter, SUMMER_STRENGTH in mid-summer. */
    public static double strength(double day, double yearDays) {
        double f = Season.factor(day, yearDays);
        return 1 - (1 - SUMMER_STRENGTH) * (f + 1) / 2;
    }

    public Sample sample(double x, double z, double day, double yearDays) {
        return sample(x, z, day, yearDays, new Sample());
    }

    public Sample sample(double x, double z, double day, double yearDays, Sample out) {
        // Direction from the plain (no-offset) temperature, to find "upstream".
        double h = 512;
        double gx0 = (temp0(x + h, z) - temp0(x - h, z)) / (2 * h);
        double gz0 = (temp0(x, z + h) - temp0(x, z - h)) / (2 * h);
        double g0 = Math.hypot(gx0, gz0);
        double ax = 0, az = 0; // along-jet unit vector
        if (g0 > 1e-12) { ax = spin * gz0 / g0; az = -spin * gx0 / g0; }
        // Offsets fade out where the gradient (and so the direction) is weak, so they never jump.
        double fade = Math.min(1, g0 / FULL_GRADIENT);

        // Meanders: shift the core across the jet by a slow wave drifting along it.
        double shift = 0;
        if (g0 > 1e-12) {
            double drift = day / MEANDER_DAYS * MEANDER_WAVELENGTH;
            double mx = (x - driftX * drift) / MEANDER_WAVELENGTH, mz = (z - driftZ * drift) / MEANDER_WAVELENGTH;
            shift = MEANDER_AMPLITUDE * meander.noise(mx * 1.6, mz * 1.6);
        }
        // Moving the sample point instead tore the jet into noise where the gradient turns; this shifts the core
        // itself, smoothly.
        shift *= fade;
        double px = x, pz = z;
        double ux = ax * UPSTREAM * fade, uz = az * UPSTREAM * fade;

        double t = temp(px, pz, ux, uz);
        double gx = (temp(px + h, pz, ux, uz) - temp(px - h, pz, ux, uz)) / (2 * h);
        double gz = (temp(px, pz + h, ux, uz) - temp(px, pz - h, ux, uz)) / (2 * h);
        double g = Math.hypot(gx, gz);
        double thr = threshold(day, yearDays);
        out.temp = t;
        out.threshold = thr;
        out.gradient = g;
        if (g < 1e-12) {
            out.u = out.v = out.speed = 0;
            out.distance = Double.POSITIVE_INFINITY;
            return out;
        }
        double d = (t - thr) / g + shift;
        double sp = CORE_SPEED * strength(day, yearDays) * Math.min(1, g / FULL_GRADIENT) * Math.exp(-(d / WIDTH) * (d / WIDTH));
        out.gradient = g;
        out.distance = d;
        out.speed = sp;
        out.u = sp * spin * gz / g;
        out.v = -sp * spin * gx / g;
        return out;
    }

    /** Large-scale temperature with the height term taken from (x - ux, z - uz). */
    private double temp(double x, double z, double ux, double uz) {
        return smoothed(x, z, 0) - lapsePerBlock * smoothed(x - ux, z - uz, 1);
    }

    private double temp0(double x, double z) {
        return temp(x, z, 0, 0);
    }

    /** Bilinear read of the smoothed lattice; k = 0 sun, 1 height. */
    private double smoothed(double x, double z, int k) {
        double fx = x / LATTICE, fz = z / LATTICE;
        int i = (int) Math.floor(fx), j = (int) Math.floor(fz);
        double tx = fx - i, tz = fz - j;
        double a = node(i, j)[k], b = node(i + 1, j)[k], c = node(i, j + 1)[k], d = node(i + 1, j + 1)[k];
        return (a * (1 - tx) + b * tx) * (1 - tz) + (c * (1 - tx) + d * tx) * tz;
    }

    private static long key(int i, int j) {
        return ((long) i << 32) ^ (j & 0xFFFFFFFFL);
    }

    private double[] node(int i, int j) {
        double[] v = smooth.get(key(i, j));
        if (v != null) return v;
        double s = SMOOTH_SIGMA / LATTICE;
        int r = (int) Math.ceil(2 * s);
        double ws = 0, sun = 0, hh = 0;
        for (int dj = -r; dj <= r; dj++) {
            for (int di = -r; di <= r; di++) {
                double w = Math.exp(-(di * di + dj * dj) / (2 * s * s));
                double[] rv = rawNode(i + di, j + dj);
                ws += w; sun += w * rv[0]; hh += w * rv[1];
            }
        }
        v = new double[] {sun / ws, hh / ws};
        if (smooth.size() > 200_000) smooth.clear();
        smooth.put(key(i, j), v);
        return v;
    }

    private double[] rawNode(int i, int j) {
        double[] v = raw.get(key(i, j));
        if (v != null) return v;
        double x = i * LATTICE, z = j * LATTICE;
        v = new double[] {fields.sun(x, z), Math.max(0, fields.height(x, z))};
        if (raw.size() > 400_000) raw.clear();
        raw.put(key(i, j), v);
        return v;
    }
}
