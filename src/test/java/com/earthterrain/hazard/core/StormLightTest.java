package com.earthterrain.hazard.core;

import static org.junit.jupiter.api.Assertions.*;

import com.earthterrain.weather.core.CloudField;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

class StormLightTest {
    private static CloudField field(double rain, double instab, int snow) {
        int c = CloudField.SIZE * CloudField.SIZE;
        byte[] ra = new byte[c], in = new byte[c], sn = new byte[c];
        Arrays.fill(ra, (byte) Math.round(rain / 2 * 255));
        Arrays.fill(in, (byte) Math.round(instab / 20 * 255));
        Arrays.fill(sn, (byte) snow);
        return new CloudField(0, 0, 0, 0, new byte[c], ra, in, new byte[c], sn);
    }

    /** An hour of the strongest storm everywhere, with real strikes at any moment and a server that corrects the time. */
    @Test
    void neverMoreThanThreeSwellsInASecond() {
        List<StormLight.Storm> storms = StormLight.storms(field(2, 20, 0));
        assertTrue(storms.size() > 80);
        StormLight light = new StormLight();
        Random random = new Random(5);
        ArrayDeque<Integer> starts = new ArrayDeque<>();
        ArrayDeque<Double> peaks = new ArrayDeque<>();
        long time = 1000;
        int all = 0;
        double before = 0, last = 0;
        for (int t = 0; t < 72_000; t++) {
            time += random.nextInt(200) == 0 ? random.nextInt(41) - 20 : 1;
            if (random.nextInt(40) == 0) light.strike(random.nextInt(4000), 0);
            if (light.tick(time, storms, 5000, 5000) != null) { starts.add(t); all++; }
            while (!starts.isEmpty() && starts.peek() <= t - 20) starts.poll();
            assertTrue(starts.size() <= 3, "tick " + t);
            // The same for what is seen: the light of all swells together.
            for (int part = 0; part < 4; part++) {
                double now = light.now(part / 4.0);
                double sum = light.running().stream().mapToDouble(s -> s.at(now)).sum();
                assertTrue(sum < 1.6 && Math.abs(sum - last) < 0.2, "no hard edge: " + last + " to " + sum);
                if (last > before && sum < last) peaks.add(t + part / 4.0);
                while (!peaks.isEmpty() && peaks.peek() <= t + part / 4.0 - 20) peaks.poll();
                assertTrue(peaks.size() <= 3, "peaks at tick " + t);
                if (sum != last) before = last;
                last = sum;
            }
        }
        assertTrue(all > 5_000, "the worst storm is busy: " + all);
    }

    @Test
    void risesAndFallsSoftly() {
        assertTrue(StormLight.RISE >= 2, "a tenth of a second");
        assertTrue(StormLight.FALL >= 6, "0.3 s");
        StormLight.Swell s = new StormLight.Swell(0, 0, 0, 0, 1, false, 0);
        assertEquals(0, s.at(0));
        assertEquals(1, s.at(StormLight.RISE), 1e-9);
        assertEquals(0, s.at(StormLight.RISE + StormLight.FALL));
    }

    @Test
    void nearByAtMostAQuarterBrighter() {
        // march.fsh turns light into brightness with 1 - exp(-1.9 x); a swell there is worth 4 x 1.25 at most.
        assertTrue(1 - Math.exp(-1.9 * 4 * 1.25 * StormLight.dim(0)) <= 0.25);
        assertEquals(1, StormLight.dim(2500), 1e-9);
    }

    @Test
    void onlyThunderstormsGlow() {
        assertTrue(StormLight.storms(field(2, 7.5, 0)).isEmpty(), "rain without thunder");
        assertTrue(StormLight.storms(field(0.3, 20, 0)).isEmpty(), "a dry sky");
        assertTrue(StormLight.storms(field(2, 20, 255)).isEmpty(), "snow");
        assertFalse(StormLight.storms(field(1, 9, 0)).isEmpty());
    }

    private static int seriesInAnHour(double power) {
        StormLight.Storm s = new StormLight.Storm(3, -2, 0, 0, power);
        int n = 0;
        for (long slot = 0; slot < 72_000 / StormLight.SLOT; slot++) {
            StormLight.Swell w = StormLight.swell(s, slot, 0);
            if (w != null && w.last()) n++;
        }
        return n;
    }

    @Test
    void howOftenFollowsTheStrikes() {
        int weak = seriesInAnHour(0), usual = seriesInAnHour(0.2), worst = seriesInAnHour(1);
        double windows = 72_000.0 / StormLight.SLOT / StormLight.WINDOW;
        assertEquals(windows * StormLight.chance(0), weak, 25);
        assertEquals(windows * StormLight.chance(0.2), usual, 30);
        assertEquals(windows * StormLight.chance(1), worst, 30);
        assertEquals(Strikes.rate(1) / Strikes.rate(0), StormLight.chance(1) / StormLight.chance(0), 1e-9, "as much more as it strikes");
    }

    @Test
    void neighboursSeeTheSame() {
        List<StormLight.Storm> storms = List.of(new StormLight.Storm(0, 0, 500, 500, 1));
        StormLight a = new StormLight(), b = new StormLight();
        for (int i = 0; i < 100; i++) b.tick(5000 + i, List.of(), 0, 0); // was here longer
        List<Long> as = new ArrayList<>(), bs = new ArrayList<>();
        for (long t = 7000; t < 9000; t++) {
            if (a.tick(t, storms, 0, 0) != null) as.add(t);
            if (b.tick(t, storms, 30, 0) != null) bs.add(t);
        }
        assertEquals(as, bs);
        assertFalse(as.isEmpty());
    }
}
