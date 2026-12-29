package com.earthterrain.slide;

/** How easily rain on volcanic ash makes a mudflow: the one setting for it. */
public enum MudRate {
    NEVER(0), RARE(1.6), NORMAL(1), OFTEN(0.6);

    /** The rain it takes, compared with nature. */
    public final double water;

    MudRate(double water) {
        this.water = water;
    }
}
