package com.earthterrain.weather.core;

/**
 * What the weather does to the ground at one column (G2.2.2): snow layers and surface ice that come and go with the
 * simulated temperature, snowfall and snowpack. Plain rules, no Minecraft.
 */
public final class SurfaceWeather {
    private SurfaceWeather() {}

    /** Temperature drop per block of height: GenSettings.lapseRate 0.65 × the 50 °C range of the temperature maps per 1,000 blocks. */
    public static final double LAPSE = 0.0325;
    /** Centimetres of simulated snowpack per block layer of snow. */
    static final double CM_PER_LAYER = 10;

    /** Precipitation from which rain or snow counts as falling (the maps, the client and the game rules agree on it). */
    public static final double FALLS = 0.02;

    /** A thunderstorm: unstable air and heavy rain. The client's thunder darkness starts at the same point. */
    public static boolean thunders(double instability, double precip) {
        return instability > 8 && precip > 0.5;
    }

    /** Vanilla's sky darkness (Level.updateSkyBrightness) under a full thunderstorm; {@code timeOfDay} 0 = noon, 0.5 = midnight. */
    public static int stormDarken(double timeOfDay) {
        double sun = 0.5 + 2 * Math.max(-0.25, Math.min(0.25, Math.cos(timeOfDay * 2 * Math.PI)));
        double rain = 1 - 5 / 16.0, thunder = 1 - 5 / 16.0;
        return (int) ((1 - sun * rain * thunder) * 11);
    }

    /** Air temperature (°C) at block (x, z), y blocks above the sea: the grid's value belongs to its ground height. */
    public static double tempAt(AtmosphereGrid g, double x, double y, double z) {
        double fi = Math.max(0, Math.min(g.n - 1.001, (x - g.originX) / g.cs - 0.5)), fj = Math.max(0, Math.min(g.n - 1.001, (z - g.originZ) / g.cs - 0.5));
        int i = (int) fi, j = (int) fj, k = j * g.n + i;
        double fx = fi - i, fz = fj - j;
        double ground = (Math.max(0, g.cHeight[k]) * (1 - fx) + Math.max(0, g.cHeight[k + 1]) * fx) * (1 - fz)
                + (Math.max(0, g.cHeight[k + g.n]) * (1 - fx) + Math.max(0, g.cHeight[k + g.n + 1]) * fx) * fz;
        return g.sampleAt(g.t, x, z) - (y - ground) * LAPSE;
    }

    /** A copy of the grid fields the rules need, safe to read while the next step runs. */
    public static final class Snapshot {
        private final int originX, originZ, cs, n;
        private final float[] t, snow, precip, height, u, v, uUp, vUp, instab, top;
        private final byte[] ptype;
        private final SkippedDays skipped;

        public Snapshot(AtmosphereGrid g) {
            originX = g.originX; originZ = g.originZ; cs = g.cs; n = g.n;
            t = g.t.clone(); snow = g.snow.clone(); precip = g.precip.clone(); height = g.cHeight.clone();
            u = g.u.clone(); v = g.v.clone(); uUp = g.uUp.clone(); vUp = g.vUp.clone(); instab = g.instab.clone();
            top = g.cloudTop.clone(); ptype = g.ptype.clone();
            skipped = g.skipped == null ? null : g.skipped.copy();
        }

        /** Weather at block (x, z) for ground at height y, or null outside the grid. */
        public Column at(double x, double y, double z) {
            double fi = (x - originX) / cs - 0.5, fj = (z - originZ) / cs - 0.5;
            if (fi < 0 || fj < 0 || fi >= n - 1 || fj >= n - 1) return null;
            int i = (int) fi, j = (int) fj, k = j * n + i;
            double fx = fi - i, fz = fj - j;
            // The grid's temperature belongs to its cell's ground height (at sea: the surface, not the sea floor).
            double temp = lerp(t, k, fx, fz), ground = lerpHeight(k, fx, fz);
            return new Column(temp - (y - ground) * LAPSE, lerp(snow, k, fx, fz), lerp(precip, k, fx, fz));
        }

        /** What the last jump did at block (x, z) for ground at height y that is {@code warm} °C warmer than the air; null if unknown. */
        Skipped skippedAt(double x, double y, double z, double warm) {
            double fi = (x - originX) / cs - 0.5, fj = (z - originZ) / cs - 0.5;
            if (skipped == null || fi < 0 || fj < 0 || fi >= n - 1 || fj >= n - 1) return null;
            int i = (int) fi, j = (int) fj, k = j * n + i;
            return skipped.at(k, fi - i, fj - j, warm - (y - lerpHeight(k, fi - i, fj - j)) * LAPSE);
        }

