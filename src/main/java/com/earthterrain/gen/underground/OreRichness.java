package com.earthterrain.gen.underground;

import net.minecraft.world.level.levelgen.placement.PlacedFeature;

/**
 * How rich the rock at a place is in an ore, from 0 (none) to {@link #MAX}; 1 is vanilla's amount. {@link RockOres} gives
 * ore amounts by rock type (G1.9.9); MAX is its highest value.
 * Called from worldgen threads, so it must be thread-safe, and it must depend on the seed and position only.
 */
@FunctionalInterface
public interface OreRichness {
    double MAX = OreKind.MAX;
    OreRichness UNIFORM = (ore, x, y, z) -> 1;

    /** Bounds of {@link #at} for this ore anywhere; tries outside them are settled without looking at the rock. */
    default double min(PlacedFeature ore) { return 0; }

    default double max(PlacedFeature ore) { return MAX; }

    /** @param ore the ore's own placed feature, as its mod or data pack registered it */
    double at(PlacedFeature ore, int x, int y, int z);
}
