package com.earthterrain.flood.core;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.util.Arrays;
import java.util.Random;
import org.junit.jupiter.api.Test;

/** A flood as the game runs it (G3.1.2.1): saved and read back it goes on the same, damaged files are noticed, the limit holds, the sea takes it. */
class FloodSaveTest {
    /** Hills that fall toward the sea at x < 0. */
    private static final FloodGround LAND = new FloodGround() {
        private double height(int x, int z) {
            return x < 0 ? 63 : 63 + 0.08 * x + 3 * (1 + Math.sin(x * 0.07) * Math.cos(z * 0.05)) + Math.floor(1.5 + 1.5 * Math.sin(x * 0.9 + z * 1.7));
        }

        @Override
        public boolean fill(int tx, int tz, float[] out) {
            for (int k = 0; k < out.length; k++) out[k] = (float) height(tx * 64 + k % 64, tz * 64 + k / 64);
            return true;
        }

        @Override
        public float[] held(int tx, int tz) {
            if (tx >= 0) return null;
            float[] h = new float[64 * 64];
            Arrays.fill(h, 63);
            return h;
        }
    };

    private static FloodSource source(double most) {
        int[] x = new int[25], z = new int[25];
        for (int i = 0; i < 25; i++) {
            x[i] = 100 + i % 5;
            z[i] = 30 + i / 5;
        }
        return new FloodSource(x, z, most);
    }

    private static void run(Flood f, int n) {
        for (int i = 0; i < n; i++) {
            f.advance();
            assertEquals(f.sim.balance(), f.sim.units());
        }
    }

    @Test
    void goesOnTheSameAfterSaving() throws IOException {
        for (int moving : new int[] {Flood.MOVING, 4}) {
            Flood a = new Flood(LAND, moving, 1000);
            a.add(source(2000));
            run(a, 300);
            assertEquals(moving == 4, a.sim.full());
            byte[] saved = a.write();
            Flood b = new Flood(LAND, moving, 1000);
            b.load(saved);
            assertArrayEquals(saved, b.write());
            run(a, 200);
            run(b, 200);
            assertArrayEquals(a.write(), b.write());
            assertTrue(b.sim.awakeTiles() > 3);
        }
    }

    /** A valley 40 cells wide on both sides of a river 12 cells wide that falls 1 in 1000; its banks stand half a block over the land behind them. */
    private static final FloodGround VALLEY = new FloodGround() {
        private boolean river(int z) {
            return z >= 40 && z < 52;
        }

        @Override
        public boolean fill(int tx, int tz, float[] out) {
            for (int k = 0; k < out.length; k++) {
                int x = tx * 64 + k % 64, z = tz * 64 + k / 64, off = river(z) ? 0 : z < 40 ? 40 - z : z - 51;
                out[k] = (float) (100 - 0.002 * x + (off == 0 ? 0 : off > 40 ? 30 : off < 4 ? 1 : 0.5));
            }
            return true;
        }

        @Override
        public float[] river(int tx, int tz) {
            float[] d = new float[64 * 64];
            for (int k = 0; k < d.length; k++) d[k] = river(tz * 64 + k / 64) ? 5 : 0;
            return d;
        }
    };

    /** G3.1.2.2: within half a day of the game most of a flood is gone, down the river and into the ground, and it falls without jumps. */
    @Test
    void goesDownAfterItsSourceEnds() throws IOException {
        Flood f = new Flood(VALLEY);
        int[] x = new int[60], z = new int[60];
        for (int i = 0; i < 60; i++) {
            x[i] = 100 + i / 12;
            z[i] = 40 + i % 12;
        }
        f.add(new FloodSource(x, z, 700));
        run(f, 5 * 240);
        double peak = f.sim.volume(), lost = f.sim.removed() / f.sim.added();
        assertTrue(lost < 0.12, "a flood that is fed keeps its water: " + lost);
        assertTrue(f.sim.depth(110, 30) > 0.3, "the land is under water: " + f.sim.depth(110, 30));
        f.endSources();
        double before = peak, most = 0;
        for (int i = 0; i < 60; i++) {
            run(f, 40);
            most = Math.max(most, before - f.sim.volume());
            before = f.sim.volume();
            if (i == 20) assertArrayEquals(f.write(), Flood.read(f.write(), VALLEY).write());
        }
        assertTrue(before < 0.25 * peak, "after 10 minutes " + before + " of " + peak);
        assertTrue(most < 0.1 * peak, "no jump: " + most + " of " + peak + " in 10 s");
    }

    /** G3.1.1.2: a source the flood watch leads. */
    @Test
    void aLedSourceFollowsWithoutJumpsAndLapses() throws IOException {
        Flood f = new Flood(LAND);
        int[] at = {100, 101}, z = {30, 30};
        FloodSource s = FloodSource.led(77, at, z);
        f.add(s);
        run(f, 10);
        assertEquals(0, f.sim.added());
        assertFalse(f.over(), "it waits to be set");
        assertSame(s, f.led(77));
        assertNull(f.led(78));
        s.set(600);
        double last = 0;
        for (int i = 0; i < 240; i++) {
            run(f, 1);
            assertTrue(f.inflow() - last < 2.6 && f.inflow() > last);
            last = f.inflow();
        }
        assertEquals(600, last, 1e-6);
        s.set(200);
        run(f, 120);
        assertEquals(400, f.inflow(), 1e-6);
        Flood g = Flood.read(f.write(), LAND);
        run(f, 200);
        run(g, 200);
        assertArrayEquals(f.write(), g.write(), "saved on its way");
        assertEquals(200, g.inflow(), 1e-6);
        run(g, (int) (4 * (FloodSource.LAPSES - 80 + FloodSource.RISE) + 8));
        assertEquals(0, g.sources(), "nobody leads it any more");
        f.led(77).end();
        run(f, 100);
        assertTrue(f.inflow() > 0);
        run(f, 145);
        assertEquals(0, f.sources());
    }

