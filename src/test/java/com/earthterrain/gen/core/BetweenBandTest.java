package com.earthterrain.gen.core;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** G1.4.4.1: snow against desert or badlands gets a two-step band (taiga on the snow side, forest on the hot side). */
class BetweenBandTest {
    @Test
    void snowAgainstHotMakesTwoFittingHalves() {
        BiomeId[] snow = {BiomeId.SNOWY_PLAINS, BiomeId.SNOWY_TAIGA, BiomeId.SNOWY_SLOPES, BiomeId.GROVE};
        BiomeId[] hot = {BiomeId.DESERT, BiomeId.BADLANDS, BiomeId.SAVANNA, BiomeId.MEDITERRANEAN_SCRUB};
        // Jungle is four classes from snow and would need a three-step band; inside a region the treeline belt covers it.
        for (BiomeId s : snow) for (BiomeId h : hot) {
            assertTrue(Biomes.incompatible(s, h));
            BiomeId[] around = {s, h};
            BiomeId sb = Biomes.between(s, h, around), hb = Biomes.between(h, s, around);
            String m = s + "|" + h + " -> " + sb + "|" + hb;
            assertFalse(Biomes.incompatible(sb, s), m);
            assertFalse(Biomes.incompatible(hb, h), m);
            assertFalse(Biomes.incompatible(sb, hb), m);
            assertFalse(Biomes.snowy(hb), m);
        }
    }

    /** G1.4.4.5: jungle against snow gets a three-step band whose centre fits both steps. */
    @Test
    void jungleAgainstSnowMakesThreeSteps() {
        BiomeId[] snow = {BiomeId.SNOWY_PLAINS, BiomeId.SNOWY_TAIGA, BiomeId.SNOWY_SLOPES, BiomeId.GROVE};
        BiomeId[] hot = {BiomeId.JUNGLE};
        for (BiomeId s : snow) for (BiomeId h : hot) {
            BiomeId[] around = {s, h};
            BiomeId sb = Biomes.between(s, h, around), hb = Biomes.between(h, s, around), mid = Biomes.middle(s, h, around);
            String m = s + "|" + h + " -> " + sb + "|" + mid + "|" + hb;
            assertFalse(Biomes.incompatible(sb, s), m);
            assertFalse(Biomes.incompatible(hb, h), m);
            assertTrue(mid != null, m);
            assertFalse(Biomes.incompatible(mid, sb), m);
            assertFalse(Biomes.incompatible(mid, hb), m);
            assertFalse(Biomes.snowy(mid), m);
        }
        assertTrue(Biomes.middle(BiomeId.SNOWY_PLAINS, BiomeId.DESERT, new BiomeId[]{BiomeId.SNOWY_PLAINS, BiomeId.DESERT}) == null);
    }

    @Test
    void bridgeableStillUsesOneBiome() {
        BiomeId b = Biomes.between(BiomeId.SNOWY_TAIGA, BiomeId.DARK_FOREST);
        assertFalse(Biomes.incompatible(b, BiomeId.SNOWY_TAIGA));
        assertFalse(Biomes.incompatible(b, BiomeId.DARK_FOREST));
    }
}
