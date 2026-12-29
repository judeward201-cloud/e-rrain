package com.earthterrain.weather.core;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.earthterrain.weather.core.WeatherGrids.Player;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Weather for several players (G2.1.29). */
class WeatherGridsTest {
    static final double STEP = 2 / Season.DAY_SECONDS, START = 24;
    static final WeatherGrids.Ready YES = (a, b, c, d) -> true;

    private static WeatherGrids grids(long seed) {
        return new WeatherGrids(AtmosphereGridTest.COAST, WeatherSettings.DEFAULT, WeatherSettings.BACKGROUND, seed);
    }

    private static Player at(String id, int x, int z) {
        return new Player(id, x, z);
    }

    private static void run(WeatherGrids w, int steps, Player... p) {
        for (int i = 0; i < steps; i++) {
            assertTrue(w.update(List.of(p), START, YES));
            w.step(w.day() + STEP);
        }
    }

    private static AtmosphereGrid.Low low(WeatherGrids w, double x, double z) {
        AtmosphereGrid.Low l = new AtmosphereGrid.Low(x, z, 20, 6144, false);
        w.backgroundAt(x, z).lows.add(l);
        return l;
    }

    /** Every cell that two grids share reads the same in both; returns how many are shared. */
    private static int assertAgree(List<AtmosphereGrid> gs) {
        int shared = 0;
        for (AtmosphereGrid a : gs) for (AtmosphereGrid b : gs) {
            if (a == b) continue;
            for (int k = 0; k < a.n * a.n; k++) {
                int o = b.cellAt(a.originX + (k % a.n + 0.5) * a.cs, a.originZ + (k / a.n + 0.5) * a.cs);
                if (o < 0) continue;
                shared++;
                assertEquals(a.t[k], b.t[o], 1e-3);
                assertEquals(a.u[k], b.u[o], 1e-3);
                assertEquals(a.precip[k], b.precip[o], 1e-3);
                assertEquals(a.ptype[k], b.ptype[o]);
            }
        }
        return shared;
    }

    @Test
    void onePlayerGetsTheSameWeatherAsBefore() {
        WeatherWorld one = new WeatherWorld(AtmosphereGridTest.COAST, 300, -700, 5, START);
        WeatherGrids w = grids(5);
        // Walks 9 km with a few time jumps, then teleports 40 km away.
        double day = START;
        for (int i = 0; i < 500; i++) {
            int x = i < 430 ? 300 + i * 21 : 49_000, z = -700 - i * 6;
            if (i > 0) one.recentre(x, z);
            w.update(List.of(at("a", x, z)), START, YES);
            day += i % 70 == 69 ? 0.1 : STEP;
            one.step(day);
            w.step(day);
        }
        assertEquals(1, w.actives().size());
        for (AtmosphereGrid[] p : new AtmosphereGrid[][] {{one.active, w.actives().get(0)}, {one.background, w.backgrounds().get(0)}}) {
            assertEquals(p[0].originX, p[1].originX);
            assertEquals(p[0].originZ, p[1].originZ);
            assertArrayEquals(p[0].t, p[1].t);
            assertArrayEquals(p[0].p, p[1].p);
            assertArrayEquals(p[0].precip, p[1].precip);
            assertArrayEquals(p[0].snow, p[1].snow);
            assertEquals(p[0].lows.size(), p[1].lows.size());
        }
        assertEquals(1, w.stepEvery());
    }

    private static void assertSameWeather(WeatherWorld one, WeatherGrids w) {
        assertEquals(1, w.actives().size());
        assertEquals(1, w.backgrounds().size());
        for (AtmosphereGrid[] p : new AtmosphereGrid[][] {{one.active, w.actives().get(0)}, {one.background, w.backgrounds().get(0)}}) {
            assertEquals(p[0].originX, p[1].originX);
            assertEquals(p[0].originZ, p[1].originZ);
            assertEquals(p[0].day, p[1].day);
            assertArrayEquals(p[0].t, p[1].t);
            assertArrayEquals(p[0].q, p[1].q);
            assertArrayEquals(p[0].u, p[1].u);
            assertArrayEquals(p[0].cover, p[1].cover);
            assertArrayEquals(p[0].precip, p[1].precip);
            assertArrayEquals(p[0].snow, p[1].snow);
        }
    }

