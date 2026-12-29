package com.earthterrain.weather.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ShadeMathTest {
    @Test
    void theShadowLiesOnTheSideAwayFromTheSun() {
        // Sun in the east, 30 degrees up; the deck 300 blocks over the ground.
        double up = Math.toRadians(30);
        float[] sun = {(float) Math.cos(up), (float) Math.sin(up), 0};
        double[] at = ShadeMath.landing(1000, 70, 50, 370, sun);
        assertEquals(1000 + 300 / Math.tan(up), at[0], 0.1, "the cloud that shades a place stands toward the sun, by height / tangent");
        assertEquals(50, at[1], 1e-6);
    }

    @Test
    void anEvenDeckChangesNothing() {
        for (float through : new float[] {0.05f, 0.15f, 0.29f, 0.45f, 0.8f}) {
            assertEquals(1, ShadeMath.factor(through, ShadeMath.reference(through, 1), 0.5f), 1e-5, "deck that lets through " + through);
        }
    }

    @Test
    void fairWeatherShadesAndAStormBesideTheSunIsDark() {
        float reference = ShadeMath.reference(0.6f, 0.5f);
        assertEquals(1, reference, 1e-6, "a few clouds: the game darkens nothing, so all of the shade is ours");
        assertEquals(1, ShadeMath.factor(1, reference, 0.5f), 1e-6);
        assertTrue(ShadeMath.factor(0.05f, reference, 0.5f) < 0.55f);
        // Seen from under the storm, sunny hills get a little brighter, not twice as bright.
        assertEquals(ShadeMath.BRIGHTEST, ShadeMath.factor(1, ShadeMath.reference(0.1f, 1), 0.5f), 1e-6);
    }

    @Test
    void theReferenceHasNoJumpAsTheSkyCloses() {
        float last = ShadeMath.reference(0.2f, 0);
        for (float a = 0.01f; a <= 1; a += 0.01f) {
            float r = ShadeMath.reference(0.2f, a);
            assertTrue(r <= last + 1e-5 && last - r < 0.08f, "at " + a);
            last = r;
        }
    }

    @Test
    void underARoofNothingChanges() {
        assertEquals(1, ShadeMath.covered(1), 1e-6, "a ceiling one block thick");
        assertEquals(1, ShadeMath.covered(40), 1e-6);
        assertEquals(0, ShadeMath.covered(0), 1e-6, "the top itself");
        assertEquals(0, ShadeMath.covered(0.5f), 1e-6, "the lower half of a stair");
        assertEquals(1, ShadeMath.covered(CoverGrid.UNKNOWN), 1e-6);
        assertEquals(0, ShadeMath.covered(CoverGrid.OPEN), 1e-6);
    }

    @Test
    void noShadowsFromALowSunOrTheMoon() {
        assertEquals(0, ShadeMath.strength((float) Math.sin(Math.toRadians(8))), 1e-3);
        assertEquals(1, ShadeMath.strength(1));
        assertEquals(1, ShadeMath.day(new float[] {1.25f, 1.2f, 1.12f}));
        assertEquals(0, ShadeMath.day(new float[] {0.1f, 0.12f, 0.17f}));
    }

    @Test
    void shadeIsBluerThanSunlight() {
        float[] f = ShadeMath.floor(new float[] {1.25f, 1.2f, 1.12f}, new float[] {0.5f, 0.6f, 0.76f});
        assertTrue(f[0] < f[1] && f[1] < f[2] && f[0] >= 0.45f);
    }
}
