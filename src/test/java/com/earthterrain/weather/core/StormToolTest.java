package com.earthterrain.weather.core;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** /tc weather storm brings a gale and rain to the player soon (G2.1.22). */
class StormToolTest {
    @Test
    void stormArrives() {
        StringBuilder log = new StringBuilder();
        int good = 0;
        for (int seed = 1; seed <= 3; seed++) {
            WeatherWorld w = new WeatherWorld(AtmosphereGridTest.COAST, 0, 0, seed, 30);
            for (int i = 0; i < 100; i++) w.step(w.active.day + 2 / Season.DAY_SECONDS);
            w.addStorm(-1500, 0);
            double wind = 0, rain = 0, instab = 0; int warn = 0, gale = 0, firstGale = -1;
            for (int s = 0; s < 450; s++) { // 15 minutes
                w.step(w.active.day + 2 / Season.DAY_SECONDS);
                Instruments.Reading r = Instruments.Reading.of(w.active, -1500, 70, 0);
                wind = Math.max(wind, r.windMs()); rain = Math.max(rain, r.precip());
                if (r.windMs() >= 15) { gale++; if (firstGale < 0) firstGale = s * 2; }
                instab = Math.max(instab, r.instability());
                if (Instruments.siren(r) > 0) warn++;
            }
            log.append(String.format("seed %d: wind %.1f m/s, rain %.2f, gale %d s from %d s, siren %d s, instability %.1f%n", seed, wind, rain, gale * 2, firstGale, warn * 2, instab));
            // G2.1.26: the gale comes within ~4 minutes; G2.1.27: a thunderstorm tower (instability over 4) stands at the player.
            if (wind >= 15 && gale > 60 && firstGale < 240 && rain > 0.1 && warn > 0 && instab > 4) good++;
        }
        System.out.println(log);
        assertTrue(good == 3, log.toString());
    }
}
