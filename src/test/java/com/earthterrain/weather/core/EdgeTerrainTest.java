package com.earthterrain.weather.core;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** Edge cells see the same slope and valley as when they are inside the grid (G2.1.17). */
class EdgeTerrainTest {
    /** A ridge running north-south along x = -4096 + 128 (the west edge column of a grid centred at 0,0). */
    static final ClimateSource RIDGE = (x, z, o) -> {
        o.tempC = 15; o.rain = 0.6f; o.sun = 0.6f;
        o.height = (float) (300 - Math.abs(x - (-4096 + 128)) * 0.2);
        o.water = false;
    };

    @Test
    void edgeSlopeMatchesTheInteriorOne() {
        AtmosphereGrid edge = new AtmosphereGrid(RIDGE, WeatherSettings.DEFAULT, 0, 0, 1, 30);
        AtmosphereGrid inside = new AtmosphereGrid(RIDGE, WeatherSettings.DEFAULT, -4096, 0, 1, 30);
        int ke = edge.cellAt(-4096 + 128, 1536), ki = inside.cellAt(-4096 + 128, 1536);
        assertEquals(0, ke % edge.n, "the spot is in the edge column");
        assertEquals(inside.gradX[ki], edge.gradX[ke], 1e-6, "on the ridge crest the slope is flat, not the one-sided uphill side");
        assertEquals(inside.valley[ki], edge.valley[ke], 1e-3);
    }
}
