package com.earthterrain.volcano.core;

import static org.junit.jupiter.api.Assertions.*;

import com.earthterrain.gen.core.GenSettings;
import com.earthterrain.gen.core.LostTop;
import com.earthterrain.gen.core.Volcanoes.Volcano;
import com.earthterrain.gen.core.WorldNoise;
import com.earthterrain.volcano.core.EruptionClock.Eruption;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class TopLossTest {
    private static final LostTop.Heights NOWHERE = (x, z) -> Double.NaN;

    /** The fresh mountain on level ground, with a hill behind its valley. */
    private static LostTop.Heights cone(Volcano v) {
        return (x, z) -> 63 + v.base() + Math.max(-20, v.profile(Math.hypot(x + 0.5 - v.x(), z + 0.5 - v.z())));
    }

    private static List<Volcano> high() {
        List<Volcano> all = new ArrayList<>();
        for (long seed : new long[]{777, 42, 1, 2, 3, 4}) for (Volcano v : EruptionClockTest.volcanoes(seed)) if (TopLoss.can(v)) all.add(v);
        return all;
    }

    @Test
    void aFewLoseItSoonOrLate() {
        int could = 0, soon = 0, ever = 0;
        for (long seed : new long[]{777, 42, 1, 2, 3, 4}) {
            WorldNoise wn = new WorldNoise(seed, GenSettings.DEFAULT);
            EruptionClock clock = new EruptionClock(wn, EruptionClock.ROUND_LO, EruptionClock.ROUND_HI, null);
            for (Volcano v : EruptionClockTest.volcanoes(seed)) {
                if (!TopLoss.can(v)) {
                    assertTrue(Double.isNaN(TopLoss.due(v, clock.eruption(v, 0))));
                    continue;
                }
                could++;
                double most = 0;
                int first = -1;
                for (int n = 0; n < 20; n++) {
                    Eruption e = clock.eruption(v, n);
                    if (n < 6) most = Math.max(most, PyroFlow.violence(v, e));
                    double due = TopLoss.due(v, e);
                    if (Double.isNaN(due)) continue;
                    if (first < 0) first = n;
                    assertTrue(due > e.start() && due < e.end(), "while it erupts");
                    double flow = PyroFlow.due(v, e, 0);
                    assertTrue(Double.isNaN(flow) || flow < due, "the flow first");
                }
                System.out.printf("TOP seed %d %.0f %.0f high %.0f: most %.3f, first %d%n", seed, v.x(), v.z(), v.height(), most, first);
                if (first >= 0) ever++;
                if (first >= 0 && first < 6) soon++;
            }
        }
        System.out.printf("TOP %d could, %d in six eruptions, %d in twenty%n", could, soon, ever);
        assertTrue(could >= 10, "could: " + could);
        assertTrue(soon > 0 && soon <= 0.45 * could, soon + " of " + could);
    }

    @Test
    void theBowlIsAQuarterDeepAndEndsAtTheMountain() {
        for (Volcano v : high()) {
            LostTop.Heights land = cone(v);
            LostTop t = LostTop.of(v, 5, land);
            assertEquals(t, LostTop.of(v, 5, land));
            double rim = land.at((int) (v.x() + v.crater()), (int) v.z());
            assertTrue(rim - t.floor() >= 0.2 * v.height() && rim - t.floor() < 0.5 * v.height(), "deep: " + (rim - t.floor()) + " of " + v.height());
            int cut = 0, last = Integer.MIN_VALUE, highest = 0;
            for (int d = -(int) (1.5 * v.radius()); d < 1.5 * v.radius(); d += 3) for (int w = -(int) (1.5 * v.radius()); w < 1.5 * v.radius(); w += 3) {
                int x = (int) (v.x() + d), z = (int) (v.z() + w), cap = t.cap(x, z);
                double ground = land.at(x, z), r = Math.hypot(d, w);
                if (cap != LostTop.NONE) assertTrue(t.touches(x, z, x, z));
                if (t.hummock(x, z) > 0) assertTrue(t.touches(x, z, x, z) && t.hummock(x, z) <= LostTop.HUMMOCK);
                if (ground > cap) {
                    cut++;
                    assertTrue(r < 0.6 * v.radius(), "cut " + r + " from the middle of " + v.radius());
                }
                if (r < v.crater()) highest = Math.max(highest, (int) Math.min(ground, cap));
                // A hill right behind the valley stays whole.
                if (r > 0.7 * v.radius() + 2) assertEquals(LostTop.NONE, cap);
            }
            assertTrue(cut > 0);
            assertTrue(highest < rim, "lower than before: " + highest + " " + rim);
        }
    }

    @Test
    void itOpensDownhill() {
        Volcano v = high().get(0);
        LostTop t = LostTop.of(v, 5, cone(v));
        int before = Integer.MAX_VALUE;
        // From the middle out through the opening no wall stands in the way.
        for (double u = 0; u < t.open(); u += 10) {
            int y = (int) Math.min(t.cap((int) (v.x() + u * t.ux()), (int) (v.z() + u * t.uz())), cone(v).at((int) (v.x() + u * t.ux()), (int) (v.z() + u * t.uz())));
            assertTrue(y <= t.floor() + 12, "at " + u + ": " + y + " over " + t.floor());
            before = y;
        }
        assertTrue(before < t.floor());
        assertNull(LostTop.of(v, 5, NOWHERE), "waits for land");
    }

    @Test
    void warnsForDaysAndNeverJumpsBack() {
        Volcano v = high().get(0);
        Eruption e = new EruptionClock(777).eruption(v, 1);
        assertEquals(Signs.NONE, TopLoss.signs(e, e.smoke() - TopLoss.SWELLS - 0.1, Signs.NONE));
        double before = 0;
        for (double day = e.smoke() - TopLoss.SWELLS; day < e.start(); day += 0.01) {
            Signs s = TopLoss.signs(e, day, Signs.of(e, day));
            assertTrue(s.rumble() >= before - 1e-9 && s.rumble() <= 1 && s.smoke() <= 1 && s.dark() <= 1);
            before = s.rumble();
        }
        assertTrue(before > 0.6);
    }

    @Test
    void theRestOfTheLavaIsWhatIsLeft() {
        Volcano v = high().get(0);
        Eruption e = new EruptionClock(777).eruption(v, 1);
        double day = (e.start() + e.end()) / 2;
        Eruption r = TopLoss.rest(e, day);
        assertEquals(e.lava(), e.out(day) + r.lava());
        assertEquals(day, r.start(), 1e-9);
        assertEquals(e.end(), r.end());
        assertEquals(Chamber.pressure(v, e), Chamber.pressure(v, r), 1e-9);
        assertNotEquals(e.seed(), r.seed());
    }
}
