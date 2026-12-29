package com.earthterrain.quake.core;

/** How often the ground shakes: the one setting for it (G4.2.2). What each means for a player is counted in the vault note Earthquakes. */
public enum QuakeRate {
    NEVER(0), RARE(0.25), NORMAL(1), OFTEN(3);

    /** How many times as many quakes as {@link Quakes} has by itself. */
    public final double times;

    QuakeRate(double times) {
        this.times = times;
    }
}
