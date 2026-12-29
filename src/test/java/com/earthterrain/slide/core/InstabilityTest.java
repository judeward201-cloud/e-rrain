package com.earthterrain.slide.core;

import static org.junit.jupiter.api.Assertions.*;

import com.earthterrain.gen.core.RegionMaps;
import org.junit.jupiter.api.Test;

/** G4.3.1: steep soft wet slopes score high, flat or hard ones low, and the maps stay as they are. */
class InstabilityTest {
    /** Mean risk of the soil on an even slope (beds of rock depend on the place, not on what is tested). */
    private static double risk(double slope, double hardness, double rain) {
        RegionMaps m = new Flat(hardness, rain, (x, z) -> 3000 + x * slope).region(0, 0);
        Instability in = new Instability(m, Flat.WN);
        double sum = 0;
        int count = 0;
        for (int j = 8; j < m.n - 8; j++) for (int i = 8; i < m.n - 8; i++) {
            Slope s = in.at(j * m.n + i);
            if (s.kind() == Slope.Kind.BEDS) continue;
            sum += s.risk();
            count++;
        }
        return sum / count;
    }

    /** Share of an even slope that is unstable. */
    private static double unstable(double slope, double hardness, double rain) {
        RegionMaps m = new Flat(hardness, rain, (x, z) -> 3000 + x * slope).region(0, 0);
        Instability in = new Instability(m, Flat.WN);
        int count = 0;
        for (int c = 0; c < m.height.length; c++) if (in.at(c).kind() != Slope.Kind.BEDS && in.at(c).risk() >= Instability.UNSTABLE) count++;
        return count / (double) m.height.length;
    }

    @Test
    void steepSoftWetGroundIsWorst() {
        double worst = risk(0.6, 0.5, 0.9);
        assertTrue(worst > 0.1, "steep, soft, wet: " + worst);
        // Most of such a slope has stood through every storm; its weak spots are the danger.
        assertTrue(unstable(0.6, 0.5, 0.9) > 0.05, "weak spots: " + unstable(0.6, 0.5, 0.9));
        assertEquals(0, unstable(0.15, 0.5, 0.9), "weak spots on gentle ground");
        assertTrue(risk(0.05, 0.5, 0.9) == 0, "flat");
        assertTrue(risk(0.15, 0.5, 0.9) < 0.3 * worst, "gentle: " + risk(0.15, 0.5, 0.9));
        assertTrue(risk(0.6, 1.5, 0.9) < 0.6 * worst, "hard: " + risk(0.6, 1.5, 0.9));
        assertTrue(risk(0.6, 0.5, 0.15) < 0.8 * worst, "dry: " + risk(0.6, 0.5, 0.15));
        assertTrue(risk(2.5, 1.5, 0.9) < 0.1, "a cliff of hard rock has no soil left: " + risk(2.5, 1.5, 0.9));
    }

    @Test
    void nothingSlidesInUsualWeatherAndMapsAreOnlyRead() {
        RegionMaps m = new Flat(0.5, 0.9, (x, z) -> 900 + 260 * Math.sin(x / 400) * Math.cos(z / 500)).region(0, 0);
        float[] h = m.height.clone(), rock = m.rock.clone(), rain = m.rain.clone();
        Instability in = new Instability(m, Flat.WN);
        for (int c = 0; c < h.length; c++) {
            Slope s = in.at(c);
            assertFalse(s.fails(s.usual(), 0));
            assertTrue(s.stability() > 0.1);
            assertTrue(s.risk() >= 0 && s.risk() <= 1);
        }
        assertArrayEquals(h, m.height);
        assertArrayEquals(rock, m.rock);
        assertArrayEquals(rain, m.rain);
    }

    @Test
    void bedsSlideWhereTheyDipWithTheSlope() {
        // The same ground sloping one way and the other: beds that dip along with one of them can not dip along with the other.
        RegionMaps a = new Flat(0.5, 0.9, (x, z) -> 3000 + 0.9 * x).region(0, 0), b = new Flat(0.5, 0.9, (x, z) -> 3000 + 0.9 * x).region(3, 0);
        int beds = 0, all = 0;
        for (RegionMaps m : new RegionMaps[] {a, b}) {
            Instability in = new Instability(m, Flat.WN);
            for (int c = 0; c < m.height.length; c++) {
                Slope s = in.at(c);
                all++;
                if (s.kind() != Slope.Kind.BEDS) continue;
                beds++;
                assertTrue(s.slope() < 0.9 && s.downX() < -0.9);
            }
        }
        assertTrue(beds > 0 && beds < 0.5 * all, beds + " of " + all);
    }

    @Test
    void moreWaterAndStrongerQuakesNeverHelp() {
        Slope s = new Slope(Slope.Kind.SOIL, 4, 0.6, 0.6, 0.5, 0.4, 2, 40, 1, 0);
        double last = 99;
        for (double w = 0; w <= 1; w += 0.1) { assertTrue(s.safety(w, 0) < last); last = s.safety(w, 0); }
        last = 99;
        for (double k = 0; k <= 1; k += 0.1) { assertTrue(s.safety(0.4, k) < last); last = s.safety(0.4, k); }
        double mm = s.rainToFail();
        assertFalse(s.fails(s.usual() + mm - 1, 0));
        assertTrue(s.fails(s.usual() + mm + 1, 0));
        double push = s.pushToFail();
        assertFalse(s.fails(s.usual(), push * 0.99));
        assertTrue(s.fails(s.usual(), push * 1.01));
    }
}
