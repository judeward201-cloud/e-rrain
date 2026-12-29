package com.earthterrain.slide;

import net.neoforged.neoforge.common.ModConfigSpec;

/** Server settings for landslides (config/earth_terrain-landslides.toml; a world's serverconfig folder can override it). Changes count in a running world. */
public final class SlideConfig {
    private SlideConfig() {}

    public static final String FILE = "earth_terrain-landslides.toml";
    public static final ModConfigSpec SPEC;
    private static final ModConfigSpec.EnumValue<SlideRate> OFTEN;
    private static final ModConfigSpec.EnumValue<MudRate> MUD;
    private static final ModConfigSpec.BooleanValue WARNING;
    private static final ModConfigSpec.EnumValue<BuildDamage> BUILDS;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        b.push("landslides");
        OFTEN = b.comment("How often steep slopes near players come down by themselves, after long rain, fast melting snow or an earthquake.",
                "NEVER: not at all, and it costs nothing. The ground really moves and stays where it comes to rest.",
                "Slides from the weather a year (32 hours of play) near a player who stays in the mountains: RARE 0.06, NORMAL 0.3, OFTEN and VERY_OFTEN 0.5; in hills about a fifth of that.")
                .defineEnum("slidesHowOften", SlideRate.NORMAL);
        MUD = b.comment("How easily heavy rain (or snow and ice melted by a hot flow) turns fresh volcanic ash into a mudflow that runs down the valleys.",
                "Rain within six hours of the game that sets one off, on slopes of middling steepness: RARE 16 mm, NORMAL 10, OFTEN 6. NEVER: none.",
                "They follow slidesWarning and slidesDamageBuilds too.")
                .defineEnum("mudflows", MudRate.NORMAL);
        WARNING = b.comment("Players near a slope that starts to crack get a message about a minute before it comes down. The cracks and noises are there either way.")
                .define("slidesWarning", true);
        BUILDS = b.comment("What slides do to what players built. OFF: they stay clear of it and change no block of it. WEAK: wood, glass and wool break, stone, brick and metal",
                "are only buried. ALL: whatever is in the way goes.")
                .defineEnum("slidesDamageBuilds", BuildDamage.OFF);
        b.pop();
        SPEC = b.build();
    }

    /** NEVER until the config has loaded. */
    public static SlideRate howOften() {
        return SPEC.isLoaded() ? OFTEN.get() : SlideRate.NEVER;
    }

    /** NEVER until the config has loaded. */
    public static MudRate mudflows() {
        return SPEC.isLoaded() ? MUD.get() : MudRate.NEVER;
    }

    public static boolean warning() {
        return SPEC.isLoaded() && WARNING.get();
    }

    public static BuildDamage builds() {
        return SPEC.isLoaded() ? BUILDS.get() : BuildDamage.OFF;
    }
}
