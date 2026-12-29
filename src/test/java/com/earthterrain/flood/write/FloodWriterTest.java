package com.earthterrain.flood.write;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class FloodWriterTest {
    private static final int POND = -2; // closed to the writer; told apart here to see that it stays
    private static final int WALL = -1;

    /** Flat ground: solid below 64, air above. */
    private static final class World implements FloodCells {
        final Map<List<Integer>, Integer> blocks = new HashMap<>();
        final Set<List<Integer>> loaded = new HashSet<>(List.of(List.of(0, 0)));
        int changes;

        int raw(int x, int y, int z) {
            return blocks.getOrDefault(List.of(x, y, z), y < 64 ? WALL : OPEN);
        }

        void set(int x, int y, int z, int what) {
            blocks.put(List.of(x, y, z), what);
        }

        @Override
        public int get(int x, int y, int z) {
            return ready(x >> 4, z >> 4) ? Math.max(CLOSED, raw(x, y, z)) : CLOSED;
        }

        @Override
        public void put(int x, int y, int z, int eighths) {
            assertTrue(get(x, y, z) >= 0, "only air and flood water are changed");
            assertNotEquals(eighths, get(x, y, z), "no change for nothing");
            set(x, y, z, eighths);
            changes++;
        }

        @Override
        public int skyFrom(int x, int z) {
            int y = 100;
            while (raw(x, y - 1, z) == OPEN) y--;
            return y;
        }

        @Override
        public boolean ready(int cx, int cz) {
            return loaded.contains(List.of(cx, cz));
        }

        /** Everything that is not flood water. */
        Map<List<Integer>, Integer> own() {
            Map<List<Integer>, Integer> m = new HashMap<>(blocks);
            m.values().removeIf(v -> v >= 0);
            return m;
        }

        long flooded() {
            return blocks.values().stream().filter(v -> v > 0).count();
        }
    }

    /** A flat flood over the ground at 64. */
    private static final class Water implements FloodWater {
        double depth;

        @Override
        public double depth(int x, int z) {
            return depth;
        }

        @Override
        public double ground(int x, int z) {
            return 64;
        }
    }

    private World world;
    private Water water;
    private FloodWriter writer;

    @BeforeEach
    void start() {
        world = new World();
        water = new Water();
        writer = new FloodWriter(world, water);
        writer.load(0, 0);
    }

    private void settle() {
        for (int i = 0; i < 60; i++) writer.tick(100_000, 256);
        assertEquals(0, writer.tick(100_000, 1024), "at rest");
    }

    @Test
    void showsTheDepthAndTakesItAllAway() {
        water.depth = 2.5;
        settle();
        for (int x = 0; x < 16; x++) {
            assertEquals(8, world.raw(x, 64, 5));
            assertEquals(8, world.raw(x, 65, 5));
            assertEquals(4, world.raw(x, 66, 5));
            assertEquals(0, world.raw(x, 67, 5));
        }
        water.depth = 0.05;
        settle();
        assertEquals(1, world.raw(3, 64, 3), "a film shows");
        assertEquals(256, world.flooded());
        water.depth = Double.NaN;
        settle();
        assertEquals(0, world.flooded());
        assertTrue(writer.dry());
    }

    @Test
    void keepsToTheBudgetAndSinksFromTheTop() {
        water.depth = 3;
        int ticks = 0;
        for (int n; (n = writer.tick(50, 4096)) > 0; ticks++) assertTrue(n <= 50);
        assertEquals(3 * 256, world.changes);
        assertEquals(16, ticks);
        water.depth = 0;
        for (int i = 0; i < 40 && !writer.dry(); i++) {
            writer.tick(7, 4096);
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    for (int y = 65; y < 67; y++) assertFalse(world.raw(x, y, z) > 0 && world.raw(x, y - 1, z) == 0, "no water left hanging");
                }
            }
        }
        writer.tick(10_000, 4096);
        assertEquals(0, world.flooded());
    }

    @Test
    void neverTouchesBuildsPondsOrWaterPlacedMeanwhile() {
        Random r = new Random(3);
        for (int i = 0; i < 300; i++) world.set(r.nextInt(16), 60 + r.nextInt(9), r.nextInt(16), r.nextBoolean() ? POND : WALL);
        Map<List<Integer>, Integer> before = world.own();
        for (int i = 0; i < 400; i++) {
            if (i % 20 == 0) water.depth = Math.max(0, r.nextDouble() * 6 - 1);
            writer.tick(r.nextInt(60), 300);
        }
        assertEquals(before, world.own());
        water.depth = 4;
        settle();
        // A player empties a bucket into the flood, builds, and scoops some up.
        world.set(2, 65, 2, POND);
        world.set(3, 65, 2, WALL);
        world.set(4, 67, 2, FloodCells.OPEN);
        before = world.own();
        writer.tick(100_000, 4096);
        water.depth = 0;
        settle();
        assertEquals(before, world.own());
        assertEquals(0, world.flooded());
        assertTrue(writer.dry());
    }

    @Test
    void entersThroughADoorButNotAClosedRoom() {
        for (int x = 4; x <= 10; x++) {
            for (int z = 4; z <= 10; z++) {
                for (int y = 64; y <= 67; y++) if (x == 4 || x == 10 || z == 4 || z == 10 || y == 67) world.set(x, y, z, WALL);
            }
        }
        for (int y = 61; y < 64; y++) world.set(7, y, 7, FloodCells.OPEN); // a cellar shaft
        for (int y = 40; y < 64; y++) world.set(1, y, 1, FloodCells.OPEN); // a hole into a cave
        water.depth = 2;
        settle();
        for (int y = 61; y < 67; y++) assertEquals(0, world.raw(7, y, 7), "closed room");
        assertEquals(8, world.raw(1, 64 - FloodWriter.BELOW, 1));
        assertEquals(0, world.raw(1, 63 - FloodWriter.BELOW, 1), "not down into the cave");
        world.set(4, 64, 7, FloodCells.OPEN);
        world.set(4, 65, 7, FloodCells.OPEN);
        settle();
        for (int y = 61; y < 66; y++) assertEquals(8, world.raw(7, y, 7), "through the door and down the shaft");
        assertEquals(0, world.raw(7, 66, 7), "not over the flood's own height");
        water.depth = 0;
        settle();
        assertEquals(0, world.flooded());
    }

    @Test
    void carriesOnAfterUnloadAndRestart() {
        water.depth = 2;
        writer.tick(300, 4096); // stopped halfway
        world.loaded.clear();
        writer.unload(0, 0);
        water.depth = 0;
        assertEquals(0, writer.tick(1000, 4096));
        assertEquals(300, world.flooded(), "waits in the unloaded chunk");
        // The game starts again: nothing is left but the blocks.
        world.loaded.add(List.of(0, 0));
        writer = new FloodWriter(world, water);
        writer.load(0, 0);
        world.blocks.forEach((p, v) -> {
            if (v > 0) writer.found(p.get(0), p.get(1), p.get(2));
        });
        assertFalse(writer.dry());
        settle();
        assertEquals(0, world.flooded());
        assertTrue(writer.dry());
    }

    @Test
    void waitsForAChunkThatIsNotReady() {
        water.depth = 1;
        settle();
        world.loaded.clear();
        water.depth = 0;
        assertEquals(0, writer.tick(1000, 4096));
        assertFalse(writer.dry(), "what it holds is not forgotten");
        world.loaded.add(List.of(0, 0));
        settle();
        assertEquals(0, world.flooded());
    }

    @Test
    void ripplesCostNothing() {
        water.depth = 1.5;
        settle();
        int before = world.changes;
        for (int i = 0; i < 20; i++) {
            water.depth = 1.5 + 0.07 * Math.sin(i);
            writer.tick(1000, 256);
        }
        assertEquals(before, world.changes);
    }

    @Test
    void takesLeftoversAwayWithoutAFloodAndThenRests() {
        water.depth = 2;
        settle();
        writer.show(null);
        assertFalse(writer.idle());
        for (int i = 0; i < 100 && !writer.idle(); i++) assertTrue(writer.tick(50, 4096) <= 50);
        assertEquals(0, world.flooded());
        assertTrue(writer.idle(), "it forgets chunks without flood water");

        // A chunk with flood water in it loads while no flood runs.
        world.set(3, 70, 3, 5);
        writer.load(0, 0);
        writer.found(3, 70, 3);
        writer.tick(1500, 4096);
        writer.tick(1500, 4096);
        assertEquals(0, world.flooded());
        assertTrue(writer.idle());

        writer.show(water);
        writer.load(0, 0);
        settle();
        assertEquals(512, world.flooded(), "and it writes again when there is a flood");
    }
}
