package com.earthterrain.flood.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ForkJoinPool;
import org.junit.jupiter.api.Test;

/** The flood simulation (G3.1.2): water kept, lakes still, a dam break as the formula says, walls hold, sleep, the same every time. */
class FloodSimTest {
    private interface Height { double at(int x, int z); }

    private static FloodGround ground(Height h) {
        return (tx, tz, out) -> {
            for (int j = 0; j < 64; j++) for (int i = 0; i < 64; i++) out[j * 64 + i] = (float) h.at(tx * 64 + i, tz * 64 + j);
            return true;
        };
    }

    /** Rough hills with steep steps, a basin of 180 x 180 cells inside high walls. */
    private static final Height HILLS = (x, z) -> x < 0 || z < 0 || x >= 180 || z >= 180 ? 200
            : 64 + 12 * Math.sin(x * 0.07) * Math.cos(z * 0.05) + Math.floor(5 * Math.sin(x * 0.9 + z * 1.7)) + ((x / 20 + z / 30) % 3 == 0 ? 15 : 0);

    private static void pour(FloodSim s, long seed, int n) {
        Random r = new Random(seed);
        for (int i = 0; i < n; i++) s.add(r.nextInt(180), r.nextInt(180), 40 * r.nextDouble());
    }

    private static double fastest(FloodSim s, int n) {
        double most = 0;
        for (int z = 0; z < n; z++) for (int x = 0; x < n; x++) most = Math.max(most, Math.hypot(s.speedX(x, z), s.speedZ(x, z)));
        return most;
    }

    @Test
    void noWaterIsMadeOrLost() {
        for (double dt : new double[] {0.05, 0.25, 5}) {
            FloodSim s = new FloodSim(ground(HILLS), 2, 0.04, 100);
            for (int i = 0; i < 280; i++) {
                if (i < 200) pour(s, i, 60);
                if (i % 50 == 49) s.soak(0.002);
                if (i % 7 == 0) s.remove(i % 180, 30, 5);
                if (i == 250) s.setGround(90, 90, 100);
                s.step(dt * (i % 3 == 0 ? 0.5 : 1));
                assertEquals(s.balance(), s.units(), "step " + i + " of " + dt + " s");
            }
            assertTrue(s.volume() > 100_000, "water left: " + s.volume());
            for (int z = 0; z < 180; z++) for (int x = 0; x < 180; x++) assertTrue(s.depth(x, z) >= 0);
        }
    }

    @Test
    void largeStepsStayCalm() {
        // Water let go at one end: the wave may be slowed by the large step, but it never grows.
        for (double dt : new double[] {0.25, 1, 4, 20}) {
            FloodSim s = new FloodSim(ground((x, z) -> x < 0 || z < 0 || x >= 100 || z >= 100 ? 200 : 60), 2, 0.06, 20);
            for (int z = 0; z < 100; z++) for (int x = 0; x < 100; x++) s.add(x, z, 4 * (x < 20 ? 6 : 2));
            int steps = (int) Math.max(1000, 900 / dt);
            double early = 0, late = 0, fast = 0; // how far the surface is from level
            for (int i = 0; i < steps; i++) {
                s.step(dt);
                if (i % 10 != 0) continue;
                double lo = 1e9, hi = 0;
                for (int x = 0; x < 100; x++) { lo = Math.min(lo, s.level(x, 50)); hi = Math.max(hi, s.level(x, 50)); fast = Math.max(fast, Math.abs(s.speedX(x, 50))); }
                if (i < steps / 4) early = Math.max(early, hi - lo);
                if (i >= steps * 3 / 4) late = Math.max(late, hi - lo);
            }
            assertTrue(fast < 10, dt + " s: " + fast + " blocks a second");
            assertTrue(late <= early, dt + " s: " + early + " grew to " + late);
            if (dt == 0.25) assertTrue(late < 0.5, "it comes to rest at the planned step: " + late);
        }
    }

