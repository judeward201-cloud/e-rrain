package com.earthterrain.gen.core;

/** Where finished regions come from: the game's region manager, or a plain cache in tools and tests. */
public interface RegionSource {
    long seed();

    GenSettings settings();

    WorldNoise noise();

    RegionMaps region(int rx, int rz);
}
