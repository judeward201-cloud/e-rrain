package com.earthterrain.gen.core;

/** Biomes the pipeline can assign: vanilla ones, then E-rrain's own (namespace earth_terrain, vanilla blocks only). */
public enum BiomeId {
    OCEAN(0x2050c0), DEEP_OCEAN(0x102a80), FROZEN_OCEAN(0x8090d0), WARM_OCEAN(0x30a0d0),
    RIVER(0x3070ff), BEACH(0xf0e0a0), STONY_SHORE(0x909090),
    JAGGED_PEAKS(0xe0e8f0), STONY_PEAKS(0x8a8a80), FROZEN_PEAKS(0xc8e0ff), SNOWY_SLOPES(0xf0f4ff),
    GROVE(0x80a090), MEADOW(0xa0d070), WINDSWEPT_HILLS(0x709070), WINDSWEPT_FOREST(0x407050),
    SWAMP(0x4a6a3a), MANGROVE_SWAMP(0x2a5a2a),
    SNOWY_PLAINS(0xffffff), SNOWY_TAIGA(0xb0c8c0), PLAINS(0x8db360), TAIGA(0x2e6050),
    FOREST(0x2e8a2e), BIRCH_FOREST(0x5aa05a), DARK_FOREST(0x1e4a1e),
    DESERT(0xf0d070), SAVANNA(0xbdb25f), SPARSE_JUNGLE(0x60a020), JUNGLE(0x208010), BADLANDS(0xd06030),
    // E-rrain biomes (append only: ordinals are stored in region files).
    ALPINE_TUNDRA(0x93a86a, true), TEMPERATE_RAINFOREST(0x2f6a28, true), COLD_STEPPE(0xa8a86a, true),
    FLOODPLAIN_FOREST(0x4f8a38, true), MEDITERRANEAN_SCRUB(0xa9b56a, true), BOREAL_BOG(0x6a7a48, true),
    SALT_MARSH(0x7c9a8a, true), KELP_SHELF(0x2a6a8a, true), CORAL_SHELF(0x40c0d0, true), CLOUD_FOREST(0x3a8a50, true),
    // Vanilla again: the cold sea between ice and temperate water.
    COLD_OCEAN(0x3a5ab8), DEEP_COLD_OCEAN(0x263c98),
    // River and lake water in snowy land (G1.4.15); chosen per column, never in the region maps.
    FROZEN_RIVER(0xa0b0ff);

    public final int color;
    public final boolean custom;

    BiomeId(int color) {
        this(color, false);
    }

    BiomeId(int color, boolean custom) {
        this.color = color;
        this.custom = custom;
    }

    /** Biome path (without namespace). */
    public String vanillaName() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }

    public String namespace() {
        return custom ? "earth_terrain" : "minecraft";
    }

    private static final BiomeId[] VALUES = values();

    public static BiomeId byId(int id) {
        return VALUES[id];
    }

    public boolean isOcean() {
        return this == OCEAN || this == DEEP_OCEAN || this == FROZEN_OCEAN || this == WARM_OCEAN || this == KELP_SHELF || this == CORAL_SHELF
                || this == COLD_OCEAN || this == DEEP_COLD_OCEAN;
    }

    public boolean isAlpine() {
        return this == JAGGED_PEAKS || this == STONY_PEAKS || this == FROZEN_PEAKS || this == SNOWY_SLOPES || this == GROVE;
    }
}
