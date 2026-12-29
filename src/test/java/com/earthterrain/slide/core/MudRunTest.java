package com.earthterrain.slide.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** G4.3.2: the ground of a slide runs downhill, comes to rest and keeps its volume. */
class MudRunTest {
    /** 2 x 2 cells of 4 blocks of soil round 0,0 on ground that falls to the east. */
    private static Slides.Slide slide(double wet) {
        List<Slides.Cell> cells = new ArrayList<>();
        for (int j = -1; j < 1; j++) for (int i = -1; i < 1; i++) cells.add(new Slides.Cell(i, j, new Slope(Slope.Kind.SOIL, 4, 0.6, 0.6, 0.5, 0.4, 2, 40, 1, 0)));
        return new Slides.Slide(cells, 32, Slides.Trigger.WATER, wet);
    }

    /** A hillside at 0.6 down to x = 150, then a flat valley. */
    private static int hillside(int x, int z) {
        return 100 + (int) Math.round(0.6 * Math.max(0, 150 - x));
    }

    private static double front(MudRun r) {
        int far = Integer.MIN_VALUE;
        for (int z = r.z0; z < r.z0 + r.n * r.cell; z += r.cell) for (int x = r.x0; x < r.x0 + r.n * r.cell; x += r.cell) if (r.depth(x, z) > 0.3) far = Math.max(far, x);
        return far;
    }

    private static void balanced(MudRun r) {
        assertEquals(0, r.drift(), "volume changed on the way");
        long sum = 0;
        for (int d : r.change()) sum += d;
        assertEquals(0, sum, "whole blocks do not add up");
    }

    @Test
    void volumeIsKeptAtEveryMoment() {
        for (int cell = 1; cell <= 2; cell++) {
            MudRun r = new MudRun(slide(0.9), MudRunTest::hillside, 512, cell);
            assertEquals(4 * 4 * 1024, r.broke(), 4 * 4 * 1024 * 0.02);
            for (int k = 0; !r.still(); k++) {
                r.step();
                if (k % 50 == 0) balanced(r);
            }
            balanced(r);
            assertFalse(r.atEdge());
        }
    }

    @Test
    void itLeavesAScarAndLiesInTheValley() {
        MudRun r = new MudRun(slide(0.9), MudRunTest::hillside, 512, 2).run();
        assertTrue(r.seconds() < MudRun.LONGEST, "never came to rest");
        assertTrue(front(r) > 160 && front(r) < 380, "front at " + front(r));
        int[] change = r.change();
        int scar = 0, valley = 0;
        for (int c = 0; c < change.length; c++) {
            int x = r.x0 + c % r.n * r.cell;
            if (x < 40 && change[c] < 0) scar -= change[c];
            if (x > 130 && change[c] > 0) valley += change[c];
        }
        assertTrue(scar * 4 > 0.6 * r.broke(), "scar " + scar * 4);
        assertTrue(valley * 4 > 0.4 * r.broke(), "valley " + valley * 4);
        assertTrue(r.fastest(60, 0) > 4 && r.fastest(60, 0) < MudRun.FASTEST, "speed " + r.fastest(60, 0));
        assertEquals(0, r.deepest(-150, 0), "nothing goes uphill");
    }

    @Test
    void wetMudRunsFurtherThanDryRubble() {
        double dry = front(new MudRun(slide(0.2), MudRunTest::hillside, 512, 2).run()), wet = front(new MudRun(slide(1), MudRunTest::hillside, 512, 2).run());
        assertTrue(wet > dry + 20, "wet " + wet + ", dry " + dry);
    }

    @Test
    void itFollowsAValleyAndStopsAtAWall() {
        // A valley running east with sides at 0.8, closed by a dam 30 blocks high at x = 220.
        MudRun.Land land = (x, z) -> x >= 220 && x < 226 ? 130 : 100 + (int) Math.round(0.3 * Math.max(0, 200 - x) + 0.8 * Math.max(0, Math.abs(z) - 30));
        MudRun r = new MudRun(slide(1), land, 512, 2).run();
        assertTrue(front(r) > 100 && front(r) < 222, "front " + front(r));
        for (int x = 60; x < 220; x += 4) assertTrue(r.deepest(x, 90) < 0.3 && r.deepest(x, -90) < 0.3, "ran over the valley side at " + x);
        balanced(r);
    }

    @Test
    void sameSlideSameRun() {
        assertArrayEquals(new MudRun(slide(0.8), MudRunTest::hillside, 384, 2).run().change(), new MudRun(slide(0.8), MudRunTest::hillside, 384, 2).run().change());
    }
}
