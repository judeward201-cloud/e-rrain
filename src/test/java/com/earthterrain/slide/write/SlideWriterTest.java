package com.earthterrain.slide.write;

import static org.junit.jupiter.api.Assertions.*;

import com.earthterrain.slide.core.MudRun;
import com.earthterrain.slide.core.SlidePlan;
import com.earthterrain.slide.core.Slides;
import com.earthterrain.slide.core.Slope;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** G4.3.4, G4.3.5: a slide in blocks keeps the amount of ground, spares what must stay, waits for land and goes on after a restart. */
class SlideWriterTest {
    /** A hillside of columns that falls to the east into a valley. */
    private static final class World implements SlideGround {
        final Map<Long, Integer> tops = new HashMap<>();
        final Set<Long> away = new HashSet<>(), builds = new HashSet<>();
        long ground;
        int changed, trunks, worst;

        static long key(int x, int z) {
            return (long) x << 32 | z & 0xffffffffL;
        }

        static int land(int x) {
            return 100 + (int) Math.round(0.6 * Math.max(0, 150 - x));
        }

        void check(int x, int z) {
            assertTrue(ready(x >> 4, z >> 4), "asked for land that is not loaded");
        }

        @Override public boolean ready(int cx, int cz) { return !away.contains(key(cx, cz)); }

        @Override public int top(int x, int z) {
            check(x, z);
            return tops.getOrDefault(key(x, z), land(x));
        }

        @Override public boolean spared(int x, int z) {
            check(x, z);
            return builds.contains(key(x, z));
        }

        @Override public void sweep(int x, int z, boolean hard) { assertFalse(spared(x, z)); }

        private int to(int x, int z, int y) {
            assertFalse(spared(x, z), "a build was changed");
            int n = Math.abs(top(x, z) - y);
            ground += y - top(x, z);
            tops.put(key(x, z), y);
            changed += n;
            return n;
        }

        @Override public int cut(int x, int z, int y) { return to(x, z, y); }

        @Override public int fill(int x, int z, int y) { return to(x, z, y); }

        @Override public void churn(int x, int z) { assertFalse(spared(x, z)); }

        @Override public void trunk(int x, int z, boolean alongX) { trunks++; }

        @Override public int changed() {
            int n = changed;
            changed = 0;
            return n;
        }

        void house(int x0, int z0, int side) {
            for (int z = z0; z < z0 + side; z++) for (int x = x0; x < x0 + side; x++) builds.add(key(x, z));
        }
    }

    private static Slides.Slide slide() {
        List<Slides.Cell> cells = new ArrayList<>();
        for (int j = -1; j < 1; j++) for (int i = -1; i < 1; i++) cells.add(new Slides.Cell(i, j, new Slope(Slope.Kind.SOIL, 4, 0.6, 0.6, 0.5, 0.4, 2, 40, 1, 0)));
        return new Slides.Slide(cells, 32, Slides.Trigger.WATER, 0.9);
    }

    private static final SlidePlan PLAN = SlidePlan.of(slide(), (x, z) -> World.land(x), 512, 2);

    private static void finish(SlideWriter w, World world) {
        for (int t = 0; !w.over() && t < 20000 && !w.waits(); t++) {
            if (t % 10 == 0) w.next();
            int n = w.tick(1000, 4096);
            world.worst = Math.max(world.worst, n);
        }
    }

    @Test
    void theFilmEndsWhereTheRunEnds() {
        assertFalse(PLAN.atEdge);
        long sum = 0;
        for (byte b : PLAN.end) sum += b;
        assertEquals(0, sum);
        byte[] level = new byte[PLAN.end.length];
        for (SlidePlan.Frame f : PLAN.film) for (int k = 0; k < f.cells().length; k++) level[f.cells()[k]] = f.level()[k];
        int off = 0;
        for (int c = 0; c < level.length; c++) if (Math.abs(level[c] - PLAN.end[c]) > 1) off++;
        assertEquals(0, off, "the last picture is not the end");
        assertTrue(PLAN.film.stream().anyMatch(f -> { for (byte v : f.motion()) if (SlidePlan.speed(v) > 4) return true; return false; }), "nothing moves fast");
    }

