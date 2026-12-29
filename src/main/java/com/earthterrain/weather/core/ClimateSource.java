package com.earthterrain.weather.core;

/** The deterministic climate and terrain the live weather is anchored to. Pure Java, no Minecraft. */
public interface ClimateSource {
    /** Fills {@code out} with the climate at block (x, z). Must be safe to call from a background thread. */
    void sample(int x, int z, Sample out);

    final class Sample {
        /** Mean air temperature at the ground, °C (height already included). */
        public float tempC;
        /** Climate rain, internal 0-1.2 scale. */
        public float rain;
        /** Climate sun value (~0-1). */
        public float sun;
        /** Ground height above sea level, blocks (≤ 0 is sea). */
        public float height;
        /** Climate wind (direction air moves to), speed 1 ≈ 10 m/s. */
        public float windU, windV;
        /** True for sea and lake cells. */
        public boolean water;
        /** 0-1: how forested the ground is (friction, transpiration). */
        public float forest;
    }
}
