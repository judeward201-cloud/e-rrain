package com.earthterrain.gen.core;

import static com.earthterrain.gen.core.BiomeId.*;
import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** The sea goes from ice over cold water to temperate and warm water, on the shelf and in the deep. */
class SeaIceTest {
    @Test
    void iceGivesWayToColdWaterFirst() {
        for (boolean deep : new boolean[]{false, true}) {
            BiomeId last = null;
            StringBuilder order = new StringBuilder();
            for (double t = 0; t <= 1; t += 0.005) {
                BiomeId b = Biomes.sea(t, deep);
                assertTrue(b.isOcean() && Biomes.ocean(b), b + " is sea");
                if (b != last) order.append(b).append(' ');
                last = b;
            }
            assertEquals(deep ? "FROZEN_OCEAN DEEP_COLD_OCEAN DEEP_OCEAN " : "FROZEN_OCEAN COLD_OCEAN OCEAN WARM_OCEAN ", order.toString());
        }
    }

    @Test
    void drownedShoresFollowTheSameSteps() {
        assertEquals(FROZEN_OCEAN, Biomes.refine(BEACH, 48, 63, false, 0.1, 0.1));
        assertEquals(COLD_OCEAN, Biomes.refine(BEACH, 48, 63, false, 0.3, 0.1));
    }

    @Test
    void oldBiomesKeepTheirNumbers() {
        assertEquals(38, CLOUD_FOREST.ordinal(), "region files store the number");
        assertEquals("minecraft:deep_cold_ocean", DEEP_COLD_OCEAN.namespace() + ":" + DEEP_COLD_OCEAN.vanillaName());
    }
}
