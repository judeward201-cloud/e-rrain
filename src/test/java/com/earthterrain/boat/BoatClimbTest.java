package com.earthterrain.boat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Which water a boat climbs to (G1.9.15.2.3). The boat floats on water whose top block is y 99: surface 99.89, hull bottom 99.52. */
class BoatClimbTest {
    private static final double Y = 99.523;

    /** Water from block {@code lo} to {@code hi}, the top one {@code h} high. */
    private static BoatClimb.Column water(int lo, int hi, double h, boolean falling) {
        return new BoatClimb.Column() {
            @Override public double height(int y) { return y < lo || y > hi ? 0 : y == hi ? h : 1; }
            @Override public boolean falling(int y) { return falling; }
        };
    }

    private static boolean climbs(BoatClimb.Column c) {
        return BoatClimb.climbs(BoatClimb.surface(c, 99), Y, false);
    }

    @Test
    void climbsOneBlockOfWater() {
        assertTrue(climbs(water(90, 100, 0.889, false)));
        assertTrue(climbs(water(100, 100, 0.889, false)), "one block deep above the step: its bed is beside the hull");
    }

    @Test
    void staysOnLevelWater() {
        assertFalse(climbs(water(90, 99, 0.889, false)));
    }

    @Test
    void neverOntoLandOrUpAFall() {
        assertFalse(climbs(water(90, 80, 0, false)), "land");
        assertFalse(climbs(water(90, 101, 0.889, false)), "two blocks");
        assertFalse(climbs(water(90, 110, 0.889, false)), "deep under water");
        assertFalse(climbs(water(90, 100, 0.889, true)), "falling water");
    }

    @Test
    void vanillaBuoyancyLiftsItSlowlyToTheSurface() {
        double y = Y, vy = 0, surface = 100.889, fastest = 0;
        int ticks = 0;
        for (; ticks < 200 && surface - y - BoatClimb.DRAUGHT > 0.05; ticks++) { // Boat.floatBoat
            vy = (vy - 0.04 + (BoatClimb.level(surface, y) - y) / 0.5625 * (0.04 / 0.65)) * 0.75;
            y += vy;
            fastest = Math.max(fastest, vy);
        }
        assertEquals(20, ticks, 10);
        assertTrue(fastest < 0.1, "fastest " + fastest);
    }
}
