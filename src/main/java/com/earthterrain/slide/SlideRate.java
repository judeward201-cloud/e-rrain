package com.earthterrain.slide;

/** How often slopes come down by themselves: the one setting for it. What each does is in the vault note Landslides. */
public enum SlideRate {
    NEVER(0), RARE(2), NORMAL(6), OFTEN(14), VERY_OFTEN(40);

    /** Water in the ground beyond what is normal counts so many times. */
    public final double water;

    SlideRate(double water) {
        this.water = water;
    }
}
