package com.earthterrain.gen.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** G1.4.9: snowy biomes only in a tundra climate or above the snow line (Y 800). */
class SnowLineTest {
    @Test
    void snowOnlyInTundraOrHigh() {
        assertFalse(Biomes.snowAllowed(500, 0.5), "temperate mountain at Y 563");
        assertTrue(Biomes.snowAllowed(900, 0.5), "temperate mountain above Y 800");
        assertTrue(Biomes.snowAllowed(50, 0.1), "tundra lowland");
    }
}
