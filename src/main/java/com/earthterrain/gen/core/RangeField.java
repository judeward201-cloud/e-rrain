package com.earthterrain.gen.core;

/**
 * Where mountain ranges run (G1.9.1, on plate borders since G1.9.10). Ranges are long belts along the borders where
 * two {@link Plates} collide. Each point gets:
 * <ul>
 *   <li>{@code core}: 0..1, the high range itself (a few km wide);</li>
 *   <li>{@code foothill}: 0..1, a much wider band that rises gradually toward the core.</li>
 * </ul>
 * The range's direction, used to stretch crests along it, is {@link Plates#cellStrike}.
 * Coordinates are warped region units (1 = 8192 blocks), see {@link #beltCoords}.
 */
public final class RangeField {
    private RangeField() {}

    public record Belt(double core, double foothill) {}

    /** Frequency (per 8192 blocks) of the noise that opens gaps along a belt. */
    static final double GAP_FREQ = 0.245;
    /** How strong rift shoulders and fault ridges are against a collision range (core, foothills). */
    static final double SIDE_CORE = 0.5, SIDE_FOOT = 0.6;

    public static Belt at(WorldNoise wn, double wx, double wy) {
        return at(wn, wx, wy, wn.plates.belts(wx, wy));
    }

    /** As above with the plates' part already known. */
    static Belt at(WorldNoise wn, double wx, double wy, Plates.Sample p) {
        // Rift shoulders and fault ridges (G1.9.20) count as lower ranges: SIDE_CORE of a collision range's core.
        double core = Math.max(p.core(), SIDE_CORE * p.sideCore()), foot = Math.max(p.foothill(), SIDE_FOOT * p.sideFoot());
        if (foot <= 0) return new Belt(0, 0);
        // Ranges come and go along a belt (gaps, saddles), but over long stretches.
        double presence = Grid.smoothstep(-0.75, -0.3, wn.mountainMask.fbm(wx * GAP_FREQ + 31.7, wy * GAP_FREQ - 12.4, 2));
        return new Belt(core * presence, foot * presence);
    }

    /** Belt coordinates of a block position, the same half warp as {@link Terrain#heightAt}: {rx, ry}. */
    public static double[] beltCoords(WorldNoise wn, double bx, double bz) {
        double u = bx / 8192, v = bz / 8192;
        return new double[]{u + 0.11 * wn.warpA.fbm(u * 2, v * 2, 3), v + 0.11 * wn.warpB.fbm(u * 2 + 5.2, v * 2 + 1.3, 3)};
    }

    /**
     * Grows with the distance from the nearest plate border, so its contour lines run along the ranges. Rounded off
     * within about {@link #AXIS_ROUND} of the border, where the plain distance has a crease.
     */
    static double axisNoise(WorldNoise wn, double rx, double ry) {
        return axisNoise(wn.plates.borderDistance(rx, ry));
    }

    /** The same from the distance to the border. */
    static double axisNoise(double d) {
        return AXIS_SCALE * (Math.sqrt(d * d + AXIS_ROUND * AXIS_ROUND) - AXIS_ROUND);
    }

    /** Sets the fold wavelength in {@link Strata} (about 330 blocks), and the rounding at the border (region units). */
    static final double AXIS_SCALE = 0.95, AXIS_ROUND = 0.03;
}
