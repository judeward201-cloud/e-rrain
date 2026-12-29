package com.earthterrain.gen.core;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Basic guarantees of the region pipeline. Regions are saved and regenerated, so they must be reproducible. */
class RegionPipelineTest {
    private static RegionMaps generate(long seed, int rx, int rz) {
        return RegionPipeline.generate(new WorldNoise(seed, GenSettings.DEFAULT), GenSettings.DEFAULT, rx, rz);
    }

    @Test
    void sameSeedAndRegionGiveIdenticalMaps() {
        RegionMaps a = generate(12345L, 0, 0);
        RegionMaps b = generate(12345L, 0, 0);
        assertArrayEquals(a.height, b.height, "height");
        assertArrayEquals(a.river, b.river, "river");
        assertArrayEquals(a.biome, b.biome, "biome");
    }

    @Test
    void heightsAreFinite() {
        RegionMaps m = generate(12345L, 1, -1);
        for (int c = 0; c < m.height.length; c++) {
            assertTrue(Float.isFinite(m.height[c]), "height at cell " + c + " is " + m.height[c]);
        }
    }
}