    @Test
    void theGroundMovesAndNoneIsLost() {
        World world = new World();
        SlideWriter w = new SlideWriter(PLAN, world);
        finish(w, world);
        assertTrue(w.over());
        assertEquals(0, w.balance());
        assertEquals(0, world.ground);
        assertTrue(world.worst < 1000 + 4 * 24, "over the budget: " + world.worst);
        assertTrue(world.top(-10, 0) < World.land(-10) - 1, "no scar");
        int valley = 0;
        for (int z = -100; z < 100; z++) for (int x = 150; x < 300; x++) valley += world.top(x, z) - 100;
        assertTrue(valley > PLAN.broke / 4, "only " + valley + " blocks in the valley");
        assertTrue(world.trunks > 0);
    }

    @Test
    void aBuildThatAppearsInTheWayStaysAndTheGroundStillAddsUp() {
        World world = new World();
        world.house(150, -10, 20); // the plan knew nothing of it
        SlideWriter w = new SlideWriter(PLAN, world);
        finish(w, world);
        assertTrue(w.over());
        assertTrue(Math.abs(world.ground) <= 200, "off by " + world.ground);
        for (long k : world.builds) assertFalse(world.tops.containsKey(k));
    }

    @Test
    void landThatIsNotLoadedWaits() {
        World world = new World();
        for (int cz = -20; cz < 20; cz++) world.away.add(World.key(9, cz)); // x 144 to 159
        SlideWriter w = new SlideWriter(PLAN, world);
        finish(w, world);
        assertFalse(w.over());
        assertTrue(w.waits());
        world.away.clear();
        for (int t = 0; !w.over() && t < 5000; t++) w.tick(1000, 4096);
        assertTrue(w.over());
        assertEquals(0, world.ground);
    }

    @Test
    void itGoesOnAfterARestart() throws Exception {
        World world = new World();
        SlideWriter w = new SlideWriter(PLAN, world);
        for (int t = 0; t < 200; t++) {
            if (t % 10 == 0) w.next();
            w.tick(300, 4096);
        }
        assertTrue(w.moving());
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        w.write(new DataOutputStream(b));
        SlideWriter again = SlideWriter.read(new DataInputStream(new ByteArrayInputStream(b.toByteArray())), world);
        finish(again, world);
        assertTrue(again.over());
        assertEquals(0, world.ground);
        World whole = new World();
        finish(new SlideWriter(PLAN, whole), whole);
        int differs = 0;
        for (int z = -120; z < 120; z++) for (int x = -60; x < 380; x++) if (world.top(x, z) != whole.top(x, z)) differs++;
        assertEquals(0, differs, "ends otherwise than without the restart");
    }

    @Test
    void firmGroundStopsTheMud() {
        // A river across the valley and a house on the slope, which the plan does know.
        MudRun.Land land = new MudRun.Land() {
            @Override public int height(int x, int z) { return World.land(x); }

            @Override public boolean firm(int x, int z) { return x >= 170 && x < 180 || x >= 80 && x < 96 && z >= -8 && z < 8; }
        };
        SlidePlan p = SlidePlan.of(slide(), land, 512, 2);
        long sum = 0;
        for (int c = 0; c < p.end.length; c++) {
            int x = p.x0 + c % p.w * 2, z = p.z0 + c / p.w * 2;
            sum += p.end[c];
            if (land.firm(x, z) || x >= 170) assertFalse(p.end[c] != 0 || p.touched[c], "mud at " + x + ", " + z);
        }
        assertEquals(0, sum);
        for (SlidePlan.Frame f : p.film) for (int k = 0; k < f.cells().length; k++) assertFalse(land.firm(p.x0 + f.cells()[k] % p.w * 2, p.z0 + f.cells()[k] / p.w * 2) && f.level()[k] != 0);
    }
}
