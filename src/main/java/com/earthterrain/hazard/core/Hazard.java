package com.earthterrain.hazard.core;

/** The natural hazards that use the shared warnings and settings (vault note "Hazards"). */
public enum Hazard {
    LIGHTNING, HAIL, BLIZZARD;

    /** Text shown when it comes near. */
    public String warningKey() {
        return "message.earth_terrain.hazard." + name().toLowerCase(java.util.Locale.ROOT);
    }
}