    @Test
    void readsFilesFromBeforeTheWatch() throws IOException {
        Flood a = new Flood(LAND);
        a.add(source(900));
        run(a, 60);
        byte[] now;
        try (var in = new java.util.zip.GZIPInputStream(new java.io.ByteArrayInputStream(a.write()))) {
            now = in.readAllBytes();
        }
        // Version 2: no mark for led sources after the one there is, no watch at the end.
        int mark = 16 + 8 + 8 + 4 + 25 * 8;
        var old = new java.io.ByteArrayOutputStream();
        try (var out = new java.util.zip.GZIPOutputStream(old)) {
            out.write(now, 0, 7);
            out.write(2);
            out.write(now, 8, mark - 8);
            out.write(now, mark + 1, now.length - mark - 1 - 4);
        }
        assertArrayEquals(a.write(), Flood.read(old.toByteArray(), LAND).write());
    }

    @Test
    void theWatchIsKeptInTheSameFile() throws IOException {
        Flood a = new Flood(LAND);
        a.watch = new byte[] {4, 5, 6};
        assertArrayEquals(a.watch, Flood.read(a.write(), LAND).watch);
    }

    @Test
    void noticesADamagedFile() throws IOException {
        Flood a = new Flood(LAND);
        a.add(source(500));
        run(a, 60);
        byte[] saved = a.write();
        assertThrows(IOException.class, () -> Flood.read(new byte[0], LAND));
        assertThrows(IOException.class, () -> Flood.read(new byte[1000], LAND));
        assertThrows(IOException.class, () -> Flood.read(Arrays.copyOf(saved, saved.length / 2), LAND));
        assertThrows(IOException.class, () -> Flood.read(Arrays.copyOf(saved, saved.length - 3), LAND));
        Random r = new Random(1);
        int found = 0;
        for (int i = 0; i < 60; i++) {
            byte[] b = saved.clone();
            b[10 + r.nextInt(b.length - 10)] ^= (byte) (1 << r.nextInt(8));
            try {
                assertArrayEquals(saved, Flood.read(b, LAND).write(), "another flood without a word"); // a bit the packing does not use
            } catch (IOException noticed) {
                found++;
            }
        }
        assertTrue(found > 50, found + " of 60");
    }

    @Test
    void theLimitHoldsAndTheSourceWaits() {
        Flood f = new Flood((tx, tz, out) -> {
            Arrays.fill(out, 64);
            return true;
        }, 9, 1000);
        f.add(source(3000));
        boolean waited = false;
        for (int i = 0; i < 600; i++) {
            f.advance();
            assertTrue(f.sim.awakeTiles() <= 9, f.sim.awakeTiles() + " tiles move");
            waited |= f.inflow() == 0;
        }
        assertTrue(waited);
        assertEquals(f.sim.balance(), f.sim.units());
        assertTrue(f.sim.removed() > 0);
        for (int x = 0; x < 192; x++) assertTrue(f.sim.depth(x, 32) < 6, "no pile of water at " + x);
    }

    @Test
    void runsIntoTheSeaAndIsOver() {
        Flood g = new Flood(new FloodGround() {
            @Override
            public boolean fill(int tx, int tz, float[] out) {
                for (int k = 0; k < out.length; k++) out[k] = tx < 0 ? 63 : 63.1f + 0.1f * (tx * 64 + k % 64);
                return true;
            }

            @Override
            public float[] held(int tx, int tz) {
                return LAND.held(tx, tz);
            }
        });
        g.add(source(300));
        run(g, 1200);
        assertFalse(g.over());
        assertTrue(g.sim.removed() > 0.5 * g.sim.added(), "the sea took " + g.sim.removed() + " of " + g.sim.added());
        assertEquals(0, g.sim.depth(-3, 32));
        g.endSources();
        for (int i = 0; i < 20_000 && !g.over(); i++) g.advance();
        assertTrue(g.over(), "left: " + g.sim.volume());
        assertEquals(0, g.sim.tileCount(), "sea tiles go away too");
    }

    @Test
    void aShotStaysAsItWas() {
        Flood f = new Flood(LAND);
        f.add(source(2000));
        run(f, 100);
        FloodShot s = f.sim.shot(null);
        double[] before = new double[256 * 128];
        for (int k = 0; k < before.length; k++) {
            before[k] = s.depth(k % 256, k / 256);
            assertEquals(f.sim.depth(k % 256 / 2, k / 256 / 2), before[k]);
            if (before[k] > 0.031) assertTrue(s.wetPart(k % 256 >> 4, k / 256 >> 4));
        }
        run(f, 30);
        FloodShot later = f.sim.shot(s);
        f.sim.setGround(101, 31, 90);
        int other = 0;
        for (int k = 0; k < before.length; k++) {
            assertEquals(before[k], s.depth(k % 256, k / 256));
            if (before[k] != later.depth(k % 256, k / 256)) other++;
        }
        assertTrue(other > 1000);
        assertNotEquals(90, later.ground(202, 62));
        assertEquals(90, f.sim.shot(later).ground(202, 62));
    }
}
