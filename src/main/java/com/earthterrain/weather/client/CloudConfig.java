package com.earthterrain.weather.client;

import com.earthterrain.EarthTerrain;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.common.ModConfigSpec;

/** Client settings: the weather's look and waterfalls (config/earth_terrain-client.toml). Changes to the file apply right away. */
@Mod(value = EarthTerrain.MODID, dist = Dist.CLIENT)
public final class CloudConfig {
    /** OFF leaves the clouds to the game's own setting. */
    public enum Style { VOLUMETRIC, BLOCKY, OFF }

    /** Whose clouds are drawn while an Iris shader pack is on. */
    public enum WithShaders { OURS, PACK }

    /** For volumetric clouds: one picture pixel per {@code scale} screen pixels each way, steps along a ray, samples toward the sun. */
    public enum Quality {
        LOW(4, 48, 3), MEDIUM(3, 80, 4), HIGH(2, 128, 5);

        final int scale, steps, lightSteps;

        Quality(int scale, int steps, int lightSteps) {
            this.scale = scale;
            this.steps = steps;
            this.lightSteps = lightSteps;
        }
    }

    private static final ModConfigSpec SPEC;
    private static final ModConfigSpec.EnumValue<Style> STYLE;
    private static final ModConfigSpec.EnumValue<Quality> QUALITY;
    private static final ModConfigSpec.EnumValue<WithShaders> WITH_SHADERS;
    private static final ModConfigSpec.IntValue DISTANCE;
    private static final ModConfigSpec.BooleanValue FALL_MIST, FALL_SOUND;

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
        b.pop();
        b.push("waterfalls");
        FALL_MIST = b.comment("Spray at the foot of waterfalls. The game's own Particles option thins it out or, on Minimal, leaves it out.")
                .translation("earth_terrain.configuration.fall_mist").define("mist", true);
        FALL_SOUND = b.comment("The roar of waterfalls, part of the game's Ambient/Environment volume.")
                .translation("earth_terrain.configuration.fall_sound").define("sound", true);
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

    public static boolean fallMist() {
        return !SPEC.isLoaded() || FALL_MIST.get();
    }

    public static boolean fallSound() {
        return !SPEC.isLoaded() || FALL_SOUND.get();
    }
}
