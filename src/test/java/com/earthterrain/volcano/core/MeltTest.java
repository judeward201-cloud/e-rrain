package com.earthterrain.volcano.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class MeltTest {
    private static boolean water(int y, int natural, int top, int bottom, boolean below) {
        return Melt.water(y, Melt.level(natural, top, bottom, below));
    }

    @Test
    void frozenOverRiverIsWaterAgain() {
        assertTrue(water(120, 120, 120, 120, true));
    }

    @Test
    void floeAboveTheSeaIsGoneAndItsFootIsWater() {
        assertFalse(water(63, 62, 63, 61, true));
        assertTrue(water(62, 62, 63, 61, true));
    }

    @Test
    void icebergGoesAboveTheSeaDownToItsFoot() {
        for (int y = 80; y >= 40; y--) assertEquals(y <= 62, water(y, 62, 80, 40, true), "y " + y);
    }

    @Test
    void iceOnLandLeavesNoWater() {
        assertFalse(water(200, Integer.MIN_VALUE, 200, 200, false));
        assertFalse(water(200, Integer.MIN_VALUE, 203, 198, false));
        // A tall pile over water that the land does not have there is no pond's skin.
        assertFalse(water(200, Integer.MIN_VALUE, 204, 200, true));
    }

    /** Water at 62 and below, ice at 60..55 and, past a gap of water, 50..48; floor at 40. */
    @Test
    void iceUnderWaterMeltsDownToTheFloor() {
        List<Integer> melted = new ArrayList<>();
        Melt.sunk(y -> y <= 40 ? Melt.Cell.OTHER : y >= 55 && y <= 60 || y >= 48 && y <= 50 ? Melt.Cell.ICE : Melt.Cell.WATER, 61, -64, melted::add);
        assertEquals(List.of(60, 59, 58, 57, 56, 55, 50, 49, 48), melted);
    }

    @Test
    void iceUnderTheSeaFloorStays() {
        List<Integer> melted = new ArrayList<>();
        Melt.sunk(y -> y == 50 ? Melt.Cell.OTHER : y < 50 ? Melt.Cell.ICE : Melt.Cell.WATER, 62, -64, melted::add);
        assertTrue(melted.isEmpty());
    }

    @Test
    void theSearchEndsAtTheWorldsBottom() {
        List<Integer> melted = new ArrayList<>();
        Melt.sunk(y -> Melt.Cell.ICE, -60, -64, melted::add);
        assertEquals(List.of(-60, -61, -62, -63, -64), melted);
    }

    @Test
    void frozenPondOfOnesOwnStaysAPond() {
        assertTrue(water(150, Integer.MIN_VALUE, 150, 150, true));
    }
}
