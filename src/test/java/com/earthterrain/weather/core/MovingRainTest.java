package com.earthterrain.weather.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import org.junit.jupiter.api.Test;

/** Rain moves about from week to week instead of falling on the same places all year (G2.1.30). */
class MovingRainTest {
    private static final double STEP = 30 / Season.DAY_SECONDS;

    /** Warm, wet hills (300 blocks, a ridge every 5 km) in a steady wind from the west. */
    static final ClimateSource WINDWARD = (x, z, o) -> {
        o.water = false; o.height = (float) (200 + 150 * Math.sin(x / 800.0)); o.tempC = 28; o.rain = 1.1f; o.sun = 0.7f;
        o.windU = 0.7f; o.windV = 0; o.forest = 0.3f;
    };

    /** The steady wind up a slope is in the climate already: it alone must not keep a cell wet for weeks. */
    @Test
    void aWindwardSlopeHasDryDays() {
        WeatherWorld w = new WeatherWorld(WINDWARD, 0, 0, 5, 30);
        AtmosphereGrid g = w.active;
        int c = g.n * g.n, looks = 0;
        int[] wet = new int[c];
        while (g.day < 60) {
            w.step(g.day + STEP);
            if (g.day < 34) continue;
            looks++;
            for (int k = 0; k < c; k++) if (g.precip[k] > 0.02) wet[k]++;
        }
        double most = Arrays.stream(wet).max().orElse(0) / (double) looks, mean = Arrays.stream(wet).average().orElse(0) / looks;
        System.out.printf("MOVING RAIN wettest cell %.2f, mean %.2f%n", most, mean);
        assertTrue(most < 0.75, "the wettest cell is wet " + most + " of the time");
        assertTrue(mean > 0.05, "but it does rain: " + mean);
    }

    /** A dry coastless plain or open sea of one climate, in a steady wind. */
    private static ClimateSource flat(boolean sea, double temp, double rain) {
        return (x, z, o) -> {
            o.water = sea; o.height = sea ? -60 : 60; o.tempC = (float) temp; o.rain = (float) rain; o.sun = 0.7f;
            o.windU = 0.5f; o.windV = 0; o.forest = 0;
        };
    }

    /** Mean precipitation over 60 days, both grids under the same lows and troughs whatever the climate. */
    private static double rain(ClimateSource src) {
        WeatherWorld w = new WeatherWorld(src, 0, 0, 5, 30);
        AtmosphereGrid g = w.background;
        double sum = 0;
        int looks = 0;
        while (g.day < 94) {
            w.step(g.day + STEP);
            if (g.day < 34) continue;
            looks++;
            for (float p : g.precip) sum += p;
        }
        return sum / looks / (g.n * g.n);
    }

    /** Rain follows the climate's rain, not the water that warm air holds: cold sea got a fifth of what warm sea of the same climate did (G2.1.31). */
    @Test
    void coldSeaGetsItsShareAndDryLandLittle() {
        double cold = rain(flat(true, 6, 0.4)), warm = rain(flat(true, 28, 0.4)), dry = rain(flat(false, 28, 0.1)), wet = rain(flat(false, 28, 0.6));
        System.out.printf("RAIN BY CLIMATE cold sea %.4f, warm sea %.4f, hot dry land %.4f, hot wet land %.4f%n", cold, warm, dry, wet);
        assertTrue(cold > 0.4 * warm, "cold sea " + cold + ", warm sea " + warm);
        assertTrue(dry < 0.4 * wet, "hot dry land " + dry + ", wet " + wet);
    }

    /** Where the usual wind comes down a slope its warmth is in the climate already: the lee side stays near its climate (G2.1.31). */
    @Test
    void theLeeOfTheUsualWindIsNotWarmedTwice() {
        WeatherWorld w = new WeatherWorld(WINDWARD, 0, 0, 5, 30);
        AtmosphereGrid g = w.active;
        double off = 0;
        int looks = 0;
        while (g.day < 45) {
            w.step(g.day + STEP);
            if (g.day < 32) continue;
            for (int k = 0; k < g.n * g.n; k++) if (g.gradX[k] < -0.1) { off += g.t[k] - g.climateTempAt(k); looks++; }
        }
        assertTrue(looks > 0 && Math.abs(off / looks) < 1.5, "lee slopes " + off / looks + " above their climate");
    }

    /** Lows form upwind of the grid too and cross all of it: before, its upwind side never saw one. */
    @Test
    void lowsReachEveryPartOfTheGrid() {
        double[] seen = new double[16];
        for (long seed = 1; seed <= 3; seed++) {
            AtmosphereGrid g = new AtmosphereGrid(AtmosphereGridTest.COAST, WeatherSettings.BACKGROUND, 0, 0, seed, 0);
            for (int i = 0; g.day < 96; i++) {
                g.step(g.day + STEP);
                if (i % 10 != 0) continue;
                for (int q = 0; q < 16; q++) {
                    double x = g.originX + (q % 4 + 0.5) * 8 * g.cs, z = g.originZ + (q / 4 + 0.5) * 8 * g.cs;
                    for (AtmosphereGrid.Low l : g.lows) seen[q] += l.depth * Math.exp(-((x - l.x) * (x - l.x) + (z - l.z) * (z - l.z)) / (0.36 * l.radius * l.radius));
                }
            }
        }
        double least = Arrays.stream(seen).min().orElse(0), mean = Arrays.stream(seen).average().orElse(1);
        assertTrue(least > 0.25 * mean, "least " + least / mean + " of the mean: " + Arrays.toString(seen));
    }

    /** Both sizes of grid see the same troughs, whatever their own chance; over a season every place gets its share. */
    @Test
    void troughsAgreeAndWander() {
        AtmosphereGrid a = new AtmosphereGrid(WINDWARD, WeatherSettings.DEFAULT, 0, 0, 1, 10), b = new AtmosphereGrid(WINDWARD, WeatherSettings.BACKGROUND, 5000, 0, 2, 10);
        double[] sum = new double[a.n * a.n];
        int looks = 0;
        for (double day = 10.1; day < 58; day += 0.1) {
            a.step(day);
            looks++;
            for (int k = 0; k < sum.length; k++) sum[k] += a.trough[k];
            if (looks > 5) continue;
            b.step(day);
            for (int j = 4; j < 28; j += 4) for (int i = 4; i < 28; i += 4) { // the mean of four small cells against the middle of the large one
                double x = Math.floorDiv(a.originX + i * a.cs, b.cs) * b.cs + b.cs / 2.0, z = Math.floorDiv(a.originZ + j * a.cs, b.cs) * b.cs + b.cs / 2.0;
                assertEquals(b.trough[b.cellAt(x, z)], a.sampleAt(a.trough, x, z), 0.2, "at " + x + "," + z + " day " + day);
            }
        }
        double least = Arrays.stream(sum).min().orElse(0) / looks, most = Arrays.stream(sum).max().orElse(0) / looks;
        assertTrue(least > 0.05 && most < 0.5, "share of a trough per place " + least + " to " + most);
    }
}
