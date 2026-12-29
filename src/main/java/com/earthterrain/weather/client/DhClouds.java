package com.earthterrain.weather.client;

import net.minecraft.client.renderer.ShaderInstance;
import net.neoforged.fml.ModList;

/** Guard around {@link DhBridge}, so that class (and Distant Horizons' API) only loads when the mod is there. */
public final class DhClouds {
    private static final boolean PRESENT = ModList.get() != null && ModList.get().isLoaded("distanthorizons");

    private DhClouds() {}

    /** Hides Distant Horizons' own clouds while ours are drawn, and gives the setting back afterwards. */
    static void hide(boolean hide) {
        if (PRESENT) DhBridge.hideClouds(hide);
    }

    private static final float[] TERMS = new float[4];

    /** Distant Horizons' depth terms now, for the shaders' DhDepth: see clouds.fsh. The last is 0 without the mod. */
    public static float[] terms() {
        if (PRESENT) DhBridge.read(TERMS);
        return TERMS;
    }

    /** Its depth texture, 0 if there is none. Ask for {@link #terms} first. */
    public static int texture() {
        return PRESENT && TERMS[3] > 0 ? DhBridge.texture() : 0;
    }

    /** Tells the cloud shader how to read Distant Horizons' depth, so far mountains cover the clouds behind them. */
    static void prepare(ShaderInstance shader) {
        float[] t = terms();
        shader.safeGetUniform("DhDepth").set(t[0], t[1], t[2], t[3]);
        if (t[3] > 0) shader.setSampler("DhDepthTex", texture());
    }
}
