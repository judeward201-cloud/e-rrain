package com.earthterrain.weather.client;

import static org.junit.jupiter.api.Assertions.*;

import com.earthterrain.weather.core.CloudField;
import com.earthterrain.weather.core.Rainbow;
import com.earthterrain.weather.core.SkyRing;
import org.junit.jupiter.api.Test;

class StormSkyTest {
    private interface At {
        double of(double x, double z);
    }

    private static CloudField field(At cover, At rain, At instab) {
        int n = CloudField.SIZE, c = n * n, o = -n / 2 * CloudField.STEP;
        byte[] cv = new byte[c], ra = new byte[c], in = new byte[c];
        for (int j = 0; j < n; j++) for (int i = 0; i < n; i++) {
            double x = o + i * CloudField.STEP, z = o + j * CloudField.STEP;
            cv[j * n + i] = (byte) Math.round(255 * cover.of(x, z));
            ra[j * n + i] = (byte) Math.round(255 * rain.of(x, z) / 2);
            in[j * n + i] = (byte) Math.round(255 * instab.of(x, z) / 20);
        }
        return new CloudField(o, o, 0, 0, cv, ra, in, new byte[c]);
    }

    private static SkyRing ring(CloudField f) {
        SkyRing r = new SkyRing();
        r.follow(f, 0, 0, 0, SkyOverlay.LOOK);
        return r;
    }

    @Test
    void clearAllRoundIsNothing() {
        for (float v : ring(field((x, z) -> 0.1, (x, z) -> 0, (x, z) -> 2)).values()) assertEquals(0, v);
    }

    @Test
    void anEvenDeckLooksAsBefore() {
        SkyRing r = ring(field((x, z) -> 1, (x, z) -> 1, (x, z) -> 12));
        float storm = SkyTint.storm(12, 1), grey = SkyTint.overcast(1, storm);
        for (double a = 0; a < 6.3; a += 0.1) {
            assertEquals(grey, r.toward(Math.cos(a), Math.sin(a), 0), 0.01);
            assertEquals(storm, r.toward(Math.cos(a), Math.sin(a), 1), 0.02);
        }
    }

    @Test
    void darkTowardTheStormWithoutSteps() {
        SkyRing r = ring(field((x, z) -> x > 500 ? 1 : 0.1, (x, z) -> x > 500 ? 1.5 : 0, (x, z) -> x > 500 ? 13 : 2));
        assertTrue(r.toward(1, 0, 1) > 0.9, "east");
        assertEquals(0, r.toward(-1, 0, 0), 1e-6, "west");
        float last = r.toward(1, 0, 0);
        for (double a = 0; a < 6.3; a += 0.01) {
            float now = r.toward(Math.cos(a), Math.sin(a), 0);
            assertTrue(Math.abs(now - last) < 0.05);
            last = now;
        }
    }

    @Test
    void rainbowOnlyWithALowSun() {
        assertEquals(0, Rainbow.strength(1), "noon");
        assertEquals(0, Rainbow.strength(Math.sin(Math.toRadians(43))), "the bow is under the horizon");
        assertEquals(0, Rainbow.strength(-0.1), "night");
        assertEquals(1, Rainbow.strength(Math.sin(Math.toRadians(20))), 1e-6);
        assertTrue(Rainbow.VIOLET < Rainbow.RED && Rainbow.RED < Rainbow.RED_2 && Rainbow.RED_2 < Rainbow.VIOLET_2, "red outside, in the second bow inside");
    }
}