        /** Lowest snowpack (cm) at block (x, z) since the last jump began; no limit if unknown. */
        double leastSnowCm(double x, double z) {
            double fi = (x - originX) / cs - 0.5, fj = (z - originZ) / cs - 0.5;
            if (skipped == null || fi < 0 || fj < 0 || fi >= n - 1 || fj >= n - 1) return Double.MAX_VALUE;
            int i = (int) fi, j = (int) fj;
            return skipped.least(j * n + i, fi - i, fj - j);
        }

        /**
         * What falls on block (x, z) at height y: {@link PrecipKind} NONE, RAIN or SNOW, by the same rule as the client draws.
         * NONE above the clouds and outside the grid. Allocates nothing; any thread.
         */
        int kindAt(int x, double y, int z) {
            double fi = (x + 0.5 - originX) / cs - 0.5, fj = (z + 0.5 - originZ) / cs - 0.5;
            if (fi < 0 || fj < 0 || fi >= n - 1 || fj >= n - 1) return PrecipKind.NONE;
            byte type = ptype[(int) (fj + 0.5) * n + (int) (fi + 0.5)]; // the cell the block lies in, as the client is told
            if (type == AtmosphereGrid.NONE) return PrecipKind.NONE;
            int i = (int) fi, j = (int) fj, k = j * n + i;
            double fx = fi - i, fz = fj - j;
            if (lerp(precip, k, fx, fz) <= FALLS || y > lerp(top, k, fx, fz)) return PrecipKind.NONE;
            return PrecipKind.at(type, lerp(t, k, fx, fz) - (y - lerpHeight(k, fx, fz)) * LAPSE, 0, PrecipKind.column(x, z));
        }

        /** Whether a thunderstorm stands over block (x, z). Allocates nothing; any thread. */
        boolean thunderAt(int x, int z) {
            double fi = (x + 0.5 - originX) / cs - 0.5, fj = (z + 0.5 - originZ) / cs - 0.5;
            if (fi < 0 || fj < 0 || fi >= n - 1 || fj >= n - 1) return false;
            int i = (int) fi, j = (int) fj, k = j * n + i;
            return thunders(lerp(instab, k, fi - i, fj - j), lerp(precip, k, fi - i, fj - j));
        }

        /** The storm over block (x, z), or null when there is neither thunder nor hail. Any thread. */
        Storm stormAt(int x, int z) {
            double fi = (x + 0.5 - originX) / cs - 0.5, fj = (z + 0.5 - originZ) / cs - 0.5;
            if (fi < 0 || fj < 0 || fi >= n - 1 || fj >= n - 1) return null;
            int i = (int) fi, j = (int) fj, k = j * n + i;
            double in = lerp(instab, k, fi - i, fj - j), pr = lerp(precip, k, fi - i, fj - j);
            boolean hail = ptype[(int) (fj + 0.5) * n + (int) (fi + 0.5)] == AtmosphereGrid.HAIL && pr > FALLS; // the cell, as in kindAt
            return hail || thunders(in, pr) ? new Storm(in, pr, hail) : null;
        }

        /** Wind at (x, y, z) in blocks/s toward +x and +z, and how rough the air is (0-1); null outside the grid. */
        public Wind windAt(double x, double y, double z) {
            double fi = (x - originX) / cs - 0.5, fj = (z - originZ) / cs - 0.5;
            if (fi < 0 || fj < 0 || fi >= n - 1 || fj >= n - 1) return null;
            int i = (int) fi, j = (int) fj, k = j * n + i;
            double fx = fi - i, fz = fj - j, up = AtmosphereGrid.upperShare(y);
            double wu = lerp(u, k, fx, fz), wv = lerp(v, k, fx, fz);
            if (up > 0) { wu += (lerp(uUp, k, fx, fz) - wu) * up; wv += (lerp(vUp, k, fx, fz) - wv) * up; }
            return new Wind(10 * wu, 10 * wv, WindForce.roughness(lerp(instab, k, fx, fz), lerp(precip, k, fx, fz)));
        }

        private double lerp(float[] f, int k, double fx, double fz) {
            return (f[k] * (1 - fx) + f[k + 1] * fx) * (1 - fz) + (f[k + n] * (1 - fx) + f[k + n + 1] * fx) * fz;
        }

        private double lerpHeight(int k, double fx, double fz) {
            return (h(k) * (1 - fx) + h(k + 1) * fx) * (1 - fz) + (h(k + n) * (1 - fx) + h(k + n + 1) * fx) * fz;
        }

        private double h(int k) {
            return Math.max(0, height[k]);
        }
    }

    /** Snapshots of all active grids (G2.1.29): each place is read from the grid that has it nearest its middle. */
    public static final class Snapshots {
        private final Snapshot[] all;

