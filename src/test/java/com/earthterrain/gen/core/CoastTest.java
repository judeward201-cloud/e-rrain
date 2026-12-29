package com.earthterrain.gen.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CoastTest {
    /** Sea in the west (i < 20), land rising east; the north half soft rock, the south half hard. */
    private static RegionMaps coast(double[] hard) {
        RegionMaps m = new RegionMaps(0, 0, 64, 0, 32);
        for (int j = 0; j < 64; j++) for (int i = 0; i < 64; i++) {
            int c = j * 64 + i;
            m.height[c] = i < 20 ? -20 : 10 + (i - 20) * 4;
            hard[c] = j < 32 ? 0.5 : 1.5;
        }
        return m;
    }

    private static int shore(RegionMaps m, int j) {
        int i = 0;
        while (m.height[j * 64 + i] <= 0) i++;
        return i;
    }

    @Test
    void softRockRetreatsHardRockStands() {
        double[] hard = new double[64 * 64];
        RegionMaps m = coast(hard);
        for (int p = 0; p < 4; p++) Coast.waves(m, hard, null);
        int soft = shore(m, 16), firm = shore(m, 48);
        assertTrue(soft >= 22, "soft coast retreats into a bay: " + soft);
        assertTrue(firm <= 21, "hard coast stays as a headland: " + firm);
        // The hard shore keeps a steep face: its first land cell stands well above the sea.
        assertTrue(m.height[48 * 64 + firm] > 8, "headland face " + m.height[48 * 64 + firm]);
    }

    @Test
    void shelteredBayIsNotWorn() {
        double[] hard = new double[64 * 64];
        java.util.Arrays.fill(hard, 0.5);
        RegionMaps m = new RegionMaps(0, 0, 64, 0, 32);
        java.util.Arrays.fill(m.height, 30);
        m.height[32 * 64 + 32] = -5; // a one-cell pond-like inlet, almost no open sea in front
        Coast.waves(m, hard, null);
        assertEquals(30, m.height[32 * 64 + 33], 1e-6);
    }

    @Test
    void offSwitchChangesNothing() {
        double[] hard = new double[64 * 64];
        RegionMaps m = coast(hard);
        float[] before = m.height.clone();
        Coast.STRENGTH = 0;
        try { Coast.waves(m, hard, null); } finally { Coast.STRENGTH = 1; }
        assertArrayEquals(before, m.height);
    }
}