    /** Everything the game reads is the same for one player as it was with the single pair (G2.1.29.2). */
    private static void assertSameReadings(WeatherWorld one, WeatherGrids w, double x, double z) {
        CloudField c = CloudField.sample(one.active, one.background, x, z), d = CloudField.sample(w.view(x, z, 8192), x, z);
        assertEquals(c.originX, d.originX);
        assertEquals(c.windU, d.windU);
        assertArrayEquals(c.cover, d.cover);
        assertArrayEquals(c.rain, d.rain);
        assertArrayEquals(c.instab, d.instab);
        assertArrayEquals(c.base, d.base);
        for (int range : Radar.RANGES) {
            Radar a = Radar.sample(one.active, one.background, (int) x, (int) z, range);
            Radar b = Radar.sample(w.view(x, z, range), w.backgroundNear(x, z), (int) x, (int) z, range);
            assertArrayEquals(a.precip, b.precip);
            assertArrayEquals(a.cover, b.cover);
            assertArrayEquals(a.water, b.water);
            assertEquals(a.lows.size(), b.lows.size());
        }
        SurfaceWeather.Snapshot s = new SurfaceWeather.Snapshot(one.active);
        SurfaceWeather.Snapshots t = new SurfaceWeather.Snapshots(w.actives());
        for (int dx = -6000; dx <= 6000; dx += 371) {
            assertEquals(s.at(x + dx, 10, z + dx / 2.0), t.at(x + dx, 10, z + dx / 2.0));
            assertEquals(s.windAt(x + dx, 90, z - dx), t.windAt(x + dx, 90, z - dx));
        }
        assertEquals(one.active.sampleAt(one.active.t, x, z), w.activeNear(x, z).sampleAt(w.activeNear(x, z).t, x, z));
    }

    /** The game's update for one player against what it did before, with a wait for terrain after a teleport. */
    @Test
    void theGameGivesOnePlayerTheSameAsBefore() {
        WeatherWorld one = null;
        WeatherGrids w = grids(5);
        double day = START;
        for (int i = 0; i < 1200; i++) {
            int x = i < 700 ? 300 + i * 9 : 30_000, z = -700 - i * 3;
            boolean terrain = i < 700 || i > 730;
            day += i % 300 == 299 ? 0.2 : STEP;
            if (one == null) one = new WeatherWorld(AtmosphereGridTest.COAST, x, z, 5, day);
            else {
                if (terrain) one.recentre(x, z);
                one.step(day);
            }
            assertEquals(terrain, w.advance(List.of(at("a", x, z)), day, (a, b, c, d) -> terrain));
            if (i == 400) { one.addStorm(x, z); assertTrue(w.addStorm(x, z)); }
            if (i % 100 == 0 || i == 720 || i == 731) {
                assertSameWeather(one, w);
                assertSameReadings(one, w, x + 0.3, z + 0.7);
            }
        }
        assertSameWeather(one, w);
    }

    /** A world saved before G2.1.29 goes on exactly as it would have. */
    @Test
    void anOldSaveGoesOnTheSame(@TempDir Path dir) throws IOException {
        Path f = dir.resolve("weather.dat");
        WeatherWorld one = new WeatherWorld(AtmosphereGridTest.COAST, 0, 0, 5, START);
        for (int i = 0; i < 200; i++) one.step(one.active.day + STEP);
        WeatherSave.write(f, one, 2);
        WeatherWorld old = WeatherSave.read(f, AtmosphereGridTest.COAST, WeatherSettings.DEFAULT, WeatherSettings.BACKGROUND, 9);
        WeatherGrids w = grids(9);
        WeatherSave.read(f, w);
        double day = old.active.day + 0.3;
        for (int i = 0; i < 400; i++) {
            if (i > 0) { old.recentre(500 + i, 900); old.step(day); }
            w.advance(List.of(at("a", 500 + i, 900)), day, YES);
            day += STEP;
        }
        assertSameWeather(old, w);
    }