    @Test
    void levelLakeStaysStill() {
        Height bed = (x, z) -> 60 + Math.hypot(x - 64, z - 64) * 0.3 + Math.floor(2 * Math.sin(x) * Math.cos(z * 1.3)); // dry shores at about 33 cells
        FloodSim s = new FloodSim(ground(bed), 2, 0.03, 100);
        for (int z = 0; z < 128; z++) for (int x = 0; x < 128; x++) {
            double g = (float) bed.at(x, z);
            if (g < 70) s.add(x, z, (70 - g) * 4);
        }
        double[] before = new double[128 * 128];
        for (int i = 0; i < before.length; i++) before[i] = s.depth(i % 128, i / 128);
        for (int i = 0; i < 200; i++) {
            s.step(0.25);
            assertTrue(fastest(s, 128) < 1e-4, "step " + i);
        }
        for (int i = 0; i < before.length; i++) assertEquals(before[i], s.depth(i % 128, i / 128), 1e-4);
        assertEquals(0, s.awakeTiles());
    }

    /** Stoker's solution: deep water let go over shallow water, no friction. Height of the middle part, its speed and the bore's. */
    private static double[] stoker(double hl, double hr) {
        double g = 9.81, lo = hr, hi = hl;
        for (int i = 0; i < 100; i++) {
            double h = (lo + hi) / 2;
            double wave = 2 * (Math.sqrt(g * hl) - Math.sqrt(g * h)), bore = (h - hr) * Math.sqrt(g / 2 * (1 / h + 1 / hr));
            if (wave > bore) lo = h; else hi = h;
        }
        double u = 2 * (Math.sqrt(g * hl) - Math.sqrt(g * lo));
        return new double[] {lo, u, u * lo / (lo - hr)};
    }

    @Test
    void damBreaksAsTheFormulaSays() {
        for (boolean turned : new boolean[] {false, true}) {
            int n = 640, dam = 320;
            double hl = 8, hr = 2, t = 24, g = 9.81;
            FloodSim s = new FloodSim(ground((x, z) -> {
                int a = turned ? z : x, b = turned ? x : z;
                return b < 0 || b > 2 || a < 0 || a >= n ? 100 : 10;
            }), 1, 0, 100);
            for (int a = 0; a < n; a++) for (int b = 0; b < 3; b++) s.add(turned ? b : a, turned ? a : b, a < dam ? hl : hr);
            for (int i = 0; i < 480; i++) s.step(t / 480);
            double[] mid = stoker(hl, hr);
            double error = 0;
            for (int a = 50; a < n - 50; a++) {
                double xt = (a + 0.5 - dam) / t, c = Math.sqrt(g * hl), h;
                if (xt < -c) h = hl;
                else if (xt < mid[1] - Math.sqrt(g * mid[0])) h = Math.pow(2 * c - xt, 2) / (9 * g);
                else h = xt < mid[2] ? mid[0] : hr;
                error += Math.abs(s.depth(turned ? 1 : a, turned ? a : 1) - h) / (n - 100);
            }
            assertTrue(error < 0.04, "mean error " + error);
            int m = dam + (int) (mid[2] * t / 2);
            assertEquals(mid[0], s.depth(turned ? 1 : m, turned ? m : 1), 0.08);
            assertEquals(mid[1], turned ? s.speedZ(1, m) : s.speedX(m, 1), 0.1);
            int bore = n - 1;
            while (s.depth(turned ? 1 : bore, turned ? bore : 1) < (mid[0] + hr) / 2) bore--;
            assertEquals(dam + mid[2] * t, bore, 4, "where the bore is");
        }
    }

    /** A deep current across the grid must not break up into a checkerboard of high and low cells. */
    @Test
    void fastDiagonalFlowStaysSmooth() {
        for (double dt : new double[] {0.25, 0.5}) {
            Height bed = (x, z) -> x < 0 || z < 0 || x > 127 || z > 127 ? 200 : 100 - 0.008 * (x + z);
            FloodSim s = new FloodSim(ground(bed), 2, 0.04, 100);
            Random r = new Random(5);
            for (int z = 0; z < 128; z++) for (int x = 0; x < 128; x++) {
                if (x == 127 || z == 127) s.hold(x, z, bed.at(x, z)); else s.add(x, z, 4 * (4 + 0.2 * r.nextDouble()));
            }
            for (double t = 0; t < 60; t += dt) s.step(dt);
            double rough = 0;
            for (int z = 40; z < 100; z++) for (int x = 40; x < 100; x++) {
                rough += Math.abs(s.depth(x, z) - (s.depth(x - 1, z) + s.depth(x + 1, z) + s.depth(x, z - 1) + s.depth(x, z + 1)) / 4) / 3600;
            }
            assertTrue(s.speedX(90, 90) > 0.8, "it flows: " + s.speedX(90, 90));
            assertTrue(rough < 0.02, dt + " s: " + rough);
        }
    }

