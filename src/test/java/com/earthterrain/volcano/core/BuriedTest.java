package com.earthterrain.volcano.core;

import static org.junit.jupiter.api.Assertions.*;

import com.earthterrain.volcano.core.Buried.Kind;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class BuriedTest {
    /** Blocks by name; what is not there is air. */
    private static final class Blocks implements Buried.World {
        final Map<List<Integer>, String> at = new HashMap<>();

        String get(int x, int y, int z) { return at.getOrDefault(List.of(x, y, z), "air"); }

        void set(int x, int y, int z, String s) {
            if (s.equals("air")) at.remove(List.of(x, y, z)); else at.put(List.of(x, y, z), s);
        }

        public Kind kind(int x, int y, int z) {
            String s = get(x, y, z);
            return s.equals("air") ? Kind.AIR : s.startsWith("water") || s.equals("kelp") ? Kind.WATER : s.equals("tuff") || s.equals("blackstone") ? Kind.FILL
                    : s.equals("ash") || s.equals("snow") || s.equals("basalt") ? Kind.LOOSE : Kind.OTHER;
        }

        public String water(int x, int y, int z) { return kind(x, y, z) == Kind.WATER ? get(x, y, z) : null; }

        public void put(int x, int y, int z, String water) { set(x, y, z, water); }

        public void fill(int x, int y, int z, int by) { set(x, y, z, by == Buried.LAVA ? "blackstone" : "tuff"); }

        public void clear(int x, int y, int z) { set(x, y, z, "air"); }
    }

    private static final int CX = -3, CZ = 5;
    private static final StreamPlanTest.Water STREAM = (x, z) -> StreamPlanTest.river(5, 3).at(x + 100, z - 80);

    /** A stream with a waterfall in it (its last blocks fall in front of a step) and kelp. */
    private static Blocks world(StreamPlan p) {
        Blocks b = new Blocks();
        for (int c = 0; c < 256; c++) {
            int x = (CX << 4) + (c & 15), z = (CZ << 4) + (c >> 4);
            for (int y = 90; y <= (p.top[c] == 100 ? p.bed[c] : 100); y++) b.set(x, y, z, "stone");
            if (p.top[c] != 100) continue;
            for (int y = p.bed[c] + 1; y <= 100; y++) b.set(x, y, z, y == 98 && c % 7 == 0 ? "kelp" : "water");
            if (x % 16 == -1) for (int y = 101; y <= 104; y++) b.set(x, y, z, "water falling");
        }
        return b;
    }

    private static StreamPlan plan() {
        StreamPlan p = StreamPlanTest.plan(CX, CZ, STREAM, 0.5);
        for (int c = 0; c < 256; c++) if ((c & 15) == 15) p.fall[c] = 104;
        return p;
    }

    private static int fill(Buried b, StreamPlan p, Blocks w, int by, int since) {
        int n = 0;
        for (int c = 0; c < 256; c++) {
            if (p.top[c] != 100) continue;
            double days = by == Buried.LAVA ? p.lavaOpens(c) : p.flowOpens(c);
            if (b.fill(CX, CZ, c, p.bed[c], p.top[c], p.fall[c], by, since, since + (int) (days * Buried.DAY), by == Buried.LAVA ? 0 : p.pit(c), since + (int) (p.blast(c) * Buried.DAY), p.brook(c), w) > 0) n++;
        }
        return n;
    }

    private static Buried again(Buried b) {
        Buried r = Buried.fromBytes(b.toBytes());
        assertEquals(b, r);
        return r;
    }

    /** Where a volcano's top went (G4.1.1.12) no water comes back, neither into the air nor into the new wall; everywhere else it does, exactly. */
    @Test
    void noStreamComesBackWhereTheLandIsGone() {
        StreamPlan p = plan();
        Blocks before = world(p), w = world(p);
        Buried b = new Buried();
        fill(b, p, w, Buried.FLOW, 0);
        // The land falls away to the east: whole to x = 7, below that a slope.
        java.util.function.IntUnaryOperator cap = x -> x <= 7 ? Integer.MAX_VALUE : 100 - 2 * (x - 7);
        int gone = 0, kept = 0;
        for (int c = 0; c < 256; c++) {
            int i = c & 15, x = (CX << 4) + i, z = (CZ << 4) + (c >> 4), here = cap.applyAsInt(i), beside = Math.min(here, Math.min(cap.applyAsInt(i + 1), cap.applyAsInt(i - 1)));
            for (int y = 104; y > here; y--) w.set(x, y, z, "air");
            boolean had = b.has(c);
            b.lost(c, here, beside);
            assertEquals(had && i < 7, b.has(c), "column " + i);
            if (had) { if (i < 7) kept++; else gone++; }
        }
        assertTrue(gone > 5 && kept > 5, gone + " " + kept);
        Map<List<Integer>, String> cut = new HashMap<>(w.at);
        b = again(b);
        b.sync(CX, CZ, 10_000 * Buried.DAY, Integer.MAX_VALUE, w, c -> {});
        assertTrue(b.isEmpty());
        for (int c = 0; c < 256; c++) for (int y = 85; y <= 106; y++) {
            int i = c & 15, x = (CX << 4) + i, z = (CZ << 4) + (c >> 4);
            assertEquals(i < 7 ? before.get(x, y, z) : cut.getOrDefault(List.of(x, y, z), "air"), w.get(x, y, z), i + " " + y);
        }
    }

    /** Filled to the water's top and no higher, then opened bit by bit to exactly what was there, through restarts, whatever lies on it. */
    @Test
    void givesTheBedBackBlockForBlock() {
        StreamPlan p = plan();
        for (int by : new int[]{Buried.FLOW, Buried.LAVA}) {
            Blocks w = world(p);
            Map<List<Integer>, String> before = Map.copyOf(w.at);
            Buried b = new Buried();
            int n = fill(b, p, w, by, 500);
            assertTrue(n > 50);
            assertEquals(n, b.size());
            for (int c = 0; c < 256; c++) {
                int x = (CX << 4) + (c & 15), z = (CZ << 4) + (c >> 4);
                assertEquals(p.top[c] == 100 ? by == Buried.LAVA ? "blackstone" : "tuff" : "stone", w.get(x, 100, z));
                assertEquals("air", w.get(x, 101, z));
                if (p.top[c] == 100) { w.set(x, 101, z, "ash"); w.set(x, 102, z, by == Buried.LAVA ? "basalt" : "snow"); }
            }
            Map<List<Integer>, String> covered = Map.copyOf(w.at);
            int open = 0, days = by == Buried.LAVA ? 61 : 26;
            for (int day = 0; day <= days; day++) {
                if (day % 3 == 0) b = again(b);
                int now = 500 + day * Buried.DAY;
                while (b.sync(CX, CZ, now, 7, w, c -> {}) >= 7) { }
                assertTrue(b.next(now) > now);
                int wet = n - b.size();
                assertTrue(wet >= open);
                open = wet;
                if (day == (by == Buried.LAVA ? 9 : 1)) assertEquals(0, open);
                if (by == Buried.LAVA && day == 9) assertEquals(covered, w.at);
                if (day == (by == Buried.LAVA ? 22 : 5)) assertTrue(open > 0 && open < 0.6 * n, day + ": " + open + " of " + n);
            }
            assertTrue(b.isEmpty());
            assertEquals(Buried.NEVER, b.next(0));
            assertEquals(before, w.at);
        }
    }

    /** What a chunk that loads long after shows is what it would have come to day by day. */
    @Test
    void sameWhenLate() {
        StreamPlan p = plan();
        Blocks a = world(p), z = world(p);
        Buried day = new Buried(), late = new Buried();
        fill(day, p, a, Buried.FLOW, 0);
        fill(late, p, z, Buried.FLOW, 0);
        for (int t = 0; t <= 10 * Buried.DAY; t += 100) day.sync(CX, CZ, t, 100_000, a, c -> {});
        late.sync(CX, CZ, 10 * Buried.DAY, 100_000, z, c -> {});
        assertEquals(a.at, z.at);
        assertFalse(day.isEmpty());
    }

    @Test
    void leavesWhatPlayersBuiltAndTriesAgain() {
        StreamPlan p = plan();
        Blocks w = world(p);
        Buried b = new Buried();
        fill(b, p, w, Buried.FLOW, 0);
        int c = 0;
        while (p.top[c] != 100) c++;
        int x = (CX << 4) + (c & 15), z = (CZ << 4) + (c >> 4);
        w.set(x, 101, z, "planks");
        b.sync(CX, CZ, 30 * Buried.DAY, 100_000, w, k -> {});
        assertEquals(1, b.size());
        assertEquals("planks", w.get(x, 101, z));
        assertEquals("tuff", w.get(x, 100, z));
        w.set(x, 101, z, "air");
        assertEquals(30 * Buried.DAY + Buried.RETRY, b.next(30 * Buried.DAY));
        b.sync(CX, CZ, 30 * Buried.DAY + Buried.RETRY, 100_000, w, k -> {});
        assertTrue(b.isEmpty());
        assertEquals("water", w.get(x, 100, z));
    }

    /** Not where the bed has been changed: a column somebody closed is no water. */
    @Test
    void onlyTheLandsOwnWater() {
        StreamPlan p = plan();
        Blocks w = world(p);
        int c = 0;
        while (p.top[c] != 100) c++;
        int x = (CX << 4) + (c & 15), z = (CZ << 4) + (c >> 4);
        w.set(x, 100, z, "planks");
        Map<List<Integer>, String> before = Map.copyOf(w.at);
        assertEquals(0, new Buried().fill(CX, CZ, c, p.bed[c], p.top[c], p.fall[c], Buried.FLOW, 0, 900, 0, 0, true, w));
        assertEquals(before, w.at);
    }

    /** Lava over a buried stream: it opens as lava does, and to the same bed. A flow over lava does not make it softer. */
    @Test
    void lavaOverAFlow() {
        StreamPlan p = plan();
        Blocks w = world(p);
        Map<List<Integer>, String> before = Map.copyOf(w.at);
        Buried b = new Buried();
        int n = fill(b, p, w, Buried.FLOW, 0), now = 4 * Buried.DAY;
        b.sync(CX, CZ, now, 100_000, w, c -> {});
        assertTrue(b.size() < n);
        fill(b, p, w, Buried.LAVA, now);
        assertEquals(n, b.size());
        fill(b, p, w, Buried.FLOW, now + Buried.DAY);
        b.sync(CX, CZ, now + 9 * Buried.DAY, 100_000, w, c -> {});
        assertEquals(n, b.size());
        b.sync(CX, CZ, now + 61 * Buried.DAY, 100_000, w, c -> {});
        assertEquals(before, w.at);
    }

    /** New land at a wide shore steams a while and is then forgotten. */
    @Test
    void mudIsSofterThanAFlowAndDoesNotSteam() {
        StreamPlan p = plan();
        Blocks w = world(p), was = world(p);
        Buried b = new Buried();
        for (int c = 0; c < 256; c++) if (p.top[c] == 100) b.fill(CX, CZ, c, p.bed[c], p.top[c], p.fall[c], Buried.MUD, 0, 3 * Buried.DAY, 0, 0, p.brook(c), w);
        assertTrue(b.size() > 0);
        b.steam(10, (c, y, s) -> fail("mud steams"));
        b = again(b);
        b.sync(CX, CZ, 3 * Buried.DAY, Integer.MAX_VALUE, w, c -> { });
        assertTrue(b.isEmpty());
        assertEquals(was.at, w.at);
        // Over a stream a hot flow has filled it changes nothing: that opens when it would have.
        fill(b, p, w, Buried.FLOW, 0);
        int next = b.next(1);
        for (int c = 0; c < 256; c++) if (p.top[c] == 100) b.fill(CX, CZ, c, p.bed[c], p.top[c], p.fall[c], Buried.MUD, 1, 1 + Buried.DAY / 2, 0, 0, p.brook(c), w);
        b.sync(CX, CZ, 1 + Buried.DAY / 2, Integer.MAX_VALUE, w, c -> { });
        assertTrue(b.next(1) >= Math.min(next, 2 * Buried.DAY) && !b.isEmpty());
    }

    @Test
    void newLandStays() {
        StreamPlan p = plan();
        Blocks w = world(p);
        Buried b = new Buried();
        for (int c = 0; c < 256; c++) if (p.top[c] == 100) b.fill(CX, CZ, c, p.bed[c], p.top[c], p.fall[c], Buried.LAVA, 0, Buried.NEVER, 0, 0, false, w);
        Map<List<Integer>, String> filled = Map.copyOf(w.at);
        int[] steam = {0, 0};
        b.steam(10, (c, y, s) -> { steam[0]++; assertEquals(100, y); assertTrue(s > 0.9 && s <= 1); });
        b.steam(Buried.HISSES, (c, y, s) -> steam[1]++);
        assertTrue(steam[0] > 0 && steam[0] <= 16);
        assertEquals(0, steam[1]);
        assertEquals(Buried.HISSES, b.next(0));
        b.sync(CX, CZ, Buried.HISSES, 100_000, w, c -> {});
        assertTrue(b.isEmpty());
        assertEquals(filled, w.at);
    }

    @Test
    void steamPuffsRiseAndFade() {
        Plume.Puff a = new Plume.Puff();
        for (int i = 0; i < SteamPuffs.PUFFS; i++) for (int t = 0; t < 400; t++) {
            SteamPuffs.puff(i, t, 10, 64, -20, 1, 0.02, 0.01, a);
            assertTrue(a.y >= 64 && a.y < 64 + 34 && a.alpha >= 0 && a.alpha <= 0.7 && Math.abs(a.x - 10) < 6, a.y + " " + a.alpha + " " + a.x);
            if (a.age > 0.97) assertTrue(a.alpha < 0.05);
        }
    }
}
