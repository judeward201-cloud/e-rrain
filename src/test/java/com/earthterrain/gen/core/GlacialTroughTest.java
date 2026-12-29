package com.earthterrain.gen.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class GlacialTroughTest {
    private static RegionMaps valley(float temp) {
        RegionMaps m = new RegionMaps(0, 0, 64, 0, 32);
        int n = m.n;
        for (int j = 0; j < n; j++) for (int i = 0; i < n; i++) {
            int c = j * n + i;
            m.height[c] = 1000 - 10 * i + 8 * Math.abs(j - n / 2);
            m.temp[c] = temp;
        }
        return m;
    }

    @Test
    void coldValleyIsCutIntoATroughAlongTheFlow() {
        RegionMaps m = valley(0f);
        float[] before = m.height.clone();
        Erosion.glacial(m, Drainage.compute(m.height, m.n), 0.8, null);
        int n = m.n, mid = n / 2;
        for (int i = 30; i < 55; i += 8) {
            double floor = before[mid * n + i] - m.height[mid * n + i];
            double far = before[(mid + 20) * n + i] - m.height[(mid + 20) * n + i];
            assertTrue(floor > 5, "valley floor carved at i=" + i + ": " + floor);
            assertTrue(far < floor, "far slope carved less than the floor at i=" + i);
            // U-shape: the wall next to the floor is pulled down too.
            assertTrue(before[(mid + 2) * n + i] - m.height[(mid + 2) * n + i] > 1, "wall widened at i=" + i);
        }
    }

    @Test
    void warmLandIsNotCarved() {
        RegionMaps m = valley(0.8f);
        float[] before = m.height.clone();
        Erosion.glacial(m, Drainage.compute(m.height, m.n), 1, null);
        assertArrayEquals(before, m.height);
    }

    @Test
    void glacierReachingTheSeaCutsAFjord() {
        RegionMaps m = new RegionMaps(0, 0, 64, 0, 32);
        int n = m.n, mid = n / 2;
        for (int j = 0; j < n; j++) for (int i = 0; i < n; i++) {
            int c = j * n + i;
            m.height[c] = i < 4 ? -30 : 2 + 12 * (i - 4) + 10 * Math.abs(j - mid);
            m.temp[c] = 0f;
        }
        for (int p = 0; p < 4; p++) Erosion.glacial(m, Drainage.compute(m.height, m.n), 1, null);
        assertTrue(m.height[mid * n + 5] < 0, "trough floor at the coast is below sea level: " + m.height[mid * n + 5]);
        assertTrue(m.height[mid * n + 60] > 0, "far inland the floor stays above the sea");
    }
}
