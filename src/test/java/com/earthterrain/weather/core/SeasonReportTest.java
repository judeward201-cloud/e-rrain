package com.earthterrain.weather.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The seasons show in the weather (G2.2.1): heat in mid-summer, cold in mid-winter, onshore summers, offshore winters. */
class SeasonReportTest {
    @Test
    void seasonsFollowTheirNames() {
        SeasonReport.Row[] r = SeasonReport.run(AtmosphereGridTest.COAST, null, 0, 0, 5, 2, 96);
        SeasonReport.Row spring = r[0], summer = r[1], autumn = r[2], winter = r[3];
        assertEquals("summer", summer.season());
        assertTrue(summer.landT() > spring.landT() + 3, "summer " + summer.landT() + " spring " + spring.landT());
        assertTrue(winter.landT() < autumn.landT() - 3, "winter " + winter.landT() + " autumn " + autumn.landT());
        assertEquals(spring.landT(), autumn.landT(), 2);
        assertTrue(autumn.seaT() > spring.seaT() + 1, "the sea lags the land: autumn " + autumn.seaT() + " spring " + spring.seaT());
        assertTrue(summer.onshore() > winter.onshore() + 0.3, "monsoon: summer " + summer.onshore() + " winter " + winter.onshore());
    }

    @Test
    void yearLengthScalesTheSeasons() {
        assertEquals(Season.factor(36, 96), Season.factor(18, 48), 1e-9);
        assertEquals(48, WeatherSettings.DEFAULT.withYearDays(48).withCells(1, 1).yearDays());
    }
}
