package com.earthterrain.hazard;

import com.earthterrain.hazard.core.BlizzardRate;
import com.earthterrain.hazard.core.Hazard;
import java.util.EnumMap;
import java.util.Map;
import net.neoforged.neoforge.common.ModConfigSpec;

/** Server settings for natural hazards (earth_terrain-hazards.toml): a switch for each, warnings, and damage to builds. Changes count in a running world. */
public final class HazardConfig {
    private HazardConfig() {}

    public static final String FILE = "earth_terrain-hazards.toml";
    public static final ModConfigSpec SPEC;
    private static final Map<Hazard, ModConfigSpec.BooleanValue> ON = new EnumMap<>(Hazard.class);
    private static final ModConfigSpec.BooleanValue WARNINGS, DAMAGE_BUILDS, BLIZZARD_COLD;
    private static final ModConfigSpec.EnumValue<BlizzardRate> BLIZZARDS;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        b.push("hazards");
        ON.put(Hazard.LIGHTNING, b.comment("Lightning in simulated thunderstorms: more in strong ones, high and lone places first. Off: no lightning from storms in E-rrain worlds.")
                .define("lightning", true));
        ON.put(Hazard.HAIL, b.comment("Hail in strong storms: hurts a little in the open, sets crops back and thins leaves.").define("hail", true));
        BLIZZARDS = b.comment("Blizzards, where the simulated weather brings snow, cold and strong wind together. RARE: only in the hardest wind. OFTEN: also in less wind. NEVER: none.")
                .defineEnum("blizzards", BlizzardRate.NORMAL);
        BLIZZARD_COLD = b.comment("The cold of a blizzard slows and slowly hurts players in the open. Shelter from the wind, a fire or leather clothes keep them warm.")
                .define("blizzardCold", true);
        WARNINGS = b.comment("Players get a message when one of these comes near.").define("hazardWarnings", true);
        DAMAGE_BUILDS = b.comment("Whether these hazards may break blocks that players placed: large hail breaks glass.",
                "Crops always count as farmland, and fire from lightning follows the game's own rules.").define("damageBuilds", true);
        b.pop();
        SPEC = b.build();
    }

    /** False until the config has loaded. */
    public static boolean on(Hazard h) {
        return SPEC.isLoaded() && (h == Hazard.BLIZZARD ? BLIZZARDS.get() != BlizzardRate.NEVER : ON.get(h).get());
    }

    /** NEVER until the config has loaded. */
    public static BlizzardRate blizzards() {
        return SPEC.isLoaded() ? BLIZZARDS.get() : BlizzardRate.NEVER;
    }

    public static boolean blizzardCold() {
        return SPEC.isLoaded() && BLIZZARD_COLD.get();
    }

    public static boolean warnings() {
        return SPEC.isLoaded() && WARNINGS.get();
    }

    public static boolean damageBuilds() {
        return SPEC.isLoaded() && DAMAGE_BUILDS.get();
    }
}
