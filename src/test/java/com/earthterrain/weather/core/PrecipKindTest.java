package com.earthterrain.weather.core;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** Rain vs snow on the client follows the simulation, not the biome (G2.3.2). */
class PrecipKindTest {
    @Test
    void followsTheSimulatedType() {
        assertEquals(PrecipKind.NONE, PrecipKind.at(AtmosphereGrid.NONE, 10, 0, 0));
        assertEquals(PrecipKind.RAIN, PrecipKind.at(AtmosphereGrid.RAIN, 25, 0, 0)); // a desert gets rain too
        assertEquals(PrecipKind.SNOW, PrecipKind.at(AtmosphereGrid.SNOW, -5, 0, 0));
        assertEquals(PrecipKind.RAIN, PrecipKind.at(AtmosphereGrid.FREEZING_RAIN, -0.5, 0, 0));
        assertEquals(PrecipKind.RAIN, PrecipKind.at(AtmosphereGrid.HAIL, 15, 0, 0));
    }

    @Test
    void snowsOnHighGroundWhenItRainsBelow() {
        assertEquals(PrecipKind.RAIN, PrecipKind.at(AtmosphereGrid.RAIN, 3, 0, 0));
        assertEquals(PrecipKind.SNOW, PrecipKind.at(AtmosphereGrid.RAIN, 3, 1000, 0)); // 32.5 °C colder 1,000 blocks up
        assertEquals(PrecipKind.RAIN, PrecipKind.at(AtmosphereGrid.SNOW, 1, -800, 0)); // melts far below
    }

    @Test
    void sleetMixes() {
        assertEquals(PrecipKind.RAIN, PrecipKind.at(AtmosphereGrid.SLEET, 0, 0, 2));
        assertEquals(PrecipKind.SNOW, PrecipKind.at(AtmosphereGrid.SLEET, 0, 0, 3));
    }
}