        public Snapshots(java.util.List<AtmosphereGrid> grids) {
            all = grids.stream().map(Snapshot::new).toArray(Snapshot[]::new);
        }

        private Snapshot over(double x, double z) {
            Snapshot best = null;
            double most = 0;
            for (Snapshot s : all) {
                double w = s.n * (double) s.cs;
                double in = Math.min(Math.min(x - s.originX, z - s.originZ), Math.min(s.originX + w - x, s.originZ + w - z));
                if (in > most) { best = s; most = in; }
            }
            return best;
        }

        /** {@link Snapshot#at} of the grid there, or null outside all grids. */
        public Column at(double x, double y, double z) {
            Snapshot s = over(x, z);
            return s == null ? null : s.at(x, y, z);
        }

        /** The last long jump over (x, z), a number that is the same in all grids, or 0 if there was none. */
        public long skipId(double x, double z) {
            Snapshot s = over(x, z);
            return s == null || s.skipped == null ? 0 : s.skipped.id;
        }

        /** The last long jump anywhere, or 0. */
        public long lastSkip() {
            long id = 0;
            for (Snapshot s : all) if (s.skipped != null && (id == 0 || s.skipped.id > id)) id = s.skipped.id;
            return id;
        }

        /** {@link Snapshot#skippedAt} of the grid there. */
        public Skipped skippedAt(double x, double y, double z, double warm) {
            Snapshot s = over(x, z);
            return s == null ? null : s.skippedAt(x, y, z, warm);
        }

        /** {@link Snapshot#leastSnowCm} of the grid there. */
        public double leastSnowCm(double x, double z) {
            Snapshot s = over(x, z);
            return s == null ? Double.MAX_VALUE : s.leastSnowCm(x, z);
        }

        /** What falls on block (x, z) at height y above the sea ({@link PrecipKind}); NONE where no weather is simulated. */
        public int kindAt(int x, double y, int z) {
            Snapshot s = over(x + 0.5, z + 0.5);
            return s == null ? PrecipKind.NONE : s.kindAt(x, y, z);
        }

        /** Whether a thunderstorm stands over block (x, z); false where no weather is simulated. */
        public boolean thunderAt(int x, int z) {
            Snapshot s = over(x + 0.5, z + 0.5);
            return s != null && s.thunderAt(x, z);
        }

        /** The storm over block (x, z), for the hazards (G2.5.1); null when there is neither thunder nor hail, or no weather is simulated. */
        public Storm stormAt(int x, int z) {
            Snapshot s = over(x + 0.5, z + 0.5);
            return s == null ? null : s.stormAt(x, z);
        }

        /** {@link Snapshot#windAt} of the grid there, or null outside all grids. */
        public Wind windAt(double x, double y, double z) {
            Snapshot s = over(x, z);
            return s == null ? null : s.windAt(x, y, z);
        }
    }

    /** What skipped days did to a column: layers of old snow melted, and layers of new snow that lie there now. */
    public record Skipped(double gone, double fresh) {}

    /** A thunderstorm or hailstorm over one place: instability of the air, precipitation (0-2) and whether hail falls (as rain high up where it is cold). */
    public record Storm(double instability, double precip, boolean hail) {}

    /** Wind in blocks/s and roughness of the air, 0-1. */
    public record Wind(double u, double v, double roughness) {}

    /** Weather at one column: temperature at its height (°C), the cell's snowpack (cm) and precipitation intensity. */
    public record Column(double tempC, double snowCm, double precip) {}

    /** Layers of snow flat, open ground may carry now (0-{@code maxLayers}), for the weather tool; the game uses {@link GroundSnow}. */
    public static int targetLayers(Column c, int maxLayers) {
        if (c.tempC > 0.5) return 0;
        boolean falling = c.precip > 0.02;
        if (!falling && c.snowCm < 2) return 0;
        return Math.min(maxLayers, 1 + (int) (c.snowCm / CM_PER_LAYER));
    }

    /** Biome base temperature from which a biome counts as warm: savanna, desert, badlands, jungle, scrub. */
    public static final float WARM_BIOME = 0.95f;
    /** Column temperature (°C) a warm biome must be at or below before snow lies there: a real cold snap, not shade and noise (G1.4.7.9). */
    public static final double WARM_SNOW_MAX_C = -1;

    /** Still surface water freezes below -3 °C. */
    public static boolean freezes(Column c) {
        return c.tempC < -3;
    }

    /** Surface ice melts above +2 °C, faster the warmer it is. */
    public static boolean thaws(Column c, double roll) {
        return c.tempC > 2 && roll < Math.min(1, c.tempC / 12);
    }
}
