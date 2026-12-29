package com.earthterrain.quake.run;

import com.earthterrain.quake.core.QuakeRate;
import net.neoforged.neoforge.common.ModConfigSpec;

/** Server settings for earthquakes (config/earth_terrain-earthquakes.toml; a world's serverconfig folder can override it). Changes count in a running world. */
public final class QuakeConfig {
    private QuakeConfig() {}

    public static final String FILE = "earth_terrain-earthquakes.toml";
    public static final ModConfigSpec SPEC;
    private static final ModConfigSpec.EnumValue<QuakeRate> OFTEN;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        b.push("earthquakes");
        OFTEN = b.comment("How often the ground shakes. NEVER: not at all, and it costs nothing. How fast the faults load up; a change moves all quakes, coming and past ones.",
                "Quakes a player feels in a year of 96 days, on average (within 2000 blocks of a fault): RARE 2 (3), NORMAL 6 (11), OFTEN 17 (31).")
                .translation("earth_terrain.configuration.quakes_how_often").defineEnum("howOften", QuakeRate.NORMAL);
        b.pop();
        SPEC = b.build();
    }

    /** NEVER until the config has loaded. */
    public static QuakeRate howOften() {
        return SPEC.isLoaded() ? OFTEN.get() : QuakeRate.NEVER;
    }
}
