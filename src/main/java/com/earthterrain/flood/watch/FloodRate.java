package com.earthterrain.flood.watch;

/**
 * How often rivers flood: the one setting for it. It says how much water a river is used to; a river used to more floods less often and less high.
 * The table of what each does is in the vault note Floods.
 */
public enum FloodRate {
    NEVER(Double.POSITIVE_INFINITY), RARE(2), NORMAL(1), OFTEN(0.6), VERY_OFTEN(0.35);

    /** The normal flow is multiplied by this. */
    public final double used;

    FloodRate(double used) {
        this.used = used;
    }
}