    /** Each player's clouds, radar, ground and ship wind come from the grid over them, not from the other's edge. */
    @Test
    void readingsAreTakenByPlace() {
        WeatherGrids w = grids(5);
        List<Player> two = List.of(at("a", 0, 0), at("b", 100_000, 0));
        for (int i = 0; i < 5; i++) w.advance(two, START + i * STEP, YES);
        AtmosphereGrid a = w.activeAt(0, 0), b = w.activeAt(100_000, 0);
        java.util.Arrays.fill(a.cover, 0); java.util.Arrays.fill(b.cover, 1);
        java.util.Arrays.fill(a.precip, 0); java.util.Arrays.fill(b.precip, 2);
        java.util.Arrays.fill(a.u, 0); java.util.Arrays.fill(b.u, 1);
        java.util.Arrays.fill(a.snow, 0); java.util.Arrays.fill(b.snow, 40);
        int mid = CloudField.SIZE * CloudField.SIZE / 2, px = Radar.SIZE * Radar.SIZE / 2 + Radar.SIZE / 2;
        assertEquals(0, CloudField.sample(w.view(0, 0, 8192), 0, 0).cover[mid]);
        assertEquals((byte) 255, CloudField.sample(w.view(100_000, 0, 8192), 100_000, 0).cover[mid]);
        assertEquals(0, Radar.sample(w.view(0, 0, 3000), w.backgroundNear(0, 0), 0, 0, 3000).precip[px]);
        assertEquals((byte) 255, Radar.sample(w.view(100_000, 0, 3000), w.backgroundNear(100_000, 0), 100_000, 0, 3000).precip[px]);
        SurfaceWeather.Snapshots s = new SurfaceWeather.Snapshots(w.actives());
        assertEquals(0, s.windAt(0, 5, 0).u(), 1e-6);
        assertEquals(10, s.windAt(100_000, 5, 0).u(), 1);
        assertEquals(0, s.at(0, 5, 0).snowCm(), 1e-6);
        assertEquals(40, s.at(100_000, 5, 0).snowCm(), 1e-3);
        assertNull(s.at(50_000, 5, 0));
        assertTrue(w.addStorm(100_000, 0));
        assertFalse(w.addStorm(50_000, 0));
        assertEquals(1, b.parent().lows.stream().filter(l -> l.tropical).count());
        // Where no grid is yet, a player sees the nearest one.
        assertSame(b, w.activeNear(130_000, 0));
        assertSame(b.parent(), w.backgroundNear(130_000, 0));
    }

    /** Season colours: one field over all grids, so every player sees the season of their own place (G2.1.29.3). */
    @Test
    void seasonColoursFollowEachPlayer() {
        WeatherGrids w = grids(5);
        Player pa = at("a", 0, 0), pb = at("b", 100_000, 0), pc = at("c", 3_500, 0);
        run(w, 2, pa);
        Foliage.Field one = new Foliage.Field(), all = new Foliage.Field();
        AtmosphereGrid a = w.activeAt(0, 0);
        for (int i = 0; i < 20; i++) {
            run(w, 5, pa);
            one.update(a.originX, a.originZ, a.cs, a.n, a.t, a.precip, a.day, a.settings.yearDays());
            all.update(w.actives());
        }
        assertArrayEquals(one.patch(0, 0, 4).leaf(), all.patch(0, 0, 4).leaf(), 0f);
        assertArrayEquals(one.patch(0, 0, 4).dry(), all.patch(0, 0, 4).dry(), 0f);

        run(w, 5, pa, pb, pc);
        java.util.Arrays.fill(w.activeAt(100_000, 0).t, -10);
        for (AtmosphereGrid g : w.actives()) if (g != w.activeAt(100_000, 0)) java.util.Arrays.fill(g.t, 15);
        float before = all.patch(0, 0, 4).dry()[40];
        all.update(w.actives());
        assertEquals(1, all.patch(100_000, 0, 4).dry()[40], 1e-6, "cold straw for b");
        assertEquals(before, all.patch(0, 0, 4).dry()[40], 0.05, "a's colours don't jump when others join");
        // c's patch reaches over the edge between a's grid and their own without a hole.
        assertEquals(3, w.actives().size());
        for (int x = -2_000; x <= 5_500; x += 256) assertNotNull(all.at(Math.floorDiv(x, 256), 0), "cell at " + x);
    }

