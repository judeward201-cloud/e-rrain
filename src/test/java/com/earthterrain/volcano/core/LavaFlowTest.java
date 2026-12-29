package com.earthterrain.volcano.core;

import static org.junit.jupiter.api.Assertions.*;

import com.earthterrain.volcano.core.Ground.Kind;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.IntBinaryOperator;
import org.junit.jupiter.api.Test;

class LavaFlowTest {
    private static Ground ground(IntBinaryOperator height, BiFunction<Integer, Integer, Kind> kind) {
        return new Ground() {
            public Kind kind(int x, int z) { return kind.apply(x, z); }
            public int height(int x, int z) {
                assertEquals(Kind.OPEN, kind(x, z), "height asked of " + kind(x, z));
                return height.applyAsInt(x, z);
            }
        };
    }

    /** A slope down to the east, one block in five, with small bumps. */
    private static int slope(int x, int z) {
        return 200 - Math.floorDiv(x, 5) + (Math.floorMod(x * 7 + z * 13, 11) == 0 ? 1 : 0);
    }

    /** What a flow laid: the lava per column. Checks each block lies right on the ground or on lava. */
    private static final class Laid implements LavaFlow.Sink {
        final Map<Long, Integer> depth = new HashMap<>();
        final Ground g;
        int blocks, east = Integer.MIN_VALUE, west = Integer.MAX_VALUE;

        Laid(Ground g) { this.g = g; }

        public void lay(int x, int y, int z) {
            assertEquals(Kind.OPEN, g.kind(x, z), "lava on " + g.kind(x, z) + " at " + x + "," + z);
            int d = depth.merge((long) x << 32 | z & 0xFFFFFFFFL, 1, Integer::sum);
            assertEquals(g.height(x, z) + d, y);
            blocks++;
            east = Math.max(east, x);
            west = Math.min(west, x);
        }
    }

    private static Laid run(LavaFlow f, Ground g, int budget) {
        Laid l = new Laid(g);
        for (int k = 0; k < 1_000_000 && !f.ended(); k++) assertTrue(f.step(budget, Integer.MAX_VALUE, 0, l) <= budget);
        assertTrue(f.ended());
        assertEquals(l.blocks, f.laid());
        return l;
    }

    @Test
    void runsDownhillAndUsesItsVolume() {
        Ground g = ground(LavaFlowTest::slope, (x, z) -> Kind.OPEN);
        for (boolean runny : new boolean[]{true, false}) {
            LavaFlow f = new LavaFlow(g, 0, 0, 20_000, runny, 5);
            Laid l = run(f, g, 200);
            assertEquals(20_000, l.blocks);
            assertEquals(0, f.lost());
            assertEquals(0, f.left());
            assertTrue(l.east > 100 && l.west > -40, (runny ? "runny " : "stiff ") + l.west + " to " + l.east);
        }
        assertTrue(run(new LavaFlow(g, 0, 0, 20_000, true, 5), g, 200).east > run(new LavaFlow(g, 0, 0, 20_000, false, 5), g, 200).east, "runny lava runs further");
    }

    /** The same lava comes out however the work is cut into steps, and however fast it wells up. */
    @Test
    void sameForAnyBudget() {
        Ground g = ground(LavaFlowTest::slope, (x, z) -> x > 90 && z > 5 ? Kind.WATER : Kind.OPEN);
        Laid a = run(new LavaFlow(g, 0, 0, 9_000, true, 7), g, 1), b = run(new LavaFlow(g, 0, 0, 9_000, true, 7), g, 977);
        assertEquals(a.depth, b.depth);
        LavaFlow slow = new LavaFlow(g, 0, 0, 9_000, true, 7);
        Laid c = new Laid(g);
        for (int out = 0; !slow.ended(); out += 50) {
            do slow.step(4, out, 0, c); while (!slow.ended() && !slow.resting()); // small steps, as in the game
            assertTrue(slow.laid() <= out);
        }
        assertEquals(a.depth, c.depth);
        assertNotEquals(a.depth, run(new LavaFlow(g, 0, 0, 9_000, true, 8), g, 977).depth);
    }

