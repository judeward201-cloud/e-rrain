package com.earthterrain.weather.core;

/**
 * The simulated cloud around a point, on a world-anchored lattice: cover, rain, instability, cloud base and snow per node,
 * plus the wind that carries the clouds. Plain data: the server samples it, the client builds its cloud layer from it.
 */
public final class CloudField {
    /** Nodes per side and blocks between them: covers 5,120 blocks each way. */
    public static final int SIZE = 41, STEP = 256;
    /** Blocks of height per base unit, so a byte reaches Y 2,040. */
    public static final int BASE_UNIT = 8;
    public static final double MAX_RAIN = 2, MAX_INSTAB = 20;
    /** Cells the base is averaged over each way (twice), so the deck stays nearly level and summits stand out of it. */
    private static final int BLUR = 3;

    /** World position of node (0, 0). */
    public final int originX, originZ;
    /** Wind carrying the clouds, weather units (1 = 10 blocks/s). */
    public final float windU, windV;
    /** Per node, row-major, z downwards, unsigned bytes. */
    public final byte[] cover, rain, instab, base;
    /** Per node, how much of {@link #rain} falls as snow: 0 = all rain, 255 = all snow. */
    public final byte[] snow;
    /** Per node: fog 0..1, and the lowest ground round the node in {@link #BASE_UNIT} blocks of Y, on which it lies. */
    public final byte[] fog, floor;

    /** Without snow. */
    public CloudField(int originX, int originZ, float windU, float windV, byte[] cover, byte[] rain, byte[] instab, byte[] base) {
        this(originX, originZ, windU, windV, cover, rain, instab, base, new byte[SIZE * SIZE]);
    }

    /** Without fog. */
    public CloudField(int originX, int originZ, float windU, float windV, byte[] cover, byte[] rain, byte[] instab, byte[] base, byte[] snow) {
        this(originX, originZ, windU, windV, cover, rain, instab, base, snow, new byte[SIZE * SIZE], new byte[SIZE * SIZE]);
    }

    public CloudField(int originX, int originZ, float windU, float windV, byte[] cover, byte[] rain, byte[] instab, byte[] base, byte[] snow, byte[] fog, byte[] floor) {
        int c = SIZE * SIZE;
        if (fog.length != c || floor.length != c || snow.length != c || cover.length != c || rain.length != c || instab.length != c || base.length != c) throw new IllegalArgumentException("cloud field size");
        this.originX = originX; this.originZ = originZ; this.windU = windU; this.windV = windV;
        this.cover = cover; this.rain = rain; this.instab = instab; this.base = base; this.snow = snow; this.fog = fog; this.floor = floor;
    }

    /** Samples the fine grid where it reaches and the background grid beyond, around block (x, z). */
    public static CloudField sample(AtmosphereGrid active, AtmosphereGrid background, double x, double z) {
        return sample((wx, wz) -> background == null || active.cellAt(wx, wz) >= 0 ? active : background, x, z);
    }

    /** Samples the grid {@code grids} gives for each node (never null) around block (x, z). */
    public static CloudField sample(WeatherGrids.ByPlace grids, double x, double z) {
        int ox = (Math.floorDiv((int) Math.floor(x), STEP) - SIZE / 2) * STEP, oz = (Math.floorDiv((int) Math.floor(z), STEP) - SIZE / 2) * STEP;
        int c = SIZE * SIZE, m = SIZE + 4 * BLUR;
        byte[] cv = new byte[c], ra = new byte[c], in = new byte[c], ba = new byte[c], sn = new byte[c], fo = new byte[c], fl = new byte[c];
        for (int j = 0; j < SIZE; j++) for (int i = 0; i < SIZE; i++) {
            double wx = ox + i * STEP, wz = oz + j * STEP;
            AtmosphereGrid g = grids.at(wx, wz);
            int p = j * SIZE + i;
            cv[p] = unit(g.sampleAt(g.cover, wx, wz));
            ra[p] = unit(g.sampleAt(g.precip, wx, wz) / MAX_RAIN);
            in[p] = unit(g.sampleAt(g.instab, wx, wz) / MAX_INSTAB);
            sn[p] = unit(snowShare(g.sampleAt(g.t, wx, wz), g.sampleAt(g.tUp, wx, wz)));
            int cell = g.cellAt(wx, wz);
            double steam = cell < 0 || !g.isWater(cell) ? 0 : steam(g.t[cell], g.sst[cell], Math.hypot(g.u[cell], g.v[cell]));
            fo[p] = unit(Math.max(g.sampleAt(g.fog, wx, wz), steam));
            // Cold air pools on the lowest ground near by; hills stand out of it.
            double low = Double.MAX_VALUE;
            for (int b = -1; b <= 1; b++) for (int a = -1; a <= 1; a++) low = Math.min(low, g.sampleAt(g.cHeight, wx + a * STEP, wz + b * STEP));
            fl[p] = (byte) Math.round(Math.max(0, Math.min(255, (SEA + Math.max(0, low)) / BASE_UNIT)));
        }
        float[] raw = new float[m * m];
        for (int j = 0; j < m; j++) for (int i = 0; i < m; i++) {
            double wx = ox + (i - 2 * BLUR) * STEP, wz = oz + (j - 2 * BLUR) * STEP;
            AtmosphereGrid g = grids.at(wx, wz);
            float ground = Math.max(0, g.sampleAt(g.cHeight, wx, wz));
            raw[j * m + i] = (float) (ground + clearance(g.sampleAt(g.cloudBase, wx, wz) - ground));
        }
        float[] smooth = blur(blur(raw, m), m);
        for (int j = 0; j < SIZE; j++) for (int i = 0; i < SIZE; i++) {
            float b = smooth[(j + 2 * BLUR) * m + i + 2 * BLUR];
            ba[j * SIZE + i] = (byte) Math.round(Math.max(0, Math.min(255, b / BASE_UNIT)));
        }
        AtmosphereGrid g = grids.at(x, z);
        return new CloudField(ox, oz, (g.sampleAt(g.u, x, z) + g.sampleAt(g.uUp, x, z)) / 2,
                (g.sampleAt(g.v, x, z) + g.sampleAt(g.vUp, x, z)) / 2, cv, ra, in, ba, sn, fo, fl);
    }

