package com.earthterrain.weather.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

/** G2.1.23: season names for /tc season set. */
class SeasonTest {
    @Test
    void namesLeadToTheMiddleOfTheirSeason() {
        for (double year : new double[] {96, 40, 365}) {
            for (String s : Season.NAMES) assertEquals(s, Season.name(Season.middle(s, year), year));
            assertEquals(1, Season.factor(Season.middle("summer", year), year), 1e-9);
            assertEquals(-1, Season.factor(Season.middle("winter", year), year), 1e-9);
        }
        assertEquals(84, Season.middle("winter", 96), 1e-9);
        assertThrows(IllegalArgumentException.class, () -> Season.middle("monsoon", 96));
    }
}
