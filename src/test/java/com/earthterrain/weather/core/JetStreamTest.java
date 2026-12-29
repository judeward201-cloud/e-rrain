package com.earthterrain.weather.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.earthterrain.gen.core.GenSettings;
import com.earthterrain.gen.core.WorldNoise;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** The jet stream field (spec "Jet stream"). */
class JetStreamTest {
    private static final double YEAR = 96, SPRING = 12, SUMMER = 36, WINTER = 84;
    private final double amp = JetStream.MEANDER_AMPLITUDE;

    @AfterEach
    void restore() {
        JetStream.MEANDER_AMPLITUDE = amp;
    }

    /** Warm to the east (+x), flat ground, optional cold blob (a range) at (bx, bz). */
    private static JetStream.Fields field(double blobHeight, double bx, double bz) {
        return new JetStream.Fields() {
            public double sun(double x, double z) { return JetStream.THRESHOLD + x * 2e-5; }
            public double height(double x, double z) {
                double d2 = (x - bx) * (x - bx) + (z - bz) * (z - bz);
                return blobHeight * Math.exp(-d2 / (2 * 6000.0 * 6000.0));
            }
        };
    }

    /** x of the fastest wind along the line z, searched in [-30000, 30000]. */
    private static double coreX(JetStream j, double z, double day) {
        double best = -1, bx = 0;
        for (double x = -30000; x <= 30000; x += 250) {
            double s = j.sample(x, z, day, YEAR).speed;
            if (s > best) { best = s; bx = x; }
        }
        return bx;
    }

    @Test
    void sameAnswerWhateverWasSampledBefore() {
        WorldNoise wn = new WorldNoise(1234, GenSettings.DEFAULT);
        JetStream a = JetStream.of(wn, GenSettings.DEFAULT), b = JetStream.of(wn, GenSettings.DEFAULT);
        for (int x = -50000; x <= 50000; x += 7000) a.sample(x, 40000, 10, YEAR);
        JetStream.Sample sa = a.sample(12345, -6789, 30.5, YEAR), sb = b.sample(12345, -6789, 30.5, YEAR);
        assertEquals(sa.u, sb.u, 0);
        assertEquals(sa.v, sb.v, 0);
        assertEquals(sa.distance, sb.distance, 0);
    }

    @Test
    void blowsAlongIsothermsColdOnTheSpinSide() {
        JetStream.MEANDER_AMPLITUDE = 0;
        JetStream right = new JetStream(field(0, 0, 0), 0.65, 1, 1), left = new JetStream(field(0, 0, 0), 0.65, -1, 1);
        JetStream.Sample r = right.sample(0, 0, SPRING, YEAR), l = left.sample(0, 0, SPRING, YEAR);
        // Warm is east: along the isotherms is north/south. Spin +1 (right): cold (west) on the left -> north (-z).
        assertTrue(r.speed > 0.9 * JetStream.CORE_SPEED * JetStream.strength(SPRING, YEAR), "core speed " + r.speed);
        assertEquals(0, r.u, 1e-6);
        assertTrue(r.v < 0, "spin +1 blows north, v=" + r.v);
        assertTrue(l.v > 0, "spin -1 blows south, v=" + l.v);
        // Falls off across the core.
        assertTrue(right.sample(8000, 0, SPRING, YEAR).speed < 0.1 * r.speed);
    }

    @Test
    void movesTowardWarmGroundAndStrengthensInWinter() {
        JetStream.MEANDER_AMPLITUDE = 0;
        JetStream j = new JetStream(field(0, 0, 0), 0.65, 1, 1);
        double w = coreX(j, 0, WINTER), s = coreX(j, 0, SUMMER);
        assertTrue(w > s + 10000, "winter core " + w + " east (warm) of summer core " + s);
        double ws = j.sample(w, 0, WINTER, YEAR).speed, ss = j.sample(s, 0, SUMMER, YEAR).speed;
        assertEquals(JetStream.SUMMER_STRENGTH, ss / ws, 0.05);
    }

    @Test
    void rangeBendsItTowardWarmGround() {
        JetStream.MEANDER_AMPLITUDE = 0;
        JetStream j = new JetStream(field(600, 6000, 0), 0.65, 1, 1);
        double near = coreX(j, 0, SPRING), far = coreX(j, 60000, SPRING);
        assertTrue(Math.abs(far) < 1000, "far from the range the core is at x=0: " + far);
        assertTrue(near > far + 3000, "the range pushes the core toward warm ground: " + near);
    }

    @Test
    void meandersDriftWithTheDays() {
        JetStream j = new JetStream(field(0, 0, 0), 0.65, 1, 7);
        double moved = 0;
        for (int z = 0; z < 40000; z += 5000) moved += Math.abs(coreX(j, z, SPRING) - coreX(j, z, SPRING + 3));
        assertTrue(moved > 2000, "the core moves over three days: " + moved);
        double maxOff = 0;
        for (int z = 0; z < 40000; z += 5000) maxOff = Math.max(maxOff, Math.abs(coreX(j, z, SPRING)));
        assertTrue(maxOff <= JetStream.MEANDER_AMPLITUDE * 1.2 + 500, "meanders stay within the amplitude: " + maxOff);
    }

    @Test
    void troughSitsDownwindOfTheRange() {
        JetStream.MEANDER_AMPLITUDE = 0;
        // Spin +1 blows north (-z): the lee of a range at z=0 is z<0.
        JetStream j = new JetStream(field(600, 6000, 0), 0.65, 1, 1);
        double lee = coreX(j, -3000, SPRING), windward = coreX(j, 3000, SPRING);
        assertTrue(lee > windward + 200, "trough downwind: lee " + lee + " vs windward " + windward);
        JetStream k = new JetStream(field(600, 6000, 0), 0.65, -1, 1);
        assertTrue(coreX(k, 3000, SPRING) > coreX(k, -3000, SPRING) + 200, "mirrored for spin -1");
    }

