package com.earthterrain.gen.underground;

import com.earthterrain.gen.core.RockField;

/** The ores that follow the rock (G1.9.9), each with the rock it is common in. Plain Java; {@link RockOres} places them. */
public enum OreKind {
    COAL(RockField.SHALE), IRON(RockField.LIMESTONE), LAPIS(RockField.SANDSTONE), COPPER(RockField.VOLCANIC), DIAMOND(RockField.VOLCANIC),
    GOLD(RockField.BASEMENT), REDSTONE(RockField.BASEMENT), EMERALD(RockField.BASEMENT);

    /** Highest factor; {@link OreRichness#MAX} is the same. */
    static final double MAX = 2;
    /** Share of the ground each rock takes up, by rock index (measured over 12 seeds; OreKindTest checks it). */
    static final double[] SHARE = {0.298, 0.182, 0.108, 0.077, 0.233, 0.102};
    /** The same for basement under the mountain biomes emeralds are found in. */
    static final double MOUNTAIN_BASEMENT = 0.51;

    final int home;

    OreKind(int home) {
        this.home = home;
    }

    /** The factor outside the home rock, the lowest there is; the home rock's is the highest. */
    double poor() {
        return factor(home == 0 ? 1 : 0);
    }

    double rich() {
        return factor(home);
    }

    /** Amount of this ore in a rock, 1 = the ore's own amount; averages 1 over all rocks. */
    double factor(int rock) {
        double share = this == EMERALD ? MOUNTAIN_BASEMENT : SHARE[home];
        double rich = Math.min(MAX, 0.75 / share); // at least a quarter of the ore stays outside its home rock
        return rock == home ? rich : (1 - rich * share) / (1 - share);
    }
}