    /** Snow on the ground follows the place: no seam where two grids meet, nothing where there is no weather. */
    @Test
    void snowFollowsThePlaceAcrossTwoGrids() {
        WeatherGrids w = grids(5);
        run(w, 60, at("a", 0, 0), at("b", 3_500, 0));
        assertEquals(2, w.actives().size());
        SurfaceWeather.Snapshots s = new SurfaceWeather.Snapshots(w.actives());
        SurfaceWeather.Column last = null;
        for (int x = -3_500; x <= 7_000; x += 8) {
            SurfaceWeather.Column c = s.at(x, 20, 0);
            assertNotNull(c, "ground at " + x);
            if (last != null) {
                assertEquals(last.tempC(), c.tempC(), 1, "temperature at " + x);
                assertEquals(last.snowCm(), c.snowCm(), 1, "snowpack at " + x);
            }
            last = c;
        }
        assertNull(s.at(20_000, 20, 0));
    }

    @Test
    void aFullServerStepsLessOften() {
        WeatherGrids w = grids(5);
        Player[] p = new Player[9];
        for (int i = 0; i < 9; i++) p[i] = at("p" + i, i * 50_000, 0);
        int steps = 0;
        for (int i = 0; i < 11; i++) {
            w.advance(List.of(p), START + i * STEP, YES);
            if (w.stepped()) steps++;
        }
        assertEquals(5, steps);
        assertEquals(START + 9 * STEP, w.day(), 1e-9);
    }

    @Test
    void hundredKilometresApartAreIndependent() {
        WeatherGrids w = grids(5);
        Player pa = at("a", 0, 0), pb = at("b", 100_000, 0);
        run(w, 30, pa, pb);
        assertEquals(2, w.actives().size());
        assertEquals(2, w.backgrounds().size());
        assertNull(w.at(50_000, 0), "nothing is simulated in between");
        // Each has its own weather in the middle of its own grid, not the other's edge value.
        low(w, 100_000, 0);
        run(w, 60, pa, pb);
        AtmosphereGrid a = w.at(0, 0), b = w.at(100_000, 0);
        assertTrue(a != b && b.inside(100_000, 0) >= 8);
        assertTrue(b.sampleAt(b.p, 100_000, 0) < a.sampleAt(a.p, 0, 0) - 8);
        assertTrue(a.peers.isEmpty() && a.parent().peers.isEmpty());
        assertNull(a.parent().seenLows);
    }

    @Test
    void twentyKilometresApartShareTheBackgroundWeather() {
        WeatherGrids w = grids(5);
        Player a = at("a", 0, 0), b = at("b", 20_000, 0);
        run(w, 30, a, b);
        assertEquals(2, w.actives().size());
        assertEquals(2, w.backgrounds().size());
        assertTrue(w.actives().get(0).peers.isEmpty());
        AtmosphereGrid.Low l = low(w, 10_000, 0); // between them: both feel it
        run(w, 60, a, b);
        assertTrue(assertAgree(w.backgrounds()) > 300);
        for (AtmosphereGrid g : w.backgrounds()) {
            assertEquals(1, g.activeLows().stream().filter(o -> o == l).count(), "known once on each background");
            assertTrue(g.sampleAt(g.p, l.x, l.z) < g.sampleAt(g.p, l.x, l.z + 13_000) - 5);
        }
    }

