package com.earthterrain.weather.client;

/** Plain numbers for what we draw with a shader pack on ({@link PackPaint}). No Minecraft classes, so it is unit tested. */
public final class PackMath {
    private PackMath() {}

    /**
     * The grey to lay over a pack's sky. Packs grey their sky by themselves as the rain level goes up, so ours goes away as theirs comes.
     *
     * @param want how grey the sky should be, 0..1
     * @param rain the game's rain level; cloud without rain only brings it to 0.19
     */
    public static float missing(float want, float rain) {
        // A pack's sun is many times brighter than white: a rest of 5% would still show it.
        return Math.min(1, 1.06f * Math.max(0, want)) * (1 - SkyTint.smooth(0.2f, 0.8f, rain));
    }

    /** What a puff of smoke gets of sunlight, of sky light and of its own glow, for the picture in {@link PackPaint}. */
    public static float[] smoke(float brightness, float overcast, float glow) {
        return new float[] {clamp(0.5f * brightness * (1 - 0.8f * overcast)), clamp(0.65f * brightness), clamp(glow)};
    }

    private static float clamp(float v) {
        return Math.max(0, Math.min(1, v));
    }
}
