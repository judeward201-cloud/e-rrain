package com.earthterrain.gen.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** Lakes get deeper with their width, ponds stay shallow, the slope is gradual (G1.9.32). */
class LakeBedsTest {
    private static double middleOf(int width) {
        int r = width / 64;
        return LakeBeds.depth(LakeBeds.shore((i, j) -> i * i + j * j <= r * r, 0, 0, 32));
    }

    @Test
    void depthGrowsWithWidth() {
        assertTrue(middleOf(64) < 3, "pond " + middleOf(64));
        assertTrue(middleOf(450) >= 12 && middleOf(450) <= 25, "450 wide: " + middleOf(450));
        assertTrue(middleOf(250) > 5 && middleOf(250) < middleOf(450), "250 wide: " + middleOf(250));
        assertTrue(middleOf(1200) > 30 && middleOf(1200) < 45, "1200 wide: " + middleOf(1200));
    }

    @Test
    void marginIsShallowAndTheSlopeGradual() {
        assertEquals(0, LakeBeds.depth(LakeBeds.MARGIN));
        assertTrue(LakeBeds.depth(LakeBeds.MARGIN + 10) < 1);
        for (int d = 0; d < 1000; d++) {
            double step = LakeBeds.depth(d + 1) - LakeBeds.depth(d);
            assertTrue(step >= 0 && step < 0.2, "at " + d + ": " + step);
        }
    }

    @Test
    void bedIsNeverRaisedAndTheShoreStays() {
        assertEquals(0, LakeBeds.deepen(0, 0, 500, 1, 1));
        for (double old = 0.1; old < 80; old += 0.7) assertTrue(LakeBeds.deepen(old, old, 300, -1, -1) >= old);
        assertEquals(80, LakeBeds.deepen(80, 80, 100, 0, 0), 1.5, "deep lakes stay as they are");
        assertEquals(3, LakeBeds.deepen(3, 0, 300, 0, 0), 1e-9, "a channel through an island is not deepened");
    }

    @Test
    void distanceIsToTheNearestShore() {
        LakeBeds.Cells strip = (i, j) -> i > -3 && i < 6;
        assertEquals(96, LakeBeds.shore(strip, 0, 7, 32));
        assertEquals(0, LakeBeds.shore(strip, 6, 0, 32));
        assertEquals(LakeBeds.SEARCH * 32, LakeBeds.shore((i, j) -> true, 0, 0, 32));
        assertEquals(Math.sqrt(8) * 32, LakeBeds.shore((i, j) -> i != 2 || j != -2, 0, 0, 32), 1e-3);
    }
}