    /** A river across the slope: lava stops on its bank, hard, and no water column gets any. */
    @Test
    void hardensAtARiverAndNeverDamsIt() {
        Ground g = ground(LavaFlowTest::slope, (x, z) -> x >= 80 && x < 84 ? Kind.WATER : Kind.OPEN);
        LavaFlow f = new LavaFlow(g, 0, 0, 40_000, true, 3);
        Laid l = run(f, g, 500);
        assertEquals(79, l.east);
        assertTrue(f.lost() > 0);
        assertEquals(40_000, f.laid() + f.lost());
        int bank = 0;
        for (int z = -300; z < 300; z++) if (f.depth(79, z) > 0 && f.heat(79, z, 0) == LavaFlow.ROCK) bank++;
        assertTrue(bank > 0, "hard columns on the bank");
        for (int z = -300; z < 300; z++) assertTrue(f.depth(79, z) < 8, "no heap on the bank: " + f.depth(79, z));
    }

    /** A small stream across the slope: lava hardens in it and runs on over it; what hardened is taken from what runs. */
    @Test
    void crossesASmallStream() {
        Ground dry = ground(LavaFlowTest::slope, (x, z) -> Kind.OPEN);
        Ground g = new Ground() {
            public Kind kind(int x, int z) { return Kind.OPEN; }
            public int height(int x, int z) { return dry.height(x, z); }
            public int water(int x, int z) { return x >= 40 && x < 45 ? 2 : 0; }
        };
        LavaFlow f = new LavaFlow(g, 0, 0, 40_000, true, 3);
        Laid l = run(f, g, 500);
        int wet = 0;
        for (long k : l.depth.keySet()) if ((int) (k >> 32) >= 40 && (int) (k >> 32) < 45) wet++;
        assertTrue(wet > 20 && l.east > 100, wet + " to " + l.east);
        assertTrue(f.lost() <= 2 * wet && f.lost() > 1.9 * wet, f.lost() + " in " + wet);
        assertEquals(40_000, f.laid() + f.lost());
    }

    /** A stream down the middle of a valley, as below every crater lake: the lava runs on beside it instead of all going in. */
    @Test
    void runsOnBesideAStream() {
        Ground g = ground((x, z) -> slope(x, z) + Math.abs(z) / 3, (x, z) -> z == 0 || z == 1 ? Kind.WATER : Kind.OPEN);
        LavaFlow f = new LavaFlow(g, 0, 12, 20_000, true, 3);
        Laid l = run(f, g, 500);
        assertEquals(20_000, f.laid() + f.lost());
        assertTrue(f.laid() > 5_000, "laid " + f.laid());
        assertTrue(l.east > 150, "runs along: " + l.east);
        for (long c : l.depth.keySet()) assertTrue((int) c > 1, "crossed the stream");
    }

    /** A wall across the slope with one gap: lava goes round or through the gap, never into or over the wall. */
    @Test
    void neverReplacesAWall() {
        Ground g = ground(LavaFlowTest::slope, (x, z) -> x == 40 && Math.abs(z) < 25 ? Kind.WALL : Kind.OPEN);
        Laid l = run(new LavaFlow(g, 0, 0, 40_000, true, 3), g, 500);
        assertTrue(l.east > 60, "gets round: " + l.east);
        // A diagonal wall has no gaps either.
        Ground d = ground(LavaFlowTest::slope, (x, z) -> x + Math.abs(z) == 40 ? Kind.WALL : Kind.OPEN);
        LavaFlow f = new LavaFlow(d, 0, 0, 200_000, true, 3);
        Laid m = run(f, d, 500);
        assertTrue(m.east < 40, "slipped through: " + m.east);
        assertTrue(f.lost() > 0, "shut in, so some stays in the mountain");
        assertTrue(m.depth.values().stream().allMatch(v -> v <= LavaFlow.DEEPEST));
    }

    @Test
    void fillsAHollowAndRunsOn() {
        Ground g = ground((x, z) -> slope(x, z) - (Math.hypot(x - 40, z) < 12 ? 8 : 0), (x, z) -> Kind.OPEN);
        LavaFlow f = new LavaFlow(g, 0, 0, 30_000, true, 3);
        Laid l = run(f, g, 500);
        assertTrue(f.depth(40, 0) > 4, "in the hollow: " + f.depth(40, 0));
        assertTrue(l.east > 80, "past it: " + l.east);
    }

