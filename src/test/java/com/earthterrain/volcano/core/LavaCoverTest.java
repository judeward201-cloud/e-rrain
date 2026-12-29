package com.earthterrain.volcano.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class LavaCoverTest {
    /** Real ground: a slope down to the east, 3 lower than the flow thinks from x = 32 on; a spared build at x 20 to 22. */
    private static int real(int x) {
        return 200 - Math.floorDiv(x, 5) - (x >= 32 ? 3 : 0);
    }

    private static final Ground THOUGHT = new Ground() {
        public Kind kind(int x, int z) { return Kind.OPEN; }
        public int height(int x, int z) { return 200 - Math.floorDiv(x, 5); }
    };

    /** The world: heat of the lava blocks per place. */
    private static final class World implements LavaCover.Blocks {
        final Map<List<Integer>, Integer> lava = new HashMap<>();
        final Set<List<Integer>> opened = new HashSet<>();
        int changes;

        public int open(int x, int z) {
            assertTrue(opened.add(List.of(x, z)), "opened twice");
            return x >= 20 && x <= 22 ? LavaCover.BLOCKED : real(x);
        }

        public void lay(int x, int y, int z, int heat) {
            assertNull(lava.put(List.of(x, y, z), heat), "laid twice");
            assertTrue(y == real(x) + 1 || lava.containsKey(List.of(x, y - 1, z)), "in the air");
            changes++;
        }

        public void turn(int x, int y, int z, int heat, boolean top) {
            Integer was = lava.put(List.of(x, y, z), heat);
            assertNotNull(was);
            assertNotEquals(was, heat);
            assertTrue(!top || !lava.containsKey(List.of(x, y + 1, z)));
            changes++;
        }
    }

    /** Brings all chunks but some up to the flow; closes those that are done. */
    private static void sync(LavaFlow f, Map<Long, LavaCover> covers, World w, int now, int budget, long except) {
        for (long k : Set.copyOf(f.chunks())) {
            if (k == except) continue;
            LavaCover c = LavaCover.fromBytes(covers.computeIfAbsent(k, o -> new LavaCover(3)).toBytes()); // as if saved in between
            covers.put(k, c);
            int cx = (int) k, cz = (int) (k >> 32), before = w.changes;
            assertTrue(c.sync(f, cx, cz, now, budget, w) < budget + 30);
            assertTrue(w.changes - before < budget + 30);
            if (f.ended() && c.close(f, cx, cz)) f.drop(k);
        }
    }

    @Test
    void worldFollowsTheFlowAndTurnsToRock() {
        LavaFlow f = new LavaFlow(THOUGHT, 0, 0, 9_000, true, 7);
        Map<Long, LavaCover> covers = new HashMap<>();
        World w = new World();
        long late = PyroFlow.key(2, 0);
        int now = 0;
        for (; !f.ended(); now += 20) {
            f.step(100, now * 10, now, (x, y, z) -> {});
            sync(f, covers, w, now, 200, late);
        }
        for (int k = 0; k < 20; k++) sync(f, covers, w, now, 200, late);
        int hot = 0;
        for (var e : w.lava.entrySet()) {
            int x = e.getKey().get(0), y = e.getKey().get(1), z = e.getKey().get(2);
            assertFalse(x >= 20 && x <= 22);
            assertTrue(y <= real(x) + f.depth(x, z));
            assertEquals(y > real(x) + f.depth(x, z) - LavaCover.GLOWS ? f.heat(x, z, now) : 0, e.getValue());
            if (e.getValue() > 0) hot++;
        }
        assertTrue(hot > 1000, "hot " + hot);
        assertTrue(w.lava.keySet().stream().noneMatch(p -> p.get(0) >> 4 == 2 && p.get(2) >> 4 == 0));

        // All cold: every chunk but the one that was away is closed; it is caught up when it comes, in rock only.
        int in = f.laid();
        now += LavaFlow.COLD;
        for (int k = 0; k < 20; k++) sync(f, covers, w, now, 200, late);
        assertEquals(Set.of(late), f.chunks());
        assertTrue(w.lava.values().stream().allMatch(h -> h == LavaFlow.ROCK));
        World before = w;
        w = new World();
        w.opened.addAll(before.opened);
        for (int k = 0; k < 20; k++) sync(f, covers, w, now, 200, 0);
        assertTrue(f.chunks().isEmpty());
        assertTrue(w.lava.size() > 100 && w.lava.values().stream().allMatch(h -> h == LavaFlow.ROCK));
        assertEquals(w.lava.size(), w.changes);
        assertTrue(before.lava.size() + w.lava.size() <= in);
        assertEquals(8, covers.get(late).toBytes().length);
    }
}
