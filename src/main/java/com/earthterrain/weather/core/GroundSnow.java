package com.earthterrain.weather.core;

/**
 * How snow lies on the land (G2.2.2.8): from the bare ground around a chunk (no trees, no plants) it works out where snow
 * drifts, where wind and slope keep it thin, and in which order it melts. Everything is a smooth function of the ground
 * and the position, so it runs on over chunk borders. Plain arrays, no Minecraft.
 */
public final class GroundSnow {
    private GroundSnow() {}

    /** Columns of ground needed on each side of the chunk. */
    public static final int MARGIN = 9;
    /** Side of the ground array: {@code ground[(z + MARGIN) * SIDE + x + MARGIN]} for x, z from -MARGIN to 15 + MARGIN. */
    public static final int SIDE = 16 + 2 * MARGIN;

    /** A column that is a step of this many blocks on both sides (a cliff face, not a wall's foot) holds no snow. */
    static final int LEDGE = 4;
    /** Slope (blocks per block, smoothed) from which snow starts to slide off, and from which none stays. */
    static final double SLIDES = 1.4, BARE = 3.6;
    /** Difference (blocks) between a column and the ground around it that makes a full drift or a bare-blown ridge. */
    static final double FULL_DRIFT = 3;

    /** Most layers anywhere; eight would be a full block. */
    public static final int MOST = 7;
    /** Layers of the permanent cover of snowy biomes on flat ground: what a winter's pack of about 14 cm gives. */
    static final double PERMANENT = 2.2;

    /** Ticks per melt slot and slots per round: a column loses at most one layer per round, as fast as vanilla's visits. */
    public static final int SLOT_TICKS = 200;
    static final int ROUND = 20;

    /**
     * What the land does to snow, per column of a chunk ({@code z * 16 + x}).
     *
     * @param warm  °C the column is effectively warmer than the air (sun side, slope), negative in shade
     * @param hold  share of the snow that stays: 0 cliffs, under 1 ridges and slopes, 1 flat ground, up to 2 in drifts
     * @param order 0-1, the turn in which the column melts: sunny, thin ground first, shaded drifts last
     */
    public record Land(float[] warm, float[] hold, float[] order) {}

    /** The land of the chunk whose lowest corner is (bx, bz), from the ground heights around it ({@link #SIDE}). */
    public static Land land(int[] ground, int bx, int bz) {
        long[] sum = new long[(SIDE + 1) * (SIDE + 1)];
        for (int z = 0; z < SIDE; z++) for (int x = 0; x < SIDE; x++) {
            sum[(z + 1) * (SIDE + 1) + x + 1] = ground[z * SIDE + x] + sum[z * (SIDE + 1) + x + 1]
                    + sum[(z + 1) * (SIDE + 1) + x] - sum[z * (SIDE + 1) + x];
        }
        float[] warm = new float[256], hold = new float[256], order = new float[256];
        for (int lz = 0; lz < 16; lz++) for (int lx = 0; lx < 16; lx++) {
            int x = lx + MARGIN, z = lz + MARGIN, i = z * SIDE + x, k = lz * 16 + lx, h = ground[i];
            double east = (mean(sum, x + 2, z, 2) - mean(sum, x - 2, z, 2)) / 4;
            double south = (mean(sum, x, z + 2, 2) - mean(sum, x, z - 2, 2)) / 4;
            double steep = Math.hypot(east, south);
            // Wind mostly comes from the west: ground lower than what lies around and upwind of it is a hollow or a lee side.
            double drift = clamp((mean(sum, x - 3, z, 6) - mean(sum, x, z, 2)) / FULL_DRIFT, -1, 1);
            int ledge = Math.max(Math.min(Math.abs(ground[i - 1] - h), Math.abs(ground[i + 1] - h)),
                    Math.min(Math.abs(ground[i - SIDE] - h), Math.abs(ground[i + SIDE] - h)));
            double broad = noise(bx + lx, bz + lz, 5), fine = noise(bx + lx, bz + lz, 3);
            double shade = clamp(2 * south, -2, 3); // ground rising to the south faces north
            double w = 0.4 * Math.min(steep, 3) - 0.5 * shade + 0.5 * broad + 0.15 * fine;
            double stays = ledge >= LEDGE ? 0 : 1 - clamp((steep - SLIDES) / (BARE - SLIDES), 0, 1);
            warm[k] = (float) w;
            hold[k] = (float) (stays * (drift > 0 ? 1 + drift : 1 + 0.65 * drift) * (1 + 0.12 * broad));
            order[k] = (float) clamp(0.5 + 0.25 * drift - 0.12 * w + 0.1 * broad + 0.08 * fine, 0, 0.999);
        }
        return new Land(warm, hold, order);
    }

    private static double mean(long[] sum, int x, int z, int r) {
        int w = SIDE + 1, x0 = x - r, z0 = z - r, x1 = x + r + 1, z1 = z + r + 1;
        return (sum[z1 * w + x1] - sum[z0 * w + x1] - sum[z1 * w + x0] + sum[z0 * w + x0]) / (double) ((2 * r + 1) * (2 * r + 1));
    }

