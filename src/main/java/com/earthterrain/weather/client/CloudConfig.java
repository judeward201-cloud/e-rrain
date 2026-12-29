package com.earthterrain.weather.client;

import com.earthterrain.EarthTerrain;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.common.ModConfigSpec;

/** Client settings: the weather's look, waterfalls, volcanoes and earthquakes (config/earth_terrain-client.toml). Changes to the file apply right away. */
@Mod(value = EarthTerrain.MODID, dist = Dist.CLIENT)
public final class CloudConfig {
    /** OFF leaves the clouds to the game's own setting. */
    public enum Style { VOLUMETRIC, BLOCKY, OFF }

    /** Whose clouds are drawn while an Iris shader pack is on. */
    public enum WithShaders { OURS, PACK }

    /** For volumetric clouds: one picture pixel per {@code scale} screen pixels each way, steps along a ray, samples toward the sun. */
    public enum Quality {
        LOW(4, 48, 3, 8), MEDIUM(3, 80, 4, 12), HIGH(2, 128, 5, 16);

        final int scale, steps, lightSteps, rainSteps;

        Quality(int scale, int steps, int lightSteps, int rainSteps) {
            this.scale = scale;
            this.steps = steps;
            this.lightSteps = lightSteps;
            this.rainSteps = rainSteps;
        }
    }

