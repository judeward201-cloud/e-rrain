package com.earthterrain.weather.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Arrays;
import org.junit.jupiter.api.Test;

class FogMapTest {
    private static CloudField field(int originX, int fog, int floor) {
        int c = CloudField.SIZE * CloudField.SIZE;
        byte[] fo = new byte[c], fl = new byte[c];
        Arrays.fill(fo, (byte) fog);
        Arrays.fill(fl, (byte) floor);
        return new CloudField(originX, 0, 0, 0, new byte[c], new byte[c], new byte[c], new byte[c], new byte[c], fo, fl);
    }

    @Test
    void noFogIsExactlyNothing() {
        assertEquals(0, FogMap.thickness(0));
        FogMap m = new FogMap();
        m.follow(field(0, 0, 10), 0);
        assertEquals(Float.NEGATIVE_INFINITY, m.highest());
    }

    @Test
    void moreFogIsThickerAndDeeper() {
        for (double f = 0; f < 1; f += 0.01) {
            assertTrue(FogMap.thickness(f + 0.01) >= FogMap.thickness(f));
            assertTrue(FogMap.top(f + 0.01, 70) >= FogMap.top(f, 70));
        }
        assertEquals(60, -Math.log(0.02) / FogMap.thickness(1), 0.1, "sight in the densest");
    }

    @Test
    void goesAwaySlowlyAndWholly() {
        FogMap m = new FogMap();
        m.follow(field(0, 255, 10), 0);
        float full = m.texels()[0];
        assertEquals(80 + 55, m.highest(), 0.1);
        m.follow(field(256, 0, 10), 0.05);
        assertEquals(full, m.texels()[0], full * 0.01);
        for (int i = 0; i < 300; i++) m.follow(field(256, 0, 10), 1);
        assertEquals(Float.NEGATIVE_INFINITY, m.highest());
    }

    @Test
    void steamOnlyOverWarmWaterInCalmAir() {
        assertEquals(0, CloudField.steam(20, 15, 0.1), "warm air");
        assertEquals(0, CloudField.steam(-10, 10, 2), "wind blows it away");
        assertTrue(CloudField.steam(0, 10, 0.1) > 0.2);
        assertTrue(CloudField.steam(-40, 10, 0) <= 0.35, "it stays thin");
    }
}
