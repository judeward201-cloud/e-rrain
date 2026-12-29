package com.earthterrain.weather.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.earthterrain.weather.core.Instruments.Kind;
import com.earthterrain.weather.core.Instruments.Reading;
import org.junit.jupiter.api.Test;

class InstrumentsTest {
    static Reading calm() {
        return new Reading(15, 1013, 0, 0.2f, 0, 0, AtmosphereGrid.NONE, 0.2f, 0, 0, 0, 0);
    }

    @Test
    void scalesAreClampedAndMonotonic() {
        assertEquals(0, Instruments.barometer(new Reading(15, 950, 0, 0, 0, 0, (byte) 0, 0, 0, 0, 0, 0)));
        assertEquals(15, Instruments.barometer(new Reading(15, 1050, 0, 0, 0, 0, (byte) 0, 0, 0, 0, 0, 0)));
        assertEquals(9, Instruments.barometer(calm()));
        assertEquals(9, Instruments.thermometer(calm()));
        assertEquals(15, Instruments.anemometer(new Reading(15, 1013, 0, 4, 0, 0, (byte) 0, 0, 0, 0, 0, 0)));
    }

    @Test
    void rainGaugeIsZeroWhenDryAndAtLeastOneWhenWet() {
        assertEquals(0, Instruments.rainGauge(calm()));
        assertEquals(1, Instruments.rainGauge(new Reading(15, 1013, 0, 0, 0, 0.03f, AtmosphereGrid.RAIN, 1, 0, 0, 0, 0)));
    }

    @Test
    void sirenSoundsForStormsAndFallingPressureButNotCalm() {
        assertEquals(0, Instruments.siren(calm()));
        Reading storm = new Reading(25, 1000, -1, 0.5f, 0, 1.2f, AtmosphereGrid.RAIN, 1, 14, 0, 0, 1);
        assertEquals(15, Instruments.siren(storm));
        Reading falling = new Reading(15, 995, -6, 0.5f, 0, 0, AtmosphereGrid.NONE, 0.6f, 0, 0, 0, 1);
        assertEquals(15, Instruments.siren(falling));
        assertTrue(Instruments.outlook(falling).startsWith("WARNING"));
        Reading slowFall = new Reading(15, 1005, -2, 0.3f, 0, 0, AtmosphereGrid.NONE, 0.5f, 0, 0, 0, 0);
        assertTrue(Instruments.outlook(slowFall).contains("rain likely"));
    }

    @Test
    void windDirectionIsWhereItBlowsFrom() {
        // Air moving toward +X (east) comes from the west.
        Reading r = new Reading(15, 1013, 0, 1, 0, 0, (byte) 0, 0, 0, 0, 0, 0);
        assertEquals(270, r.windFromDeg(), 1e-6);
    }

    @Test
    void everyKindDescribes() {
        for (Kind k : Kind.values()) assertTrue(!Instruments.describe(k, calm()).isEmpty());
    }

    @Test
    void readingFromAGridAndTrendAppearsAfterThreeHours() {
        AtmosphereGrid g = new AtmosphereGrid(AtmosphereGridTest.COAST, WeatherSettings.DEFAULT, 0, 0, 1, 24);
        g.step(24.01);
        g.lows.add(new AtmosphereGrid.Low(0, 0, 20, 3000, false));
        g.step(24.2); // crosses a 3-hour boundary with the low now present
        Reading r = Reading.of(g, 0, 0);
        assertTrue(r.trend() < -5, "trend " + r.trend());
    }
}