    @Test
    void steadyRiverRunsAtManningsDepth() {
        // 40 blocks³ a second down an even slope, 5 cells of 2 blocks wide: q = 4 = h^(5/3) sqrt(slope) / n, whatever the step.
        double slope = 0.002, n = 0.04, want = Math.pow(4 * n / Math.sqrt(slope), 0.6);
        for (double dt : new double[] {0.1, 0.25}) {
            FloodSim s = new FloodSim(ground((x, z) -> z < 0 || z > 4 || x < 0 || x > 300 ? 150 : 100 - x * 2 * slope), 2, n, 100);
            for (int z = 0; z < 5; z++) s.hold(300, z, 100 - 600 * slope + want);
            for (double t = 0; t < 1000; t += 0.25) {
                for (int z = 0; z < 5; z++) s.add(0, z, 8 * 0.25);
                s.advance(0.25, dt, dt);
            }
            for (int x = 60; x < 280; x += 20) assertEquals(want, s.depth(x, 2), 0.06 * want, dt + " s at " + x);
        }
    }

    private static FloodGround withRiver(Height h, Height river) {
        FloodGround g = ground(h);
        return new FloodGround() {
            @Override
            public boolean fill(int tx, int tz, float[] out) {
                return g.fill(tx, tz, out);
            }

            @Override
            public float[] river(int tx, int tz) {
                float[] d = new float[64 * 64];
                for (int k = 0; k < d.length; k++) d[k] = (float) river.at(tx * 64 + k % 64, tz * 64 + k / 64);
                return d;
            }
        };
    }

    /** G3.1.2.2: the flood on a river runs with it: together they carry what Manning says for the whole depth, not for a thin sheet. */
    @Test
    void aRiverCarriesWhatItsWholeDepthCan() {
        double slope = 0.002, n = 0.04, deep = 4;
        for (double want : new double[] {0.5, 2, 4}) { // the flood's depth
            double q = (Math.pow(deep + want, 5 / 3.0) - Math.pow(deep, 5 / 3.0)) * Math.sqrt(slope) / n; // blocks² a second
            FloodSim s = new FloodSim(withRiver((x, z) -> z < 0 || z > 4 || x < 0 || x > 300 ? 150 : 100 - x * 2 * slope, (x, z) -> z < 0 || z > 4 || x < 0 || x > 300 ? 0 : deep), 2, n, 100);
            for (int z = 0; z < 5; z++) s.hold(300, z, 100 - 600 * slope + want);
            for (double t = 0; t < 1000; t += 0.25) {
                for (int z = 0; z < 5; z++) s.add(0, z, q * 2 * 0.25);
                s.advance(0.25, 0.0625, 0.25);
            }
            for (int x = 60; x < 280; x += 20) assertEquals(want, s.depth(x, 2), 0.1 * want, "at " + x);
            assertEquals(s.balance(), s.units());
        }
    }

    /** G3.1.2.2: once nothing feeds the flood, the river takes it out of the tiles there are; water on land still opens new ones. */
    @Test
    void riversLeaveWithTheWater() {
        for (boolean leave : new boolean[] {false, true}) {
            FloodSim s = new FloodSim(withRiver((x, z) -> z < 20 || z > 24 || x < 0 ? 150 : 100 - x * 0.004, (x, z) -> z < 20 || z > 24 || x < 0 ? 0 : 4), 2, 0.04, 100);
            s.setRiversLeave(leave);
            for (int x = 0; x < 50; x++) for (int z = 20; z < 25; z++) s.add(x, z, 8);
            for (int i = 0; i < 2400; i++) s.advance(0.25, 0.0625, 0.25);
            assertEquals(s.balance(), s.units());
            assertEquals(leave ? 1 : 5, Math.min(5, s.tileCount()));
            if (leave) assertTrue(s.volume() < 0.05 * s.added(), "it ran off: " + s.volume() + " of " + s.added());
            else assertEquals(0, s.removed());
        }
    }

