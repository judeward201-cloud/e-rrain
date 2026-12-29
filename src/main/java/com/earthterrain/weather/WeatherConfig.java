package com.earthterrain.weather;

import net.neoforged.neoforge.common.ModConfigSpec;

/** Server settings for the weather (world folder, serverconfig/earth_terrain-server.toml). */
public final class WeatherConfig {
    private WeatherConfig() {}

    public static final ModConfigSpec SPEC;
    private static final ModConfigSpec.IntValue YEAR_DAYS, MAX_SNOW;
    private static final ModConfigSpec.BooleanValue SEASONAL_SNOW;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        b.push("weather");
        YEAR_DAYS = b.comment("Length of the year in Minecraft days. Each season is a quarter of it. Read when the world starts.")
                .defineInRange("yearDays", 96, 8, 2000);
        SEASONAL_SNOW = b.comment("Snow layers and ice on water come and go with the simulated weather.")
                .define("seasonalSnow", true);
        MAX_SNOW = b.comment("Deepest snow the weather builds up on flat ground, in layers (8 = a full block). Drifts get up to twice as deep, 7 at most.")
                .defineInRange("maxSnowLayers", 3, 1, 7);
        b.pop();
        b.comment("Wind on Create Aeronautics ships (needs the Sable mod).").push("shipWind");
        SHIP_WIND = b.comment("The wind pushes ships.").define("enabled", true);
        SHIP_FORCE = b.comment("Strength of the push. 1 = realistic for Sable's block weights, 0 = none.").defineInRange("forceFactor", 1.0, 0, 20);
        SHIP_SHELTER = b.comment("How much walls, hangars, valleys and hills shelter a ship. 1 = fully, 0 = the wind reaches every ship.")
                .defineInRange("shelterFactor", 1.0, 0, 1);
        SHIP_GUSTS = b.comment("Strength of gusts and turbulence. 0 = steady wind.").defineInRange("turbulenceFactor", 1.0, 0, 2);
        b.pop();
        SPEC = b.build();
    }

    private static final ModConfigSpec.BooleanValue SHIP_WIND;
    private static final ModConfigSpec.DoubleValue SHIP_FORCE, SHIP_SHELTER, SHIP_GUSTS;

    public static boolean shipWind() {
        return SPEC.isLoaded() && SHIP_WIND.get();
    }

    public static double shipForce() {
        return SHIP_FORCE.get();
    }

    public static double shipShelter() {
        return SHIP_SHELTER.get();
    }

    public static double shipGusts() {
        return SHIP_GUSTS.get();
    }

    public static boolean seasonalSnow() {
        return SPEC.isLoaded() && SEASONAL_SNOW.get();
    }

    static int maxSnowLayers() {
        return MAX_SNOW.get();
    }

    /** Year length in days; the default until the config has loaded. */
    public static double yearDays() {
        return SPEC.isLoaded() ? YEAR_DAYS.get() : YEAR_DAYS.getDefault();
    }
}