    /**
     * Snow (in layers, not rounded) the weather lays on a column: grows with the cell's snowpack, shaped by the land and
     * thinning out over the last 2 °C before the snow line.
     *
     * @param tempC    air temperature at the column's height
     * @param warmLand whether the column lies in a warm biome, where shade must not make snow
     *                 (see {@link SurfaceWeather#WARM_SNOW_MAX_C})
     * @param max      most layers on flat ground; drifts reach twice that
     */
    public static double depth(double tempC, double snowCm, double precip, double warm, double hold, boolean warmLand, int max) {
        if (snowCm < 2 && precip <= SurfaceWeather.FALLS) return 0;
        double t = warmLand ? tempC : tempC + warm;
        if (t > (warmLand ? SurfaceWeather.WARM_SNOW_MAX_C : 0.5)) return 0;
        double margin = Math.min(1, 0.35 + 0.65 * (0.5 - t) / 2);
        return Math.min(max, 0.8 + snowCm / SurfaceWeather.CM_PER_LAYER) * hold * margin;
    }

    /** New snow (cm) from which a cleared column gets its first layer, also when the fall is already over. */
    static final double FRESH_CM = 0.5;

    /**
     * {@link #depth} for a column whose snow was taken away (G2.2.2.11): only what fell since counts, on top of the layers
     * that were left, and never more than the land around it carries.
     *
     * @param oldCm the part of {@code snowCm} that already lay when the column was cleared
     * @param left  layers that were left standing
     */
    public static double depthAgain(double tempC, double snowCm, double precip, double warm, double hold, boolean warmLand, int max,
                                    double oldCm, int left) {
        double fresh = Math.max(0, snowCm - oldCm);
        double again = depth(tempC, fresh, fresh >= FRESH_CM ? Math.max(precip, 2 * SurfaceWeather.FALLS) : precip, warm, hold, warmLand, max);
        if (left > 0) again = Math.max(again, left + fresh / SurfaceWeather.CM_PER_LAYER * hold);
        return Math.min(again, depth(tempC, snowCm, precip, warm, hold, warmLand, max));
    }

    /**
     * Layers on a column after skipped days (G2.2.2.10): what lay there, less what melted (sunny, thin ground first, as in
     * {@link #melts}), or the snow that fell meanwhile where that is deeper.
     *
     * @param now   layers lying there from before
     * @param holds share of the snow the land keeps, as in {@link #depth}
     * @param max   most layers on flat ground
     */
    public static int afterSkip(int now, SurfaceWeather.Skipped s, double order, double holds, int max) {
        int melted = (int) (s.gone() + 0.999 * (1 - order));
        return Math.max(Math.max(0, now - melted), layers(Math.min(max, s.fresh()) * holds));
    }

    /** Snow (layers, not rounded) a snowy biome has from the start; {@code inside} is the share of snowy biome around the column. */
    public static double permanentDepth(double hold, double inside) {
        return hold <= 0 ? 0 : Math.max(1, PERMANENT * hold * clamp(2 * inside - 1, 0, 1));
    }

    /** Layers of the permanent cover for far terrain, which knows a column's slope but not its neighbours. */
    public static int farLayers(double slope) {
        return layers(permanentDepth(1 - clamp((slope - SLIDES) / (BARE - SLIDES), 0, 1), 1));
    }

    /** Snow visits each chunk in view about once in this many ticks, with at most so many chunks per player and tick. */
    static final int VISIT_EVERY = 145, MOST_VISITS = 4;

    /** Chunks visited per player and tick when players see {@code view} chunks far: all of those are visited alike. */
    public static int visits(int view) {
        int across = 2 * view + 1;
        return Math.min(MOST_VISITS, (across * across + VISIT_EVERY - 1) / VISIT_EVERY);
    }

    /** Whole layers for a depth. */
    public static int layers(double depth) {
        return (int) Math.min(MOST, depth + 0.5);
    }

    /** Layers on the ground below a tree's leaves, which catch most of the snow. */
    public static int underLeaves(double depth) {
        return depth >= 1.1 ? 1 : 0;
    }

    public static long slot(long gameTime) {
        return Math.floorDiv(gameTime, (long) SLOT_TICKS);
    }

    /**
     * Whether a column loses a layer in this melt slot. The melt sweeps over the land once per round in the order of
     * {@link Land#order}; the warmer a column, the more rounds count for it. No dice: neighbours melt together.
     */
    public static boolean melts(long slot, double order, double effectiveC) {
        if (effectiveC <= 1 || (int) (order * ROUND) != Math.floorMod(slot, (long) ROUND)) return false;
        double turn = Math.floorDiv(slot, (long) ROUND) * 0.6180339887498949;
        return turn - Math.floor(turn) < effectiveC / 8;
    }

    /** Smooth value noise (-1..1) with features about {@code 1 << bits} blocks across. */
    static double noise(int x, int z, int bits) {
        int gx = x >> bits, gz = z >> bits, size = 1 << bits;
        double fx = (x & size - 1) / (double) size, fz = (z & size - 1) / (double) size;
        fx = fx * fx * (3 - 2 * fx); fz = fz * fz * (3 - 2 * fz);
        double a = hash(gx, gz), b = hash(gx + 1, gz), c = hash(gx, gz + 1), d = hash(gx + 1, gz + 1);
        return (a + (b - a) * fx) * (1 - fz) + (c + (d - c) * fx) * fz;
    }

    private static double hash(int x, int z) {
        long h = x * 0x9E3779B97F4A7C15L ^ z * 0xC2B2AE3D27D4EB4FL;
        h ^= h >>> 31; h *= 0xBF58476D1CE4E5B9L; h ^= h >>> 29;
        return ((h >>> 11) * 0x1.0p-53) * 2 - 1;
    }

    private static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
