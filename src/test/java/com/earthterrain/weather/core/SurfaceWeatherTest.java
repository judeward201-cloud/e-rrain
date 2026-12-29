package com.earthterrain.weather.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.earthterrain.weather.core.SurfaceWeather.Column;
import org.junit.jupiter.api.Test;

/** Snow and ice on the ground follow the simulated weather (G2.2.2). */
class SurfaceWeatherTest {
    @Test
    void iceNeedsRealCold() {
        assertTrue(SurfaceWeather.freezes(new Column(-4, 0, 0)));
        assertFalse(SurfaceWeather.freezes(new Column(-2, 0, 0)));
        assertFalse(SurfaceWeather.thaws(new Column(1, 0, 0), 0));
        assertTrue(SurfaceWeather.thaws(new Column(12, 0, 0), 0.9));
    }

    @Test
    void higherGroundIsColder() {
        AtmosphereGrid g = new AtmosphereGrid(AtmosphereGridTest.COAST, WeatherSettings.DEFAULT, 0, 0, 1, 24);
        SurfaceWeather.Snapshot s = new SurfaceWeather.Snapshot(g);
        double low = s.at(100, 0, 100).tempC(), high = s.at(100, 200, 100).tempC();
        assertEquals(6.5, low - high, 1e-6);
        assertNull(s.at(1e6, 0, 0));
    }

    /** What vanilla gives with rain and thunder at full strength: monsters' and phantoms' limit (5) is reached at noon. */
    @Test
    void aStormDarkensTheSkyAsInVanilla() {
        assertEquals(5, SurfaceWeather.stormDarken(0));
        assertEquals(5, SurfaceWeather.stormDarken(0.15));
        for (double t = 0; t < 1; t += 0.01) assertTrue(SurfaceWeather.stormDarken(t) >= 5);
    }
}