    /** G3.1.2.3: one deep pool and one fast sheet of water in a tile don't ask for the step a deep and fast flow would need. */
    @Test
    void theStepFitsTheCellsNotTheTile() {
        FloodSim s = new FloodSim(ground((x, z) -> x < 0 || x > 63 || z < 0 || z > 63 ? 200 : z == 30 ? 150 : z < 30 ? 60 : 100 - x * 0.1), 2, 0.04, 100);
        for (int z = 0; z < 30; z++) for (int x = 0; x < 64; x++) s.add(x, z, 4 * 6);
        for (int i = 0; i < 100; i++) {
            for (int z = 31; z < 64; z++) s.add(0, z, 2);
            s.step(0.125);
        }
        double wave = Math.sqrt(2.5 * 9.81 * 6);
        assertTrue(s.speedX(40, 50) > 1.5, "the sheet runs: " + s.speedX(40, 50));
        assertEquals(2 / wave, s.safeStep(), 0.002);
    }

    @Test
    void waterStopsAtAWallAndRunsOnWhenItBreaks() {
        FloodSim s = new FloodSim(ground((x, z) -> x < 0 || z < 0 || x >= 100 || z >= 20 ? 100 : x == 50 ? 67 : 60), 2, 0.03, 100);
        for (int i = 0; i < 800; i++) {
            for (int z = 0; z < 20; z++) s.add(2, z, 4 * 50 * 5.0 / 800); // 5 deep behind the wall in the end
            s.step(0.25);
        }
        for (int i = 0; i < 8000; i++) s.step(0.25);
        for (int z = 0; z < 20; z++) {
            for (int x = 50; x < 100; x++) assertEquals(0, s.depth(x, z), "over the wall at " + x);
            assertEquals(65, s.level(20, z), 0.05);
        }
        assertEquals(0, s.awakeTiles(), "the lake behind the wall sleeps");

        s.setGround(50, 10, 60);
        for (int i = 0; i < 12000; i++) s.step(0.25);
        assertEquals(s.level(20, 10), s.level(80, 10), 0.1, "the same level on both sides of the gap");
        assertEquals(0, s.awakeTiles());
        assertEquals(s.balance(), s.units());

        s.soak(10);
        assertEquals(0, s.tileCount(), "dry tiles go away");
    }

    @Test
    void theSeaTakesWaterAndASurgeGivesIt() {
        // Land rises from the sea at x < 5.
        FloodSim s = new FloodSim(ground((x, z) -> z < 0 || z >= 10 || x < 0 ? 100 : x < 5 ? 63 : 63 + (x - 4) * 0.05), 2, 0.03, 100);
        for (int z = 0; z < 10; z++) for (int x = 0; x < 5; x++) s.hold(x, z, 67);
        for (int i = 0; i < 1600; i++) s.advance(0.25, 0.0625, 0.25);
        assertEquals(0, s.depth(170, 5), "no wave climbs over twice the height of the surge");
        assertEquals(67, s.level(40, 5), 0.2, "the surge stands on the land");
        assertTrue(s.depth(95, 5) < 0.02, "and no higher, but for a wet film where the first wave ran up");
        for (int z = 0; z < 10; z++) for (int x = 0; x < 5; x++) s.hold(x, z, 63);
        for (int i = 0; i < 1600; i++) s.advance(0.25, 0.0625, 0.25);
        assertTrue(s.volume() < 0.02 * s.added(), "it ran back: " + s.volume() + " of " + s.added());
        assertEquals(s.balance(), s.units());
    }

