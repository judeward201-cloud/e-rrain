package com.earthterrain.weather.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class PrecipLookTest {
    @Test
    void calmRainFallsStraight() {
        double[] s = PrecipLook.slant(0, 0, false);
        assertEquals(0, s[0]); assertEquals(0, s[1]);
    }

    @Test
    void windSlantsSnowMoreThanRainAndIsCapped() {
        double[] rain = PrecipLook.slant(4, 0, false), snow = PrecipLook.slant(4, 0, true);
        assertEquals(0.5, rain[0], 1e-9);
        assertTrue(snow[0] > rain[0]);
        double[] gale = PrecipLook.slant(30, 30, false);
        assertEquals(PrecipLook.MAX_RAIN_SLANT, Math.hypot(gale[0], gale[1]), 1e-9);
    }

    @Test
    void stormRainIsHeavierDarkerFaster() {
        assertTrue(PrecipLook.alpha(0.5f, 1, 1) > PrecipLook.alpha(0.5f, 0.2f, 0));
        assertTrue(PrecipLook.shade(1) < 0.6f);
        assertEquals(1, PrecipLook.shade(0));
        assertTrue(PrecipLook.speed(1) > PrecipLook.speed(0));
    }

    @Test
    void noRainAboveTheDeck() {
        assertEquals(0, PrecipLook.aboveDeck(-50, 200)); // under the base
        assertEquals(0, PrecipLook.aboveDeck(100, 200)); // inside the cloud
        assertEquals(1, PrecipLook.aboveDeck(220, 200)); // over the top
        assertEquals(1, PrecipLook.aboveDeck(20, 0));    // over the base where there is no cloud
    }

    @Test
    void curtainsOnlyFarAndUnderRain() {
        assertEquals(0, PrecipLook.curtain(1, 50, 3000));
        assertEquals(0, PrecipLook.curtain(0.02, 1000, 3000));
        assertTrue(PrecipLook.curtain(1, 1000, 3000) > 0.9f);
        assertTrue(PrecipLook.curtain(1, 2900, 3000) < 0.2f);
        assertTrue(PrecipLook.curtain(1.5, 1000, 3000) >= PrecipLook.curtain(0.3, 1000, 3000));
    }
}
