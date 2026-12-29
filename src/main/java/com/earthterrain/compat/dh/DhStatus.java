package com.earthterrain.compat.dh;

/** Which far terrain Distant Horizons really got in this world, for the message in game. No Distant Horizons classes. */
public enum DhStatus {
    E_RRAIN("Distant Horizons far terrain: made by E-rrain (fast)."),
    DISTANT_HORIZONS("Distant Horizons far terrain: made by Distant Horizons itself (slow, real chunks). "
            + "For E-rrain's fast far terrain set far_terrain = E_RRAIN in the mod's config and reload the world."),
    FAILED("Distant Horizons far terrain: E-rrain could not take over, so Distant Horizons makes it itself (slow). See the log.");

    public final String message;

    /** Null until Distant Horizons has loaded an E-rrain world. */
    private static volatile DhStatus current;

    DhStatus(String message) {
        this.message = message;
    }

    public static DhStatus current() {
        return current;
    }

    public static void set(DhStatus s) {
        current = s;
    }
}