    private static final int SEA = 63;

    /** Steam over water {@code sea} °C warm in much colder, calm air {@code t}: thin, as fog 0..0.35. {@code wind} in weather units. */
    static double steam(double t, double sea, double wind) {
        return 0.35 * Math.max(0, Math.min(1, (sea - t - 4) / 6)) * Math.max(0, Math.min(1, 1.3 - wind / 0.6));
    }

    /**
     * Share of the precipitation that falls as snow at ground temperature {@code t} and upper temperature {@code up}, °C.
     * The same limits as {@link AtmosphereGrid}'s types, but without steps: all snow to 0.5, half in sleet, rain from 2.5.
     * Freezing rain is rain.
     */
    static double snowShare(double t, double up) {
        double cold = Math.max(0, Math.min(1, (2.5 - t) / 2));
        double warmAbove = Math.max(0, Math.min(1, -t)) * Math.max(0, Math.min(1, (up + 14) / 1));
        return cold * (1 - warmAbove);
    }

    /**
     * Blocks between the ground and the drawn clouds for the simulation's real-world cloud base (100 m in wet air to
     * 2 km in a desert). Our heights are squeezed compared to the real world, and at full scale the clouds hung so high
     * that an overcast sky left the horizon blue.
     */
    static double clearance(double simulated) {
        return 130 + 260 * (1 - Math.exp(-Math.max(0, simulated) / 900));
    }

    /** Box blur over 2·BLUR+1 nodes each way; the window is cut at the edges. */
    private static float[] blur(float[] f, int m) {
        float[] a = new float[m * m], b = new float[m * m];
        for (int pass = 0; pass < 2; pass++) {
            float[] from = pass == 0 ? f : a, to = pass == 0 ? a : b;
            for (int j = 0; j < m; j++) for (int i = 0; i < m; i++) {
                int at = pass == 0 ? i : j, lo = Math.max(0, at - BLUR), hi = Math.min(m - 1, at + BLUR);
                float s = 0;
                for (int k = lo; k <= hi; k++) s += pass == 0 ? from[j * m + k] : from[k * m + i];
                to[j * m + i] = s / (hi - lo + 1);
            }
        }
        return b;
    }

    private static byte unit(double v) {
        return (byte) Math.round(Math.max(0, Math.min(1, v)) * 255);
    }

    /** Bilinear weather at a world position, clamped to the field's edge. Fills {@code out}; allocates nothing. */
    public void at(double x, double z, CloudShape.Weather out) {
        double gx = Math.max(0, Math.min(SIZE - 1.001, (x - originX) / STEP)), gz = Math.max(0, Math.min(SIZE - 1.001, (z - originZ) / STEP));
        int i = (int) gx, j = (int) gz, p = j * SIZE + i;
        double fx = gx - i, fz = gz - j;
        out.cover = lerp(cover, p, fx, fz) / 255;
        out.rain = lerp(rain, p, fx, fz) / 255 * MAX_RAIN;
        out.instab = lerp(instab, p, fx, fz) / 255 * MAX_INSTAB;
        out.base = lerp(base, p, fx, fz) * BASE_UNIT;
    }

    private static double lerp(byte[] f, int p, double fx, double fz) {
        double a = (f[p] & 255) * (1 - fx) + (f[p + 1] & 255) * fx;
        double b = (f[p + SIZE] & 255) * (1 - fx) + (f[p + SIZE + 1] & 255) * fx;
        return a * (1 - fz) + b * fz;
    }
}
