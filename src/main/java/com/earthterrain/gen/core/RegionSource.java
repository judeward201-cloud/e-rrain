package com.earthterrain.gen.core;

/** Where finished regions come from: the game's region manager, or a plain cache in tools and tests. */
public interface RegionSource {
    long seed();

    GenSettings settings();

    WorldNoise noise();

    RegionMaps region(int rx, int rz);

    /** The volcanoes that have blown their tops off (G4.1.1.12). Grows while a world runs; each list itself never changes. */
    default java.util.List<LostTop> lostTops() {
        return java.util.List.of();
    }
}