    @Test
    void aLowCrossesFromOneBackgroundToTheOther() {
        WeatherGrids w = grids(5);
        Player a = at("a", 0, 0), b = at("b", 20_000, 0);
        run(w, 2, a, b);
        AtmosphereGrid ga = w.backgroundAt(0, 0), gb = w.backgroundAt(20_000, 0);
        AtmosphereGrid.Low l = low(w, 8_000, 0);
        run(w, 1, a, b);
        assertTrue(ga.lows.contains(l));
        l.x = 14_000;
        run(w, 1, a, b);
        assertTrue(gb.lows.contains(l) && !ga.lows.contains(l));
    }

    @Test
    void playersMeetAndPart() {
        WeatherGrids w = grids(5);
        int most = 0, least = 9, last = 2, changes = 0;
        float before = 0;
        // b walks from 14 km away to a and back.
        for (int i = 0; i <= 700; i++) {
            Player a = at("a", 0, 0), b = at("b", Math.abs(350 - i) * 40, 0);
            run(w, 1, a, b);
            int n = w.actives().size();
            if (n != last) changes++;
            last = n; most = Math.max(most, n); least = Math.min(least, n);
            if (i % 10 == 0) assertAgree(w.actives());
            for (Player p : List.of(a, b)) {
                AtmosphereGrid g = w.activeAt(p.x(), p.z());
                assertNotNull(g, "grid under " + p);
                assertTrue(g.inside(p.x(), p.z()) >= 7, p + " is " + g.inside(p.x(), p.z()) + " cells from the edge");
                assertTrue(g.parent().inside(p.x(), p.z()) >= 7);
            }
            // The one who stands still sees no jump, whatever the grids do.
            AtmosphereGrid g = w.activeAt(0, 0);
            float t = g.sampleAt(g.t, 0, 0);
            if (i > 0) assertEquals(before, t, 0.5, "step " + i);
            before = t;
        }
        assertEquals(2, most);
        assertEquals(1, least);
        assertEquals(2, changes, "apart, together, apart: no flapping");
    }

    @Test
    void aNewGridTakesOverTheWeatherThatIsThere() {
        WeatherGrids w = grids(5);
        Player a = at("a", 6_000, 0);
        run(w, 20, a);
        java.util.Arrays.fill(w.actives().get(0).snow, 50);
        java.util.Arrays.fill(w.backgrounds().get(0).snow, 20);
        w.update(List.of(a, at("b", 6_000, 3_500)), START, YES);
        assertEquals(2, w.actives().size());
        AtmosphereGrid n = w.actives().get(1);
        assertEquals(50, n.snow[n.cellAt(6_000, 2_000)], 1e-3, "from the neighbour");
        assertEquals(20, n.snow[n.cellAt(6_000, 7_000)], 1e-3, "from the background");
    }

    @Test
    void aGridWaitsForItsPlayerAndIsDroppedInTheEnd() {
        WeatherGrids w = grids(5);
        Player a = at("a", 0, 0), b = at("b", 60_000, 0);
        run(w, 5, a, b);
        AtmosphereGrid gb = w.activeAt(60_000, 0);
        run(w, 100, a);
        run(w, 1, a, at("another", 60_100, 0));
        assertEquals(2, w.actives().size());
        assertSame(gb, w.activeAt(60_000, 0));
        run(w, WeatherGrids.LINGER + 1, a);
        assertEquals(1, w.actives().size());
        assertEquals(1, w.backgrounds().size());
    }

    @Test
    void waitingForTerrainKeepsTheOthersGoing() {
        WeatherGrids w = grids(5);
        Player a = at("a", 0, 0), b = at("b", 60_000, 0);
        run(w, 5, a);
        assertFalse(w.update(List.of(a, b), START, (x0, z0, x1, z1) -> x1 < 30_000));
        assertEquals(1, w.actives().size());
        assertNull(w.at(60_000, 0));
        double d = w.day() + STEP;
        w.step(d);
        assertEquals(d, w.activeAt(0, 0).day);
        assertTrue(w.update(List.of(a, b), START, YES));
        assertEquals(2, w.actives().size());
        // A teleport that has to wait leaves the grid where it was.
        assertFalse(w.update(List.of(a, at("b", -60_000, 0)), START, (x0, z0, x1, z1) -> false));
        assertNotNull(w.activeAt(60_000, 0));
    }

