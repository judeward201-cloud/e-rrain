package com.earthterrain.gen.underground;

import com.earthterrain.gen.core.Simplex;

/**
 * Cave biomes (G1.6.1.4.2): lush caves, dripstone caves and the deep dark, chosen by depth and slow noise. Plain Java,
 * a function of seed and world coordinates. Only well below the ground ({@link #COVER} blocks), so the surface biome
 * keeps the top of every column. Their features (dripstone, moss, sculk) then come at fitted heights like the others.
 */
public final class CaveBiomes {
    public enum Kind { NONE, LUSH, DRIPSTONE, DEEP_DARK }

    /** Rock kept between the ground and a cave biome. */
    public static final int COVER = 48;
    /** Deep dark only below this (vanilla about -32, stretched); lush and dripstone only above it. */
    public static final int DEEP_LINE = -256;
    /** Size of the patches, in blocks. */
    static final double SCALE = 320;
    /** Share of the noise range given to each biome (vanilla: roughly 10-15% of the deep ground each). */
    static final double LUSH_T = 0.45, DRIP_T = 0.45, DARK_T = 0.25;

    public final long seed;
    private final Simplex lush, drip, dark;

    public CaveBiomes(long seed) {
        this.seed = seed;
        lush = new Simplex(seed ^ 0xB10E01L);
        drip = new Simplex(seed ^ 0xB10E02L);
        dark = new Simplex(seed ^ 0xB10E03L);
    }

    /** Cave biome at block (x, y, z) under ground at {@code surfaceY}, or NONE for the surface biome. */
    public Kind at(int x, int y, int z, int surfaceY) {
        if (y > surfaceY - COVER) return Kind.NONE;
        double px = x / SCALE, pz = z / SCALE;
        if (y < DEEP_LINE) {
            // The patch noise drifts with depth a little so one patch doesn't run the whole way down.
            return dark.noise(px + y / 900.0, pz) > DARK_T ? Kind.DEEP_DARK : Kind.NONE;
        }
        double l = lush.noise(px, pz + y / 600.0), d = drip.noise(px - y / 600.0, pz);
        if (l > LUSH_T && l - LUSH_T >= d - DRIP_T) return Kind.LUSH;
        if (d > DRIP_T) return Kind.DRIPSTONE;
        return Kind.NONE;
    }
}
