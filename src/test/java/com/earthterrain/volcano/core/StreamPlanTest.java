package com.earthterrain.volcano.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class StreamPlanTest {
    /** Depth of the water at a place, 0 on dry land; negative: of a lake. */
    interface Water {
        int at(int x, int z);
    }

    static StreamPlan plan(int cx, int cz, Water w, double rain) {
        StreamPlan.Land l = new StreamPlan.Land();
        for (int k = 0; k < l.top.length; k++) {
            int d = w.at((cx << 4) - StreamPlan.MARGIN + k % StreamPlan.SIDE, (cz << 4) - StreamPlan.MARGIN + k / StreamPlan.SIDE);
            l.bed[k] = 100 - Math.abs(d);
            l.top[k] = d == 0 ? Integer.MIN_VALUE : 100;
            l.fall[k] = Integer.MIN_VALUE;
            l.river[k] = d > 0;
        }
        return new StreamPlan(cx, cz, l, rain);
    }

    /** A winding river so many blocks wide, along x. */
    static Water river(int wide, int deep) {
        return (x, z) -> {
            double off = z - 8 - 10 * Math.sin(x / 25.0) + wide / 2.0;
            return off >= 0 && off < wide ? deep : 0;
        };
    }

    private static int column(int x, int z) {
        return (z & 15) << 4 | x & 15;
    }

    /** Plans of 8 x 4 chunks round the river. */
    private static Map<Long, StreamPlan> plans(Water w, double rain) {
        Map<Long, StreamPlan> out = new HashMap<>();
        for (int cz = -2; cz < 2; cz++) for (int cx = 0; cx < 8; cx++) out.put(PyroFlow.key(cx, cz), plan(cx, cz, w, rain));
        return out;
    }

    @Test
    void narrowStreamsAreClosedAndWideWaterIsNot() {
        for (int wide = 1; wide <= 24; wide++) {
            int small = 0, middle = 0, lava = 0, all = 0;
            Water w = river(wide, 3);
            for (var e : plans(w, 0.5).entrySet()) for (int c = 0; c < 256; c++) {
                int x = ((int) (long) e.getKey() << 4) + (c & 15), z = ((int) (e.getKey() >> 32) << 4) + (c >> 4);
                StreamPlan p = e.getValue();
                assertFalse(p.flowFills(c, 19));
                if (w.at(x, z) == 0) {
                    assertFalse(p.flowFills(c, 3000) || p.lavaFills(c));
                    continue;
                }
                all++;
                if (p.flowFills(c, 30)) small++;
                if (p.flowFills(c, 100)) middle++;
                if (p.lavaFills(c)) lava++;
            }
            if (wide <= 5) assertTrue(small == all && lava == all, wide + " wide: " + small + ", " + lava + " of " + all);
            if (wide <= 12) assertEquals(all, middle, wide + " wide");
            if (wide >= 17) assertTrue(middle < 0.6 * all && middle > 0 && lava < 0.6 * all && lava > 0, wide + " wide: " + middle + ", " + lava + " of " + all);
        }
    }

    /** Two lakes with a neck between them, and a wide river that narrows: hot rock never closes them from shore to shore. */
    @Test
    void newLandNeverMakesADam() {
        for (int neck = 2; neck < 14; neck++) {
            int n = neck;
            Water w = (x, z) -> Math.hypot(x - 30, z) < 26 || Math.hypot(x - 98, z) < 26 || Math.abs(z) < n / 2.0 && x > 30 && x < 98 ? -4 : 0;
            Set<Long> open = new HashSet<>();
            int filled = 0;
            for (var e : plans(w, 0.5).entrySet()) for (int c = 0; c < 256; c++) {
                StreamPlan p = e.getValue();
                if (p.top[c] != 100) continue;
                if (p.flowFills(c, 3000) || p.lavaFills(c)) filled++;
                else open.add(PyroFlow.key(((int) (long) e.getKey() << 4) + (c & 15), ((int) (e.getKey() >> 32) << 4) + (c >> 4)));
            }
            assertTrue(filled > 100);
            ArrayDeque<Long> todo = new ArrayDeque<>(Set.of(PyroFlow.key(30, 0)));
            Set<Long> seen = new HashSet<>(todo);
            while (!todo.isEmpty()) {
                long k = todo.poll();
                int x = (int) k, z = (int) (k >> 32);
                for (long q : new long[]{PyroFlow.key(x + 1, z), PyroFlow.key(x - 1, z), PyroFlow.key(x, z + 1), PyroFlow.key(x, z - 1)}) if (open.contains(q) && seen.add(q)) todo.add(q);
            }
            assertTrue(seen.contains(PyroFlow.key(98, 0)), "a dam in a neck " + neck + " wide");
        }
    }

    @Test
    void lakesStayOpenButForTheirShore() {
        Water lake = (x, z) -> Math.hypot(x - 40, z) < 30 ? -4 : 0, pond = (x, z) -> Math.hypot(x - 40, z) < 3 ? -2 : 0;
        for (var e : plans(lake, 0.5).entrySet()) for (int c = 0; c < 256; c++) {
            int x = ((int) (long) e.getKey() << 4) + (c & 15), z = ((int) (e.getKey() >> 32) << 4) + (c >> 4);
            if (Math.hypot(x - 40, z) < 20) assertFalse(e.getValue().flowFills(c, 3000) || e.getValue().lavaFills(c));
        }
        int open = 0;
        for (var e : plans(pond, 0.5).entrySet()) for (int c = 0; c < 256; c++) if (e.getValue().top[c] == 100 && !e.getValue().flowFills(c, 3000)) open++;
        assertTrue(open > 8, "a pond is no stream: " + open);
    }

    /** The brook that comes back first is one band without gaps, joined at the sides, 1 to 3 wide, over chunk borders too. */
    @Test
    void brookIsWhole() {
        for (int wide : new int[]{2, 3, 4, 6, 9, 14}) {
            Set<Long> brook = new HashSet<>();
            for (var e : plans(river(wide, 3), 0.5).entrySet()) for (int c = 0; c < 256; c++) if (e.getValue().brook(c) && e.getValue().top[c] == 100)
                brook.add(PyroFlow.key(((int) (long) e.getKey() << 4) + (c & 15), ((int) (e.getKey() >> 32) << 4) + (c >> 4)));
            assertTrue(brook.size() < 128 * 3.2, wide + " wide: " + brook.size());
            ArrayDeque<Long> todo = new ArrayDeque<>();
            for (long k : brook) if ((int) k == 0) { todo.add(k); break; }
            Set<Long> seen = new HashSet<>(todo);
            int east = 0;
            while (!todo.isEmpty()) {
                long k = todo.poll();
                int x = (int) k, z = (int) (k >> 32);
                east = Math.max(east, x);
                for (long n : new long[]{PyroFlow.key(x + 1, z), PyroFlow.key(x - 1, z), PyroFlow.key(x, z + 1), PyroFlow.key(x, z - 1)}) if (brook.contains(n) && seen.add(n)) todo.add(n);
            }
            assertEquals(127, east, wide + " wide: the brook ends");
        }
    }

    @Test
    void comesBackAsPlanned() {
        for (double rain : new double[]{0.1, 0.5, 0.9}) {
            double brookFrom = 1e9, brookTo = 0, all = 0, notch = 0, lava = 0;
            for (StreamPlan p : plans(river(6, 3), rain).values()) for (int c = 0; c < 256; c++) {
                if (p.top[c] != 100) continue;
                double f = p.flowOpens(c), l = p.lavaOpens(c);
                all = Math.max(all, f);
                lava = Math.max(lava, l);
                if (!p.brook(c)) { assertTrue(l > 14); continue; }
                brookFrom = Math.min(brookFrom, f);
                brookTo = Math.max(brookTo, f);
                notch = Math.max(notch, l);
                assertTrue(l >= 10 && l <= 31);
            }
            double speed = Math.max(0.5, rain / 0.5);
            assertEquals(2 / speed, brookFrom, 0.1);
            assertEquals(2.5 / speed, brookTo, 0.1);
            assertTrue(all > 15 / speed && all <= 25.01 / speed, "all after " + all);
            assertTrue(lava > 40 && lava <= 60.01 && notch <= 31, "lava " + notch + ", " + lava);
        }
        // New land lava makes at a wide shore stays.
        for (StreamPlan p : plans(river(30, 3), 0.5).values()) for (int c = 0; c < 256; c++) if (p.lavaFills(c)) assertTrue(Double.isInfinite(p.lavaOpens(c)));
    }

    /** A few pits 3 to 9 wide, only in the fill, that reach over chunk borders without a step. */
    @Test
    void pits() {
        Water w = river(8, 4);
        Map<Long, StreamPlan> plans = plans(w, 0.5);
        int columns = 0, water = 0, deep = 0;
        for (var e : plans.entrySet()) for (int c = 0; c < 256; c++) {
            StreamPlan p = e.getValue();
            if (p.top[c] == 100) water++;
            if (p.pit(c) == 0) continue;
            assertTrue(p.flowFills(c, 100) && p.pit(c) <= 4);
            columns++;
            deep = Math.max(deep, p.pit(c));
            int x = ((int) (long) e.getKey() << 4) + (c & 15), z = ((int) (e.getKey() >> 32) << 4) + (c >> 4);
            StreamPlan q = plans.get(PyroFlow.key(x + 1 >> 4, z >> 4));
            if (q != null && w.at(x + 1, z) > 0) assertTrue(p.pit(c) - q.pit(column(x + 1, z)) <= 3, "cut off at " + x + "," + z);
        }
        assertTrue(columns > 30 && columns < water / 2 && deep >= 3, columns + " of " + water + ", " + deep + " deep");
    }
}