    @Test
    void aCrowdSharesAGridAndAFullServerSlowsDown() {
        WeatherGrids w = grids(5);
        Player[] p = new Player[20];
        for (int i = 0; i < 20; i++) p[i] = at("p" + i, i % 5 * 400, i / 5 * 400);
        run(w, 1, p);
        assertEquals(1, w.actives().size());
        for (int i = 0; i < 20; i++) p[i] = at("p" + i, i * 50_000, 0);
        run(w, 1, p);
        assertEquals(20, w.actives().size());
        assertEquals(3, w.stepEvery());
    }

    @Test
    void comesBackAfterSavingForEachPlayer(@TempDir Path dir) throws IOException {
        Path f = dir.resolve("earth_terrain/weather.dat");
        WeatherGrids w = grids(5);
        Player a = at("a", 0, 0), b = at("b", 100_000, 0);
        run(w, 50, a, b);
        WeatherSave.write(f, w, 3.5);
        assertEquals(3.5, WeatherSave.header(f).dayOffset());

        WeatherGrids r = grids(77);
        WeatherSave.read(f, r);
        r.update(List.of(a), 99, YES); // only a is on yet
        assertEquals(1, r.actives().size());
        assertEquals(w.day(), r.day());
        assertArrayEquals(w.activeAt(0, 0).t, r.activeAt(0, 0).t);
        // b's weather survives another save before b returns.
        WeatherSave.write(f, r, 3.5);
        WeatherGrids r2 = grids(78);
        WeatherSave.read(f, r2);
        r2.update(List.of(a, b), 99, YES);
        assertArrayEquals(w.activeAt(100_000, 0).q, r2.activeAt(100_000, 0).q);
        assertArrayEquals(w.backgroundAt(100_000, 0).snow, r2.backgroundAt(100_000, 0).snow);

        byte[] all = Files.readAllBytes(f);
        Files.write(f, java.util.Arrays.copyOf(all, all.length / 2));
        assertThrows(IOException.class, () -> WeatherSave.read(f, grids(1)));
    }

    @Test
    void readsTheOldFile(@TempDir Path dir) throws IOException {
        Path f = dir.resolve("earth_terrain/weather.dat");
        WeatherWorld one = new WeatherWorld(AtmosphereGridTest.COAST, 0, 0, 5, START);
        for (int i = 0; i < 20; i++) one.step(one.active.day + STEP);
        WeatherSave.write(f, one, 0);
        WeatherGrids r = grids(6);
        WeatherSave.read(f, r);
        r.update(List.of(at("a", 0, 0)), 99, YES);
        assertArrayEquals(one.active.t, r.activeAt(0, 0).t);
        assertEquals(one.active.day, r.day());
    }

    /** Prints the cost (see the vault note); only asserts what does not depend on the computer. */
    @Test
    void costPerPlayer() {
        StringBuilder sb = new StringBuilder();
        for (int players : new int[] {1, 1, 2, 4, 8}) for (int apart : new int[] {5_000, 20_000, 100_000}) {
            WeatherGrids w = grids(5);
            Player[] p = new Player[players];
            for (int i = 0; i < players; i++) p[i] = at("p" + i, i % 4 * apart, i / 4 * apart);
            run(w, 20, p);
            long t0 = System.nanoTime();
            run(w, 40, p);
            sb.append(String.format("COST %d players %d km apart: %.2f ms a step, %d + %d grids%n", players, apart / 1000,
                    (System.nanoTime() - t0) / 4e7, w.actives().size(), w.backgrounds().size()));
            assertTrue(w.actives().size() <= players && w.backgrounds().size() <= players);
        }
        System.out.println(sb);
    }
}
