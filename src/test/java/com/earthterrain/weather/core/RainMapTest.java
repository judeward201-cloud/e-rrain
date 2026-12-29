package com.earthterrain.weather.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Arrays;
import org.junit.jupiter.api.Test;

class RainMapTest {
    private static CloudField field(int originX, int rain, int snow) {
        int c = CloudField.SIZE * CloudField.SIZE;
        byte[] ra = new byte[c], sn = new byte[c];
        Arrays.fill(ra, (byte) rain);
        Arrays.fill(sn, (byte) snow);
        return new CloudField(originX, 0, 0, 0, new byte[c], ra, new byte[c], new byte[c], sn);
    }

    @Test
    void noRainIsExactlyNothing() {
        assertEquals(0, RainMap.thickness(0, 0));
        assertEquals(0, RainMap.thickness(0, 1));
        RainMap m = new RainMap();
        m.follow(field(0, 0, 255), 0);
        assertTrue(m.dry());
        for (float f : m.texels()) assertEquals(0, f);
    }

    @Test
    void moreRainNeverGivesMoreSight() {
        for (double snow = 0; snow <= 1; snow += 0.25) for (double r = 0; r < 3; r += 0.01)
            assertTrue(RainMap.thickness(r + 0.01, snow) >= RainMap.thickness(r, snow), r + " " + snow);
        assertTrue(RainMap.thickness(0.5, 1) > RainMap.thickness(0.5, 0), "snow hides more");
    }

    @Test
    void sightAsAgreed() {
        assertEquals(250, RainMap.sight(2, 0), 1);
        assertEquals(250, RainMap.sight(5, 1), 1, "never less, whatever falls");
        assertEquals(1500, RainMap.sight(0.5, 0), 10);
    }

    @Test
    void followsWithoutJumpsAndEndsDry() {
        RainMap m = new RainMap();
        m.follow(field(0, 255, 0), 0);
        float full = m.texels()[0];
        // The player walks one node on: known rain stays, and now it stops.
        m.follow(field(CloudField.STEP, 0, 0), 0.05);
        assertEquals(full, m.texels()[0], full * 0.02);
        assertEquals(0, m.texels()[(CloudField.SIZE - 1) * 2], "a node not known before starts at its value");
        for (int i = 0; i < 100; i++) m.follow(field(CloudField.STEP, 0, 0), 1);
        assertTrue(m.dry());
    }
}
