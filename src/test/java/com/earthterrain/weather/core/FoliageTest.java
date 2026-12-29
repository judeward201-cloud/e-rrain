package com.earthterrain.weather.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Arrays;
import org.junit.jupiter.api.Test;

class FoliageTest {
    static final double YEAR = 96;

    @Test
    void leavesTurnInAutumnColdAndGreenInSpring() {
        assertEquals(0, Foliage.leafTarget(20, 0.45 * YEAR, YEAR), 1e-9); // warm late summer
        assertEquals(1, Foliage.leafTarget(4, 0.65 * YEAR, YEAR), 1e-9); // cold autumn
        assertTrue(Foliage.leafTarget(10, 0.65 * YEAR, YEAR) > 0.3);
        assertEquals(1, Foliage.leafTarget(-5, 0.9 * YEAR, YEAR), 1e-9); // winter
        assertEquals(0, Foliage.leafTarget(10, 0.15 * YEAR, YEAR), 1e-9); // spring warm
        assertEquals(0, Foliage.leafTarget(26, 0.7 * YEAR, YEAR), 1e-9); // tropics never turn
    }

    @Test
    void grassDriesInColdAndHeatButRainKeepsItGreen() {
        assertEquals(0, Foliage.dryTarget(14, 0), 1e-9);
        assertTrue(Foliage.dryTarget(-6, 1) > 0.9);
        assertTrue(Foliage.dryTarget(30, 0) > 0.9);
        assertEquals(0, Foliage.dryTarget(30, 1), 1e-9);
    }

    @Test
    void fieldChangesOverDaysNotOvernight() {
        int n = 2;
        float[] t = new float[n * n], p = new float[n * n];
        Arrays.fill(t, 20);
        Foliage.Field f = new Foliage.Field();
        double day = 0.45 * YEAR;
        f.update(0, 0, 256, n, t, p, day, YEAR);
        assertEquals(0, f.at(0, 0)[0], 1e-6);
        Arrays.fill(t, 2); // sudden cold snap in autumn
        day = 0.6 * YEAR;
        f.update(0, 0, 256, n, t, p, day, YEAR); // first jump of many days snaps
        float jumped = f.at(0, 0)[0];
        assertTrue(jumped > 0.9, "a long jump counts as days passing");
        Arrays.fill(t, 25);
        // one Minecraft day of warmth, in 40-tick steps: less than a third of the way back
        for (int s = 1; s <= 600; s++) f.update(0, 0, 256, n, t, p, day + s / 600.0, YEAR);
        float after = f.at(0, 0)[0];
        assertTrue(after < jumped && after > jumped * 0.6, "after one day " + after);
    }

    @Test
    void patchSamplesAndStepsSmoothly() {
        Foliage.Patch target = new Foliage.Patch(0, 0, 256, 3, new float[] {0, 0, 0, 0, 1, 0, 0, 0, 0}, new float[9]);
        assertEquals(1, target.leafAt(384, 384), 0.01); // centre of the middle cell
        assertEquals(0.5, target.leafAt(256, 384), 0.01); // halfway to the left cell
        assertEquals(0, Foliage.Patch.EMPTY.leafAt(5, 5));
        Foliage.Patch shown = new Foliage.Patch(0, 0, 256, 3, new float[9], new float[9]);
        Foliage.Patch next = shown.stepToward(target, 0.125f);
        assertEquals(0.125f, next.leafAt(384, 384), 0.01);
        assertEquals(0.875f, next.maxDiff(target), 1e-6);
        // moved one cell: the new column is taken as is
        Foliage.Patch moved = new Foliage.Patch(1, 0, 256, 3, new float[] {0, 0, 0.7f, 1, 0, 0.7f, 0, 0, 0.7f}, new float[9]);
        Foliage.Patch m = next.stepToward(moved, 0.125f);
        assertEquals(0.7f, m.leaf()[2], 1e-6);
        assertEquals(0.25f, m.leaf()[3], 1e-6);
    }

    @Test
    void coloursKeepBaseWhenGreenAndTurnWhenTurned() {
        int base = 0x59AE30;
        assertEquals(base, Foliage.leaf(base, 0, 0.5));
        assertEquals(base, Foliage.grass(base, 0));
        assertEquals(base, Foliage.evergreen(base, 0));
        int yellow = Foliage.birch(base, 0.8, 0.9);
        assertTrue(((yellow >> 16) & 255) > 180, Integer.toHexString(yellow));
        int ever = Foliage.evergreen(0x619961, 1);
        assertTrue(Math.abs(((ever >> 8) & 255) - 0x99) < 30, "evergreens barely change");
    }

    @Test
    void temperateForestReachesOrangeAndRedInAutumn() {
        double turn = Foliage.leafTarget(10, 0.65 * YEAR, YEAR);
        assertTrue(turn >= 0.75, "10 C mid autumn: " + turn);
        assertEquals(0, Foliage.leafTarget(16, 0.4 * YEAR, YEAR), 1e-9); // cool mid-summer stays green
        assertEquals(1, Foliage.leafTarget(5, 0.9 * YEAR, YEAR), 1e-9); // a mild late winter does not green again
        int base = 0x59AE30;
        int red = Foliage.leaf(base, turn, 0.9);
        assertTrue(((red >> 16) & 255) > 2 * ((red >> 8) & 255), "red tree: " + Integer.toHexString(red));
        int orange = Foliage.leaf(base, turn, 0.6);
        assertTrue(((orange >> 16) & 255) > 180 && ((orange >> 8) & 255) < 140, "orange tree: " + Integer.toHexString(orange));
    }
}
