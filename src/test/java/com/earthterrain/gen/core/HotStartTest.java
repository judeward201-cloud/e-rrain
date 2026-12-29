package com.earthterrain.gen.core;

import static com.earthterrain.gen.core.BiomeId.*;
import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** Where the hot biomes start (G1.4.8.2): 14 C. */
class HotStartTest {
    /** The biome in the middle of flat land of one climate, far from water. */
    static BiomeId pick(double t, double r, double h) {
        RegionMaps m = new RegionMaps(0, 0, 64, 8, 32);
        java.util.Arrays.fill(m.temp, (float) t);
        java.util.Arrays.fill(m.tsl, (float) t);
        java.util.Arrays.fill(m.rain, (float) r);
        java.util.Arrays.fill(m.height, (float) h);
        Biomes.assign(m);
        return BiomeId.byId(m.biome[m.n * m.n / 2 + m.n / 2]);
    }

    @Test
    void startsAt14Degrees() {
        assertEquals(0.58, Biomes.HOT);
        assertEquals(Biomes.HOT, Biomes.DESERT_MIN);
        assertEquals(PLAINS, pick(0.57, 0.1, 100));
        assertEquals(DESERT, pick(0.59, 0.1, 100));
        assertEquals(BADLANDS, pick(0.59, 0.1, 280));
        assertEquals(MEDITERRANEAN_SCRUB, pick(0.59, 0.25, 100));
        assertEquals(SAVANNA, pick(0.67, 0.25, 100), "savanna starts at 18 C");
    }

    /** The neighbour rule can put a cell a little below 14 C in the desert class: it stays desert at the default. */
    @Test
    void neighbourRuleDesertStays() {
        assertEquals(DESERT, Biomes.dryHot(0.5, 100));
        assertEquals(BADLANDS, Biomes.dryHot(0.5, 280));
    }

    /** Badlands start at 250 blocks above the sea (user, G1.4.14); from 150 they took nearly two thirds of the hot, dry land. */
    @Test
    void badlandsHeight() {
        double high = Biomes.BADLANDS_MIN_H;
        assertEquals(250, high);
        assertEquals(DESERT, pick(0.7, 0.1, 240));
        assertEquals(BADLANDS, pick(0.7, 0.1, 260));
        try {
            Biomes.BADLANDS_MIN_H = 150;
            assertEquals(BADLANDS, pick(0.7, 0.1, 240));
        } finally {
            Biomes.BADLANDS_MIN_H = high;
        }
    }

    /** What the two settings do, so the measured variants are the ones the vault note describes. */
    @Test
    void settingsMoveTheStart() {
        double hot = Biomes.HOT, desert = Biomes.DESERT_MIN;
        try {
            Biomes.DESERT_MIN = 0.66;
            assertEquals(MEDITERRANEAN_SCRUB, pick(0.6, 0.1, 100), "desert alone: scrub takes its place");
            assertEquals(MEDITERRANEAN_SCRUB, pick(0.6, 0.1, 280), "badlands too");
            assertEquals(DESERT, pick(0.67, 0.1, 100));
            Biomes.HOT = 0.66;
            assertEquals(PLAINS, pick(0.6, 0.1, 100), "the whole hot band: plains");
            assertEquals(PLAINS, pick(0.6, 0.25, 100), "no scrub left");
        } finally {
            Biomes.HOT = hot;
            Biomes.DESERT_MIN = desert;
        }
    }
}
