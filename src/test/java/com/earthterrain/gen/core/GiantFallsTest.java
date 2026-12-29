package com.earthterrain.gen.core;

import static org.junit.jupiter.api.Assertions.*;

import com.earthterrain.gen.core.ContinentalPlan.Segment;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Giant falls on the plan rivers (G1.9.15.2.5): rare, on hard rock, and only their own gorge changes the river. */
class GiantFallsTest {
    @AfterEach
    void on() { GiantFalls.ENABLED = true; }

    private static ContinentalPlan plan(long seed, int tx, int tz, boolean falls) {
        GiantFalls.ENABLED = falls;
        return new WorldNoise(seed, GenSettings.DEFAULT).plan(tx, tz);
    }

    @Test
    void rareTallAndAwayFromBorders() {
        int found = 0;
        for (long seed : new long[]{42, 777, 8675309}) {
            ContinentalPlan p = plan(seed, 0, 0, true);
            List<GiantFalls.Face> faces = ContinentalPlan.faces(p.segments);
            assertTrue(faces.size() <= GiantFalls.MOST, "at most a few per 100 x 100 km");
            found += faces.size();
            for (GiantFalls.Face f : faces) {
                assertTrue(f.drop() >= GiantFalls.LEAST - 3 && f.drop() <= GiantFalls.HIGHEST + 6, "drop " + f.drop());
                int rs = GenSettings.DEFAULT.regionSize();
                for (double v : new double[]{f.x(), f.z()}) {
                    double in = v - Math.floor(v / rs) * rs;
                    assertTrue(Math.min(in, rs - in) >= GiantFalls.BORDER, "in the blend between two regions: " + f);
                }
            }
        }
        assertTrue(found >= 2, "giant falls are gone: " + found);
    }

    @Test
    void levelsJoinAndNothingElseChanges() {
        ContinentalPlan with = plan(42, 0, 0, true), without = plan(42, 0, 0, false);
        assertEquals(without.segments.size(), with.segments.size());
        int lowered = 0;
        for (int e = 0; e < with.segments.size(); e++) {
            Segment a = with.segments.get(e), b = without.segments.get(e);
            assertArrayEquals(b.path(), a.path());
            for (int k = 0; k <= ContinentalPlan.CARVE_PIECES; k++) {
                if (a.gorge()[k]) {
                    lowered++;
                    assertTrue(a.waterLevel()[k] <= b.waterLevel()[k], "a gorge is worn down, never raised");
                } else assertEquals(b.waterLevel()[k], a.waterLevel()[k], "water outside the gorges stays");
                if (k > 0) assertTrue(a.levelBefore(k - 1) <= a.waterLevel()[k - 1] + 1e-9, "water runs uphill in segment " + e);
            }
            if (a.next() >= 0) assertEquals(with.segments.get(a.next()).waterLevel()[0], a.waterLevel()[ContinentalPlan.CARVE_PIECES], 1e-9, "rivers meet at one level");
            if (a.fall() != null) {
                assertEquals(a.fall().top(), a.waterLevelAt(GiantFalls.AT * ContinentalPlan.CARVE_STEP - 1e-9), 0.1, "level water up to the lip");
                assertEquals(a.fall().foot(), a.waterLevelAt(GiantFalls.AT * ContinentalPlan.CARVE_STEP), 1e-9);
            }
        }
        assertTrue(lowered > 20, "gorges: " + lowered);
    }

    /** The way up lies to the right of the flow for way 1; the face runs out downstream on both sides. */
    @Test
    void faceIsAHorseshoe() {
        GiantFalls.Face f = new GiantFalls.Face(0, 0, 1, 0, 100, 40, 40, 1);
        assertTrue(f.beyond(5, 0) > 0 && f.beyond(-5, 0) < 0);
        assertTrue(f.across(0, 30) > 0 && f.across(0, -30) < 0);
        for (int b = 80; b <= 200; b += 5) for (int side = -1; side <= 1; side += 2) assertTrue(f.beyond(-20, side * b) < 0 && f.beyond(200, side * b) > 0, "the face is not on its line at " + side * b);
    }
}
