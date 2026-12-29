package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Levees, backswamps and oxbow lakes beside big slow rivers (G1.7.1), without the bars in the rivers ({@link RiverBarsTest}). */
class FloodplainsTest {
    private static final RiverScan.Source SRC = new RiverScan.Source(42, null);
    private static final int N = 384;
    /** A backswamp behind a levee, a swamp at a wide bend with streams, a cut-off loop at a narrow valley, two loops, a region border (x 8192). */
    private static final int[][] AREAS = {{12900, 10600}, {15000, 3500}, {11150, 13450}, {2400, 10150}, {8000, 8850}};

    @org.junit.jupiter.api.BeforeAll
    static void noBars() { RiverBars.ENABLED = false; }

    @org.junit.jupiter.api.AfterAll
    static void bars() {
        RiverBars.ENABLED = true;
        java.util.Arrays.fill(ON, null);
        java.util.Arrays.fill(OFF, null);
    }

    /** Water tops (MIN_VALUE: dry), ground and marks of a square, worked out chunk by chunk. */
    private static final class Area {
        final int x0, z0;
        final int[] ground = new int[N * N], water = new int[N * N];
        final boolean[] river = new boolean[N * N], levee = new boolean[N * N], pond = new boolean[N * N];
        final boolean[] turf = new boolean[N * N]; // the turf over an outer bank lies on the ground here: a slit of one block is filled (Overhangs.apply)

        Area(int x0, int z0, boolean on, int chunk) {
            this.x0 = x0;
            this.z0 = z0;
            Floodplains.ENABLED = on;
            int m = N / chunk;
            IntStream.range(0, m * m).parallel().forEach(q -> {
                ColumnSampler cs = new ColumnSampler(SRC);
                ColumnSampler.Column c = new ColumnSampler.Column();
                int cx = q % m * chunk, cz = q / m * chunk;
                cs.prepareRivers(x0 + cx, z0 + cz, x0 + cx + chunk - 1, z0 + cz + chunk - 1);
                for (int z = cz; z < cz + chunk; z++) for (int x = cx; x < cx + chunk; x++) {
                    cs.sample(x0 + x, z0 + z, c);
                    int i = z * N + x;
                    ground[i] = c.groundY(); // under the turf that overhangs the outer bank of a bend (G1.9.8)
                    water[i] = c.waterTop > c.surfaceY ? c.waterTop : Integer.MIN_VALUE;
                    river[i] = c.river;
                    levee[i] = c.levee;
                    turf[i] = c.lip == 2 && c.groundY() == c.surfaceY;
                    pond[i] = c.pond && c.lake;
                }
            });
            Floodplains.ENABLED = true;
        }
    }

    /** The squares with and without floodplains, worked out once for all tests, in chunks as the game does. */
    private static final Area[] ON = new Area[AREAS.length], OFF = new Area[AREAS.length];

    private static Area on(int k) { return ON[k] == null ? ON[k] = new Area(AREAS[k][0], AREAS[k][1], true, 16) : ON[k]; }

    private static Area off(int k) { return OFF[k] == null ? OFF[k] = new Area(AREAS[k][0], AREAS[k][1], false, 16) : OFF[k]; }

    /** One square in the fast suite, in the region of {@link #oxbowsLieInsideTheirRegion}; all of them in the slow tests (G5.4.26). */
    private static final int ONE = 3;

    @Test
    void waterStandsLevelInOneSquare() {
        int[] n = level(ONE, ONE + 1);
        assertTrue(n[0] > 500 && n[1] > 500, "ponds " + n[0] + ", levees " + n[1]);
        gentle(ONE);
    }

    @Tag("slow")
    @Test
    void waterStandsLevelAndRiversStay() {
        int[] n = level(0, AREAS.length);
        assertTrue(n[0] > 8000, "ponds " + n[0]);
        assertTrue(n[1] > 20000, "levees " + n[1]);
    }