    private static final ModConfigSpec SPEC;
    private static final ModConfigSpec.EnumValue<Style> STYLE;
    private static final ModConfigSpec.EnumValue<Quality> QUALITY;
    private static final ModConfigSpec.EnumValue<WithShaders> WITH_SHADERS;
    private static final ModConfigSpec.IntValue DISTANCE;
    private static final ModConfigSpec.BooleanValue RAIN_VEILS, SHADOWS, STORM_GLOW, VALLEY_FOG, SKY_SIDES, RAINBOW, NEAR_RAIN, WIND_SEEN, FALL_MIST, FALL_SOUND, VOLCANO_SMOKE, VOLCANO_SOUND;
    private static final ModConfigSpec.DoubleValue VOLCANO_SHAKE;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        b.push("clouds");
        STYLE = b.comment("Clouds that follow the simulated weather in E-rrain worlds. VOLUMETRIC: soft 3D clouds, BLOCKY: the same clouds built",
                "from blocks, OFF: vanilla clouds. The game's own Clouds option does not affect them, because Distant Horizons switches it off.")
                .translation("earth_terrain.configuration.style").defineEnum("style", Style.VOLUMETRIC);
        QUALITY = b.comment("LOW is for slower graphics cards: coarser volumetric clouds, or 32-block instead of 16-block columns for blocky ones.")
                .translation("earth_terrain.configuration.quality").defineEnum("quality", Quality.MEDIUM);
        DISTANCE = b.comment("How far clouds are drawn, in blocks.").translation("earth_terrain.configuration.distance").defineInRange("distance", 4096, 1536, 5120);
        WITH_SHADERS = b.comment("With an Iris shader pack on. OURS: these clouds, lit by the pack (switch the pack's own clouds off in its settings, or you",
                "see both). PACK: the pack's clouds, which do not follow the simulated weather.")
                .translation("earth_terrain.configuration.with_shaders").defineEnum("withShaders", WithShaders.OURS);
        RAIN_VEILS = b.comment("Soft veils of rain and snow under far rain clouds, and a shorter view in heavy rain. Only with VOLUMETRIC clouds; off, or with",
                "BLOCKY clouds, the simpler rain curtains are drawn.")
                .translation("earth_terrain.configuration.rain_veils").define("rainVeils", true);
        SHADOWS = b.comment("Shadows of the clouds that glide over the land. Not by night. With a shader pack switch the pack's own cloud shadows off.")
                .translation("earth_terrain.configuration.cloud_shadows").define("shadows", true);
        STORM_GLOW = b.comment("Thunderclouds light up from inside, softly and at most 3 times a second, and far thunder follows. The game's own",
                "\"Hide Lightning Flashes\" option switches it off too.")
                .translation("earth_terrain.configuration.storm_glow").define("stormGlow", true);
        VALLEY_FOG = b.comment("Fog lies in valleys and on water, with hills standing out of it. Only with VOLUMETRIC clouds; off, or with BLOCKY clouds,",
                "fog is the same at every height.")
                .translation("earth_terrain.configuration.valley_fog").define("valleyFog", true);
        SKY_SIDES = b.comment("The sky is dark toward a storm and bright away from it. Off: one grey all round. A shader pack draws its own sky.")
                .translation("earth_terrain.configuration.sky_sides").define("skySides", true);
        RAINBOW = b.comment("A rainbow opposite a low sun that shines on rain. Needs the rain veils; not with a shader pack.")
                .translation("earth_terrain.configuration.rainbow").define("rainbow", true);
        NEAR_RAIN = b.comment("Thin drops of rain close by, rings on water, drops that spring off edges and run down walls. Off: the game's own rain, or that of",
                "a resource pack.")
                .translation("earth_terrain.configuration.near_rain").define("nearRain", true);
        WIND_SEEN = b.comment("Gusts that travel with the wind: they lean the rain, carry leaves, sand and snow over the ground, and the sight in a blizzard goes",
                "up and down with them.")
                .translation("earth_terrain.configuration.wind_seen").define("windSeen", true);
        b.pop();
        b.push("waterfalls");
        FALL_MIST = b.comment("Spray at the foot of waterfalls. The game's own Particles option thins it out or, on Minimal, leaves it out.")
                .translation("earth_terrain.configuration.fall_mist").define("mist", true);
        FALL_SOUND = b.comment("The roar of waterfalls, part of the game's Ambient/Environment volume.")
                .translation("earth_terrain.configuration.fall_sound").define("sound", true);
        b.pop();
        b.push("volcanoes");
        VOLCANO_SMOKE = b.comment("Smoke over volcanoes that wake up, erupt or cool.")
                .translation("earth_terrain.configuration.volcano_smoke").define("smoke", true);
        VOLCANO_SOUND = b.comment("The rumbling of volcanoes and earthquakes, part of the game's Ambient/Environment volume.")
                .translation("earth_terrain.configuration.volcano_sound").define("sound", true);
        VOLCANO_SHAKE = b.comment("How much the view shakes near a rumbling volcano and in an earthquake, 0 = not at all. The game's own Distortion Effects option lowers it too.")
                .translation("earth_terrain.configuration.volcano_shake").defineInRange("shake", 1.0, 0, 2);
        b.pop();
        SPEC = b.build();
    }

    public CloudConfig(ModContainer container) {
        container.registerConfig(ModConfig.Type.CLIENT, SPEC);
        // Mods list > E-rrain > Config.
        container.registerExtensionPoint(IConfigScreenFactory.class, ConfigurationScreen::new);
    }

    static Style style() {
        return SPEC.isLoaded() ? STYLE.get() : Style.VOLUMETRIC;
    }

    static Quality quality() {
        return SPEC.isLoaded() ? QUALITY.get() : Quality.MEDIUM;
    }

    static boolean oursWithShaders() {
        return !SPEC.isLoaded() || WITH_SHADERS.get() == WithShaders.OURS;
    }

    static int distance() {
        return SPEC.isLoaded() ? DISTANCE.get() : DISTANCE.getDefault();
    }

    static boolean shadows() {
        return !SPEC.isLoaded() || SHADOWS.get();
    }

    static boolean stormGlow() {
        return !SPEC.isLoaded() || STORM_GLOW.get();
    }

    static boolean valleyFog() {
        return !SPEC.isLoaded() || VALLEY_FOG.get();
    }

    static boolean skySides() {
        return !SPEC.isLoaded() || SKY_SIDES.get();
    }

    static boolean rainbow() {
        return !SPEC.isLoaded() || RAINBOW.get();
    }

    static boolean nearRain() {
        return !SPEC.isLoaded() || NEAR_RAIN.get();
    }

    static boolean windSeen() {
        return !SPEC.isLoaded() || WIND_SEEN.get();
    }

    static boolean rainVeils() {
        return !SPEC.isLoaded() || RAIN_VEILS.get();
    }

    public static boolean fallMist() {
        return !SPEC.isLoaded() || FALL_MIST.get();
    }

    public static boolean volcanoSmoke() {
        return !SPEC.isLoaded() || VOLCANO_SMOKE.get();
    }

    public static boolean volcanoSound() {
        return !SPEC.isLoaded() || VOLCANO_SOUND.get();
    }

    public static double volcanoShake() {
        return SPEC.isLoaded() ? VOLCANO_SHAKE.get() : 1;
    }

    public static boolean fallSound() {
        return !SPEC.isLoaded() || FALL_SOUND.get();
    }
}