    @Test
    void theSameOnEveryRunAndOnManyThreads() {
        FloodSim[] s = new FloodSim[3];
        for (int r = 0; r < 3; r++) {
            s[r] = new FloodSim(ground(HILLS), 2, 0.04, 100);
            if (r == 2) s[r].setHelpers(ForkJoinPool.commonPool(), 7);
            for (int i = 0; i < 300; i++) {
                if (i < 100) pour(s[r], i, 60);
                s[r].step(0.25);
            }
        }
        for (int z = 0; z < 180; z++) for (int x = 0; x < 180; x++) for (int r = 1; r < 3; r++) {
            assertEquals(s[0].depth(x, z), s[r].depth(x, z));
            assertEquals(s[0].speedX(x, z), s[r].speedX(x, z));
            assertEquals(s[0].speedZ(x, z), s[r].speedZ(x, z));
        }
    }

    /** G3.1.2.6: a flood of 64 tiles with helpers, with a pool that has ended, and alone: the same to the last bit. */
    @Test
    void helpersDoNotChangeTheWater() {
        ExecutorService pool = Executors.newFixedThreadPool(3), closed = Executors.newSingleThreadExecutor();
        closed.shutdown();
        Set<Thread> seen = ConcurrentHashMap.newKeySet();
        Height wide = (x, z) -> x < 0 || z < 0 || x >= 500 || z >= 500 ? 200 : 64 + 6 * Math.sin(x * 0.05) * Math.cos(z * 0.04) + Math.floor(3 * Math.sin(x * 0.9 + z * 1.7));
        long[] sum = new long[3];
        for (int r = 0; r < 3; r++) {
            FloodSim s = new FloodSim(ground(wide), 2, 0.04, 100);
            if (r == 1) s.setHelpers(work -> pool.execute(() -> {
                seen.add(Thread.currentThread());
                work.run();
            }), 3);
            if (r == 2) s.setHelpers(closed, 3);
            for (int i = 0; i < 500; i++) s.add(i, (i * 37) % 500, 2000);
            for (int i = 0; i < 80; i++) s.advance(0.25, 0.0625, 0.25);
            assertTrue(s.awakeTiles() >= 48, s.awakeTiles() + " tiles move");
            assertEquals(s.balance(), s.units());
            sum[r] = FloodPace.sum(s);
        }
        pool.shutdown();
        assertEquals(3, seen.size(), "all of them helped");
        assertEquals(sum[0], sum[1]);
        assertEquals(sum[0], sum[2]);
    }

    @Test
    void tileBordersDoNotShow() {
        // The same flood with the grid shifted by half a tile.
        FloodSim a = new FloodSim(ground(HILLS), 2, 0.04, 100);
        FloodSim b = new FloodSim(ground((x, z) -> HILLS.at(x - 32, z - 32)), 2, 0.04, 100);
        for (int z = 0; z < 180; z++) for (int x = 0; x < 180; x++) { a.add(x, z, 12); b.add(x + 32, z + 32, 12); }
        for (int i = 0; i < 60; i++) { a.step(0.25); b.step(0.25); }
        for (int z = 0; z < 180; z++) for (int x = 0; x < 180; x++) assertEquals(a.depth(x, z), b.depth(x + 32, z + 32));
    }

    @Test
    void noGroundIsAWallAndNoRoomLetsTheWaterGo() {
        boolean[] known = {false};
        FloodSim s = new FloodSim((tx, tz, out) -> {
            java.util.Arrays.fill(out, 60);
            return tx == 0 && tz == 0 || known[0];
        }, 2, 0.03, 5);
        for (int i = 0; i < 400; i++) { s.add(60, 30, 100); s.step(0.25); }
        assertEquals(1, s.tileCount());
        assertEquals(40_000, s.volume(), 1);
        assertEquals(0, s.removed());
        known[0] = true;
        for (int i = 0; i < 600; i++) s.step(0.25);
        assertEquals(5, s.tileCount());
        assertTrue(s.full());
        assertEquals(s.balance(), s.units());
        assertTrue(s.removed() > 1000, "it runs off where there is no room: " + s.removed());
        assertTrue(s.depth(70, 30) > 0.1);
        assertTrue(s.depth(127, 30) < s.depth(100, 30), "no pile at the edge");
    }
}