    /** Checks the squares {@code from} to {@code to}; {pond columns, levee columns}. */
    private static int[] level(int from, int to) {
        int ponds = 0, levees = 0;
        for (int k = from; k < to; k++) {
            int[] a = AREAS[k];
            Area on = on(k), off = off(k);
            for (int z = 1; z < N - 1; z++) for (int x = 1; x < N - 1; x++) {
                int i = z * N + x;
                String at = "(" + (a[0] + x) + "," + (a[1] + z) + ")";
                if (off.river[i]) {
                    assertEquals(off.water[i], on.water[i], "river water changed at " + at);
                    assertEquals(off.ground[i], on.ground[i], "river bed changed at " + at);
                }
                if (on.levee[i]) {
                    levees++;
                    assertTrue(on.ground[i] <= off.ground[i] + 7, "levee too high at " + at);
                }
                if (!on.pond[i]) continue;
                ponds++;
                for (int d : new int[] {1, -1, N, -N}) {
                    int j = i + d;
                    if (on.water[j] == Integer.MIN_VALUE) assertTrue(on.ground[j] >= on.water[i], "water spills at " + at);
                    else assertEquals(on.water[i], on.water[j], "two water levels side by side at " + at);
                }
            }
        }
        return new int[] {ponds, levees};
    }

    /** No levee stands as a wall over the water or closes a stream that joins: right beside any river water the bank is what it was. */
    @Tag("slow")
    @Test
    void leveesRiseGentlyFromTheWater() {
        for (int k = 0; k < AREAS.length; k++) gentle(k);
    }

    private static void gentle(int k) {
        int[] a = AREAS[k];
        Area on = on(k), off = off(k);
        int steep = 0;
        for (int z = 2; z < N - 2; z++) for (int x = 2; x < N - 2; x++) {
            int i = z * N + x;
            if (on.river[i] || on.pond[i]) continue;
            if (!on.turf[i] && (on.river[i + 1] || on.river[i - 1] || on.river[i + N] || on.river[i - N]))
                assertTrue(on.ground[i] <= off.ground[i] + 1, "bank raised beside the water at (" + (a[0] + x) + "," + (a[1] + z) + ")");
            for (int d : new int[] {1, N}) if (on.levee[i] && on.levee[i + d] && Math.abs(on.ground[i] - on.ground[i + d]) > 2 && Math.abs(off.ground[i] - off.ground[i + d]) <= 2) steep++;
        }
        assertTrue(steep <= 60, a[0] + "," + a[1] + ": steps of 3 or more on levees " + steep);
    }

    @Tag("slow")
    @Test
    void sameWhateverIsAskedFor() {
        for (int k = 0; k < AREAS.length; k++) {
            Area chunks = on(k), large = new Area(AREAS[k][0], AREAS[k][1], true, 128);
            assertArrayEquals(chunks.ground, large.ground);
            assertArrayEquals(chunks.water, large.water);
        }
    }

    /** Loops come from the region's own cells only and never reach its border, so its neighbours can't disagree. */
    @Test
    void oxbowsLieInsideTheirRegion() {
        ColumnSampler cs = new ColumnSampler(SRC);
        List<Oxbows.Lake> lakes = Oxbows.of(cs, 0, 1);
        assertTrue(lakes.size() > 3 && lakes.size() < 40, "lakes " + lakes.size());
        for (Oxbows.Lake l : lakes) {
            assertTrue(l.minX() > 40 && l.maxX() < 8192 - 40 && l.minZ() > 8192 + 40 && l.maxZ() < 16384 - 40);
            AtomicInteger wet = new AtomicInteger();
            ColumnSampler own = new ColumnSampler(SRC);
            ColumnSampler.Column c = new ColumnSampler.Column();
            for (int k = 2; k < l.x().length - 2; k++) {
                own.sample((int) l.x()[k], (int) l.z()[k], c);
                if (c.waterTop == ColumnSampler.SEA_TOP + (int) l.top() && c.waterTop > c.surfaceY) wet.incrementAndGet();
            }
            assertTrue(wet.get() >= 0.8 * (l.x().length - 4), "lake with land in it at " + l.x()[0] + "," + l.z()[0]);
        }
    }
}
