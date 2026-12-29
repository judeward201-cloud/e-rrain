package com.earthterrain.hazard.core;

/** The setting for blizzards: how hard it must blow while it snows, so also how often there is one. */
public enum BlizzardRate {
    NEVER(0), RARE(1.25), NORMAL(1), OFTEN(0.75);

    /** Times the wind that a blizzard needs at NORMAL. */
    final double wind;

    BlizzardRate(double wind) {
        this.wind = wind;
    }
}