    @Test
    void waitsForLandThatIsNotLoaded() {
        boolean[] loaded = {false};
        Ground all = ground(LavaFlowTest::slope, (x, z) -> Kind.OPEN);
        Ground g = ground(LavaFlowTest::slope, (x, z) -> x < 32 || loaded[0] ? Kind.OPEN : Kind.UNKNOWN);
        LavaFlow f = new LavaFlow(g, 0, 0, 9_000, true, 4);
        Laid l = new Laid(g);
        for (int k = 0; k < 200; k++) f.step(300, Integer.MAX_VALUE, 0, l);
        assertTrue(f.waiting() && !f.ended() && l.east < 32);
        assertEquals(9_000, f.laid() + f.left() + f.lost());
        loaded[0] = true;
        while (!f.ended()) f.step(300, Integer.MAX_VALUE, 0, l);
        assertEquals(run(new LavaFlow(all, 0, 0, 9_000, true, 4), all, 300).depth, l.depth);
    }

    /** Molten, crusted, rock, never back, and the edge before the middle. */
    @Test
    void coolsFromTheEdge() {
        Ground g = ground(LavaFlowTest::slope, (x, z) -> Kind.OPEN);
        LavaFlow f = new LavaFlow(g, 0, 0, 9_000, true, 4);
        Laid l = new Laid(g);
        while (!f.ended()) f.step(400, Integer.MAX_VALUE, 1000, l);
        assertEquals(LavaFlow.ROCK, f.heat(0, 500, 1000), "no lava there");
        double edge = 0, middle = 0;
        int edges = 0, middles = 0;
        for (long k : l.depth.keySet()) {
            int x = (int) (k >> 32), z = (int) k, last = LavaFlow.MOLTEN, rock = 0;
            for (int t = 1000; t <= 1000 + LavaFlow.COLD; t += 100) {
                int h = f.heat(x, z, t);
                assertTrue(h <= last);
                last = h;
                if (h == LavaFlow.ROCK && rock == 0) rock = t;
            }
            assertEquals(LavaFlow.MOLTEN, f.heat(x, z, 1000));
            assertEquals(LavaFlow.ROCK, f.heat(x, z, 1000 + LavaFlow.COLD));
            boolean out = f.depth(x + 1, z) == 0 || f.depth(x - 1, z) == 0 || f.depth(x, z + 1) == 0 || f.depth(x, z - 1) == 0;
            if (out) { edge += rock; edges++; } else { middle += rock; middles++; }
        }
        assertTrue(edge / edges + 2000 < middle / middles, edge / edges + " and " + middle / middles);
        f.drop(PyroFlow.key(0, 0));
        assertEquals(0, f.depth(0, 0));
    }

    /** Written in the middle of a portion and read again, it goes on just the same; and stopped, it soon ends. */
    @Test
    void goesOnAfterARestart() throws Exception {
        Ground g = ground(LavaFlowTest::slope, (x, z) -> x > 90 && z > 5 ? Kind.WATER : Kind.OPEN);
        LavaFlow f = new LavaFlow(g, 0, 0, 9_000, true, 7);
        Laid a = new Laid(g);
        for (int k = 0; k < 7; k++) f.step(333, Integer.MAX_VALUE, k, a);
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        f.write(new DataOutputStream(b));
        LavaFlow r = new LavaFlow(g, 0, 0, 9_000, true, 7);
        r.read(new DataInputStream(new ByteArrayInputStream(b.toByteArray())));
        for (long k : a.depth.keySet()) assertEquals(f.heat((int) (k >> 32), (int) k, 900), r.heat((int) (k >> 32), (int) k, 900));
        while (!r.ended()) r.step(100, Integer.MAX_VALUE, 9, a);
        assertEquals(run(new LavaFlow(g, 0, 0, 9_000, true, 7), g, 500).depth, a.depth);
        f.stop();
        for (int k = 0; k < 5; k++) f.step(333, Integer.MAX_VALUE, 9, (x, y, z) -> {});
        assertTrue(f.ended() && f.laid() <= 7 * 333 + LavaFlow.PORTION);
    }

    /** Ground that proves lower under lava already there: what comes later goes by the new height. */
    @Test
    void takesTheRealGround() {
        LavaFlow f = new LavaFlow(ground((x, z) -> 100, (x, z) -> Kind.OPEN), 0, 0, 5_000, true, 7);
        f.step(1, Integer.MAX_VALUE, 0, (x, y, z) -> assertEquals(101, y));
        f.rebase(0, 0, 90);
        f.step(1, Integer.MAX_VALUE, 0, (x, y, z) -> assertEquals(92, y));
    }
}
