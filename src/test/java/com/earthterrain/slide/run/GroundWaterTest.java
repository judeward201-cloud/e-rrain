package com.earthterrain.slide.run;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.util.List;
import org.junit.jupiter.api.Test;

/** G4.3.4: the water in the ground follows the weather. */
class GroundWaterTest {
    private static List<GroundWater.Sample> weather(double rain, double snow, double temp) {
        return GroundWater.around(10, 10, 50).stream().map(p -> new GroundWater.Sample(p[0], p[1], rain, snow, temp)).toList();
    }

    private static double hours(GroundWater g, double from, int hours, double rain, double temp) {
        for (int h = 1; h <= hours; h++) g.advance(weather(rain, 0, temp), from + h / 24.0);
        return from + hours / 24.0;
    }

    @Test
    void longRainCountsAndDrainsAway() {
        GroundWater g = new GroundWater();
        double day = hours(g, 100, 24, 0, 10);
        assertEquals(0, g.extra(10, 10, false));
        day = hours(g, day, 6, 4, 10);
        double shower = g.extra(10, 10, false);
        day = hours(g, day, 48, 4, 10);
        double days = g.extra(10, 10, false);
        assertTrue(days > 100 && days > 3 * shower, shower + " after a shower, " + days + " after two days");
        assertTrue(g.extra(10, 10, true) < days, "an hour ago there was less");
        hours(g, day, 24 * 8, 0, 10);
        assertEquals(0, g.extra(10, 10, false));
    }

    @Test
    void theGroundGetsUsedToARainySeason() {
        GroundWater g = new GroundWater();
        double day = hours(g, 0, 24 * 4, 2, 10), first = g.extra(10, 10, false);
        hours(g, day, 24 * 30, 2, 10);
        assertTrue(g.extra(10, 10, false) < first / 3, first + " then " + g.extra(10, 10, false));
    }

    @Test
    void meltingSnowIsWaterButSnowThatVanishesInFrostIsNone() {
        GroundWater warm = new GroundWater(), cold = new GroundWater();
        for (int h = 0; h < 48; h++) {
            warm.advance(weather(0, 300 - 5 * h, 12), h / 24.0);
            cold.advance(weather(0, 300 - 5 * h, -3), h / 24.0);
        }
        assertTrue(warm.extra(10, 10, false) > 80, "only " + warm.extra(10, 10, false));
        assertEquals(0, cold.extra(10, 10, false));
    }

    @Test
    void afterAGapNobodyKnowsWhatWasBefore() {
        GroundWater g = new GroundWater();
        hours(g, 0, 5, 1, 10);
        g.advance(weather(1, 0, 10), 1);
        assertTrue(Double.isNaN(g.extra(10, 10, true)));
        assertFalse(Double.isNaN(g.extra(10, 10, false)));
        assertTrue(Double.isNaN(g.extra(50_000, 0, false)), "nothing is known there");
    }

    @Test
    void itIsSaved() throws Exception {
        GroundWater g = new GroundWater(), again = new GroundWater();
        double day = hours(g, 0, 60, 3, 10);
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        g.write(new DataOutputStream(b));
        again.read(new DataInputStream(new ByteArrayInputStream(b.toByteArray())));
        hours(g, day, 1, 3, 10);
        hours(again, day, 1, 3, 10);
        assertEquals(g.extra(10, 10, false), again.extra(10, 10, false));
        assertEquals(g.extra(10, 10, true), again.extra(10, 10, true));
    }
}
