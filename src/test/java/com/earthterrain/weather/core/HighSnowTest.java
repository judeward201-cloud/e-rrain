package com.earthterrain.weather.core;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Very high, cold ranges get frequent light snow (G2.1.28); before, their air dried out and snowed under 1% of the time. */
class HighSnowTest {
    static ClimateSource range(float height) {
        return (x, z, o) -> {
            o.water = false; o.height = 60 + (float) Math.max(0, 2500 - Math.abs(x)) * height / 2500; o.tempC = -25; o.rain = 0.2f; o.sun = 0.5f;
            o.windU = 0.8f; o.windV = 0; o.forest = 0;
        };
    }

    static double snowShare(ClimateSource src) {
        AtmosphereGrid g = new AtmosphereGrid(src, WeatherSettings.DEFAULT, 0, 0, 7, 60);
        int snow = 0, n = 0;
        for (int s = 0; s < 2700; s++) {
            g.step(g.day + 5 / Season.DAY_SECONDS);
            if (s < 300) continue; // then 20 days: troughs are days apart
            int k = g.cellAt(-700, 0); // windward slope, ~3/4 of the way up
            n++;
            if (g.precip[k] > 0.02 && g.ptype[k] == AtmosphereGrid.SNOW) snow++;
        }
        return (double) snow / n;
    }

    @Test
    void highRangesSnow() {
        double high = snowShare(range(700)), low = snowShare(range(0));
        System.out.printf("snow share: range %.3f, same air on low ground %.3f%n", high, low);
        assertTrue(high > 0.03 && high < 0.5, "high cold range: " + high);
        assertTrue(low < 0.03, "low ground unchanged: " + low);
    }
}