    @Test
    void speedIsContinuousLateInTheYear() {
        WorldNoise wn = new WorldNoise(42, GenSettings.DEFAULT);
        JetStream j = JetStream.of(wn, GenSettings.DEFAULT);
        double worst = 0;
        for (double day : new double[] {72, 85}) {
            for (int x = -30000; x <= 30000; x += 3000) {
                for (int z = -30000; z <= 30000; z += 3000) {
                    JetStream.Sample a = j.sample(x, z, day, YEAR), b = j.sample(x + 64, z, day, YEAR);
                    worst = Math.max(worst, Math.abs(a.speed - b.speed));
                    worst = Math.max(worst, Math.abs(a.u - b.u));
                    worst = Math.max(worst, Math.abs(a.v - b.v));
                }
            }
        }
        assertTrue(worst < 0.5, "neighbours 64 blocks apart differ by " + worst);
    }

    @Test
    void jetMapShowsTheCoreWhiteAndCalmAirAsGround() {
        assertEquals(0xffffff, WeatherMapExport.jetColor(false, JetStream.CORE_SPEED, 10, 100));
        assertEquals(0x3d6b35, WeatherMapExport.jetColor(false, 0, 1e9, 100));
        assertEquals(0x1c3a6e, WeatherMapExport.jetColor(true, 0, 1e9, 100));
    }

    @Test
    void gridReportsTheJetOnceGiven() {
        AtmosphereGrid g = new WeatherWorld((x, z, o) -> { o.tempC = 10; o.sun = 0.6f; o.height = 50; }, 0, 0, 1, SPRING).active;
        assertEquals(null, g.jetAt(0, 0));
        g.jet = new JetStream(field(0, 0, 0), 0.65, 1, 1);
        assertTrue(g.jetAt(0, 0).speed > 0);
    }

    @Test
    void jetAddsToTheUpperWindAndShear() {
        JetStream.MEANDER_AMPLITUDE = 0;
        AtmosphereGrid with = new AtmosphereGrid(AtmosphereGridTest.LIGHT_WIND, WeatherSettings.DEFAULT, 0, 0, 1, SPRING);
        AtmosphereGrid without = new AtmosphereGrid(AtmosphereGridTest.LIGHT_WIND, WeatherSettings.DEFAULT, 0, 0, 1, SPRING);
        with.jet = new JetStream(field(0, 0, 0), 0.65, 1, 1);
        for (int s = 1; s <= 60; s++) { with.step(SPRING + s * 10 / Season.DAY_SECONDS); without.step(SPRING + s * 10 / Season.DAY_SECONDS); }
        int k = with.cellAt(100, 0), far = with.cellAt(-3900, 0);
        JetStream.Sample j = with.jetAt(128, 128);
        assertTrue(j.speed > 1, "a jet over the centre: " + j.speed);
        // Jet blows north (-z) here: the upper wind turns that way, the surface does not.
        assertTrue(with.vUp[k] < without.vUp[k] - 0.7 * j.speed, "vUp " + with.vUp[k] + " vs " + without.vUp[k]);
        assertTrue(with.shear[k] > without.shear[k] + 0.5, "shear " + with.shear[k] + " vs " + without.shear[k]);
        assertTrue(with.jetSpeedAt(far) < 0.15 * with.jetSpeedAt(k), "jet falls off 4 km away");
    }

    @Test
    void windBlendsIntoTheJetHighUp() {
        JetStream.MEANDER_AMPLITUDE = 0;
        AtmosphereGrid g = new AtmosphereGrid(AtmosphereGridTest.LIGHT_WIND, WeatherSettings.DEFAULT, 0, 0, 1, SPRING);
        g.jet = new JetStream(field(0, 0, 0), 0.65, 1, 1);
        for (int s = 1; s <= 60; s++) g.step(SPRING + s * 10 / Season.DAY_SECONDS);
        float[] low = g.windAt(100, 200, 0), mid = g.windAt(100, 1200, 0), high = g.windAt(100, 1500, 0), top = g.windAt(100, 3000, 0);
        assertEquals(g.sampleAt(g.u, 100, 0), low[0], 1e-6);
        assertEquals(g.sampleAt(g.vUp, 100, 0), high[1], 1e-6);
        assertEquals(high[1], top[1], 1e-6);
        assertTrue(Math.abs(mid[1] - (low[1] + high[1]) / 2) < 1e-3, "halfway at Y 1200");
        assertTrue(Math.hypot(high[0], high[1]) > Math.hypot(low[0], low[1]) + 1, "summits feel the jet");
        Instruments.Reading r = Instruments.Reading.of(g, 100, 1500, 0);
        assertEquals(high[1], r.windV(), 1e-6);
    }

    @Test
    void longJumpEndsWithTodaysJet() {
        AtmosphereGrid g = new AtmosphereGrid(AtmosphereGridTest.LIGHT_WIND, WeatherSettings.DEFAULT, 0, 0, 1, SPRING);
        g.jet = new JetStream(field(0, 0, 0), 0.65, 1, 1);
        g.step(SPRING + 0.01);
        g.step(SPRING + 48.3); // spring to autumn in one jump: the jet is resampled sparsely, then for the last hours
        int k = g.cellAt(128, 128);
        double want = g.jet.sample(128, 128, g.day, YEAR).speed;
        assertEquals(want, g.jetSpeedAt(k), 0.05 * JetStream.CORE_SPEED);
    }
}
