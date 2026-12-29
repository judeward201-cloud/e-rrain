package com.earthterrain.flood;

import com.earthterrain.flood.watch.FloodRate;
import net.neoforged.neoforge.common.ModConfigSpec;

/** Server settings for floods (config/earth_terrain-floods.toml; a world's serverconfig folder can override it). Changes count in a running world. */
public final class FloodConfig {
    private FloodConfig() {}

    public static final String FILE = "earth_terrain-floods.toml";
    public static final ModConfigSpec SPEC;
    private static final ModConfigSpec.EnumValue<FloodRate> OFTEN;
    private static final ModConfigSpec.BooleanValue WARNING;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        b.push("riverFloods");
        OFTEN = b.comment("How often rivers near players flood by themselves, from rain and melting snow. NEVER: not at all, and it costs nothing.",
                "Small floods a year along one river, on average: RARE 0.3, NORMAL 2, OFTEN 3 and longer ones, VERY_OFTEN long and big ones.")
                .defineEnum("howOften", FloodRate.NORMAL);
        WARNING = b.comment("Players near a river that is about to flood get one message. It says how long the water takes to reach their part of the river:",
                "one to eight hours of the game (1 to 7 minutes), longer further down.")
                .define("warning", true);
        b.pop();
        SPEC = b.build();
    }

    /** NEVER until the config has loaded. */
    public static FloodRate howOften() {
        return SPEC.isLoaded() ? OFTEN.get() : FloodRate.NEVER;
    }

    public static boolean warning() {
        return SPEC.isLoaded() && WARNING.get();
    }
}
