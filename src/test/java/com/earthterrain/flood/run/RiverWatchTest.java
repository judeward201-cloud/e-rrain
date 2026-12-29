package com.earthterrain.flood.run;

import static org.junit.jupiter.api.Assertions.*;

import com.earthterrain.flood.core.Flood;
import com.earthterrain.flood.core.FloodGround;
import com.earthterrain.flood.core.FloodSim;
import com.earthterrain.flood.watch.FloodRate;
import com.earthterrain.flood.watch.Gauge;
import com.earthterrain.flood.watch.Place;
import com.earthterrain.flood.watch.Sky;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** From the weather to a flood in the game (G3.1.1.2): when rivers near players flood, the warning, the end, and saving. */
class RiverWatchTest {
    private static final int[] NOBODY = {}, HERE = {100, 100};
    private static final FloodRate N = FloodRate.NORMAL;
    @TempDir Path dir;

    /** The same rain everywhere. */
    private static Sky rain(double mm) {
        return (x, z, out) -> {
            out.rain = mm;
            out.temp = 10;
            out.soil = 1;
            out.snow = 0;
        };
    }

    /** A river of so many cells whose gauge is at cell (i, j); its water runs on through these cells. */
    private static Place river(int i, int j, int cells, long... on) {
        long[] way = new long[on.length + 1];
        way[0] = Gauge.key(i, j);
        System.arraycopy(on, 0, way, 1, on.length);
        int x = i * 32 + 16, z = j * 32 + 16;
        return new Place(new Gauge(i, j, x, z, x, z, cells, 50, 0.5, 4, 100, new int[] {x}, new int[] {z}), way);
    }

    private static CompletableFuture<FloodLand.River> found(int x, int z) {
        return CompletableFuture.completedFuture(new FloodLand.River(x, z, 40, 4, 500, new int[] {x / 2}, new int[] {z / 2}));
    }

    /** A valley that falls east into the sea, two tiles away: small, so that hours of floods take a moment. */
    private static final FloodGround VALLEY = new FloodGround() {
        @Override
        public boolean fill(int tx, int tz, float[] out) {
            for (int k = 0; k < out.length; k++) out[k] = tx > 0 ? 60 : 63 + 0.05f * (64 - (tx * 64 + k % 64)) + 0.3f * Math.abs(tz * 64 + k / 64 - 56);
            return true;
        }

        @Override
        public float[] held(int tx, int tz) {
            if (tx <= 0) return null;
            float[] h = new float[FloodSim.TILE * FloodSim.TILE];
            java.util.Arrays.fill(h, 63);
            return h;
        }
    };

    private static Flood flood() {
        return new Flood(VALLEY);
    }

    private final List<RiverWatch.Warning> warnings = Collections.synchronizedList(new ArrayList<>());
    private final List<int[]> looked = Collections.synchronizedList(new ArrayList<>());

    private RiverWatch watch(Place... rivers) {
        return new RiverWatch(finder(rivers), 32, RiverWatchTest::found, warnings::add);
    }

    /** Finds those of the rivers that lie in the square. */
    private RiverWatch.Finder finder(Place... rivers) {
        return (x, z) -> {
            looked.add(new int[] {x, z});
            return new RiverWatch.Found(java.util.Arrays.stream(rivers).filter(p -> Math.abs(p.gauge().x() - x) <= RiverWatch.RADIUS && Math.abs(p.gauge().z() - z) <= RiverWatch.RADIUS).toList(), true);
        };
    }

    private static RiverWatch.State state(RiverWatch w, int river) {
        return w.status().get(river).state();
    }

    /** An hour of the game: the flood's steps, then the watch. */
    private static void hour(RiverWatch w, Flood f, int hour, double rain, int... players) {
        for (int i = 0; i < 200 && !f.over(); i++) f.advance();
        w.hour(f, rain(rain), 1, 5 + hour / 24.0, N, players);
    }

    @Test
    void heavyRainStartsAFloodAnHourAfterTheWarningAndItEnds() {
        RiverWatch w = watch(river(3, 3, 300));
        Flood f = flood();
        w.follow(HERE, 5);
        for (int h = 0; h < 5; h++) hour(w, f, h, 0.3, HERE);
        assertEquals(0, warnings.size());
        assertTrue(f.over());
        int warned = -1, wet = -1, dry = -1;
        double most = 0;
        for (int h = 5; h < 60; h++) {
            hour(w, f, h, h < 15 ? 6 : 0, HERE);
            if (warned < 0 && !warnings.isEmpty()) {
                warned = h;
                assertEquals(RiverWatch.State.RISES, state(w, 0));
                assertEquals(0, f.sim.added(), "no water yet");
            }
            if (wet < 0 && f.sim.added() > 0) wet = h;
            most = Math.max(most, f.inflow());
            if (wet > 0 && dry < 0 && f.sources() == 0) dry = h;
        }
        assertTrue(warned >= 5 && warned < 12, "warned in hour " + warned);
        assertEquals(warned + 2, wet, "the source runs from hour " + (warned + 1) + ", its water is there an hour later");
        assertTrue(most > 100, "" + most);
        assertTrue(dry > 15 && dry < 40, "ends in hour " + dry);
        assertEquals(1, warnings.size(), "told once");
        assertEquals(RiverWatch.State.NORMAL, state(w, 0));
        assertEquals(112, warnings.get(0).river()[0]);
    }

    /** G3.1.1.4: the further down the river, the later; nobody is told where the flood never comes. */
    @Test
    void theWarningSaysWhenTheWaterComesToEachPlace() {
        long[] on = new long[60];
        for (int k = 0; k < 60; k++) on[k] = Gauge.key(4 + k, 3); // 60 cells east, 1,920 blocks
        RiverWatch w = watch(river(3, 3, 300, on));
        Flood f = flood();
        w.follow(HERE, 5);
        w.rain(f, 60, 5, N, HERE);
        RiverWatch.Warning a = warnings.get(0);
        assertEquals(50, a.starts(), 1e-6);
        assertEquals(60, a.seconds(112, 112), 1e-6);
        assertEquals(60 + 320 / RiverWatch.FRONT, a.seconds(432, 112), 1e-6);
        assertEquals(60 + 320 / RiverWatch.FRONT, a.seconds(432, 400), 1e-6, "beside the river it is the river's time");
        assertEquals(Double.POSITIVE_INFINITY, a.seconds(432, 420));
        assertEquals(60 + 1152 / RiverWatch.FRONT, a.seconds(1264, 112), 1, "9 tiles from its own the flood may still come");
        assertEquals(Double.POSITIVE_INFINITY, a.seconds(1700, 112), "further down never");
        assertEquals(1, warnings.size());
    }

    /** The source starts with an hour of the watch: the warning knows which. */
    @Test
    void theWarningCountsToTheHourTheSourceStarts() {
        for (double late : new double[] {0, 0.05, 0.3, 0.9}) {
            warnings.clear();
            RiverWatch w = watch(river(3, 3, 300));
            Flood f = flood();
            w.follow(HERE, 5);
            w.hour(f, rain(0), 1, 5, N, HERE);
            double told = 5 + late / 24;
            w.rain(f, 60, told, N, HERE);
            int h = 0;
            while (f.sources() == 0) w.hour(f, rain(0), 1, 5 + ++h / 24.0, N, HERE);
            assertEquals((5 + h / 24.0 - told) * 1200, warnings.get(0).starts(), 1e-3, "told " + late + " hours after the last");
        }
    }

    @Test
    void timesAreSaidInRoundNumbers() {
        assertEquals(new RiverWatch.Ahead(1, 60, false), RiverWatch.Ahead.of(60));
        assertEquals(new RiverWatch.Ahead(2, 110, false), RiverWatch.Ahead.of(108));
        assertEquals(new RiverWatch.Ahead(2, 2, true), RiverWatch.Ahead.of(118));
        assertEquals(new RiverWatch.Ahead(6, 5, true), RiverWatch.Ahead.of(295));
        assertEquals(new RiverWatch.Ahead(1, 10, false), RiverWatch.Ahead.of(3));
    }

    @Test
    void theFloodRunsToItsEndWhenThePlayerLeaves() {
        RiverWatch w = watch(river(3, 3, 300), river(40, 40, 300));
        Flood f = flood();
        w.follow(HERE, 5);
        int h = 0;
        while (f.led(Gauge.key(3, 3)) == null) hour(w, f, h++, h < 3 ? 8 : 5, HERE);
        assertTrue(h < 12);
        w.follow(NOBODY, 5);
        assertEquals(2, w.status().size(), "both flood, both are watched on");
        for (int on = 0; on < 3; on++) hour(w, f, h++, 5);
        assertTrue(f.inflow() > 50);
        int left = 0;
        for (; !w.status().isEmpty() && left < 60; left++) hour(w, f, h++, 0);
        assertTrue(left > 3 && left < 40, left + " hours");
        assertEquals(0, f.sources());
        int before = warnings.size();
        for (int on = 0; on < 20; on++) hour(w, f, h++, 20);
        assertEquals(before, warnings.size(), "nothing starts without a player");
    }

    @Test
    void squaresFollowThePlayersAndAreShared() {
        Place far = river(300, 3, 200);
        RiverWatch w = watch(river(3, 3, 300), far);
        w.follow(new int[] {100, 100, 400, -200}, 5);
        w.follow(new int[] {100, 100, 400, -200}, 5);
        assertEquals(1, looked.size(), "two players near each other share a square");
        assertEquals(1, w.status().size());
        w.follow(new int[] {100, 100, 9600, 100}, 5);
        assertEquals(2, looked.size());
        assertEquals(2, w.status().size());
        w.follow(new int[] {500, 100, 9200, 400}, 5);
        assertEquals(2, looked.size(), "not moved far enough");
        w.follow(new int[] {700, 100, 9200, 400}, 5);
        w.follow(new int[] {700, 100, 9200, 400}, 5);
        assertEquals(3, looked.size());
        w.follow(new int[] {9200, 400}, 5);
        assertEquals(List.of(far.gauge()), w.status().stream().map(RiverWatch.Status::gauge).toList());
    }

    @Test
    void mapsThatAreMissingAreAskedForAgain() {
        boolean[] there = {false};
        Place p = river(3, 3, 300);
        RiverWatch w = new RiverWatch((x, z) -> {
            looked.add(new int[0]);
            return there[0] ? new RiverWatch.Found(List.of(p), looked.size() > 3) : null;
        }, 32, RiverWatchTest::found, warnings::add);
        w.follow(HERE, 5);
        w.follow(HERE, 5);
        assertEquals(0, w.status().size());
        there[0] = true;
        w.follow(HERE, 5);
        assertEquals(1, w.status().size());
        w.follow(HERE, 5);
        assertEquals(3, looked.size());
        Flood f = flood();
        for (int h = 0; h < 7; h++) hour(w, f, h, 0.1, HERE);
        w.follow(HERE, 5);
        w.follow(HERE, 5);
        assertEquals(4, looked.size(), "once more after some hours, for the land around");
    }

    /** The player walks along the river: the new gauge knows what the old one knew, and a river in flood keeps its gauge. */
    @Test
    void theSameRiverFurtherOnIsNotANewOne() {
        Place up = river(3, 3, 300, Gauge.key(20, 3)), down = river(20, 3, 330);
        RiverWatch w = new RiverWatch((x, z) -> new RiverWatch.Found(List.of(x < 600 ? up : down), true), 32, RiverWatchTest::found, warnings::add);
        Flood f = flood();
        w.follow(HERE, 5);
        int h = 0;
        for (; h < 3; h++) hour(w, f, h, 1.2, HERE);
        assertEquals(0, warnings.size());
        double times = w.status().get(0).times();
        int[] there = {1000, 100};
        w.follow(there, 5);
        assertEquals(down.gauge(), w.status().get(0).gauge());
        assertEquals(times, w.status().get(0).times(), 0.02 * times + 0.05);
        while (f.sources() == 0) hour(w, f, h++, 8, there);
        w.follow(HERE, 5);
        assertEquals(List.of(down.gauge()), w.status().stream().map(RiverWatch.Status::gauge).toList());
        for (int n = 0; n < 60; n++) hour(w, f, h++, 0, HERE);
        assertEquals(List.of(up.gauge()), w.status().stream().map(RiverWatch.Status::gauge).toList(), "the flood is over");
        assertEquals(1, warnings.size());
    }

    @Test
    void waterFromAFloodFurtherUpIsNotPouredInTwice() {
        Place up = river(3, 3, 100, Gauge.key(20, 3)), down = river(20, 3, 900);
        RiverWatch w = watch(up, down);
        Flood f = flood();
        w.follow(HERE, 5);
        for (int h = 0; h < 12; h++) hour(w, f, h, 10, HERE);
        var s = w.status();
        assertEquals(RiverWatch.State.FLOODS, s.get(0).state());
        assertEquals(RiverWatch.State.FLOODS, s.get(1).state());
        assertEquals(s.get(0).times(), s.get(1).times(), 1e-9);
        assertTrue(s.get(0).pours() > 100);
        assertEquals(0, s.get(1).pours(), 1e-9, "all of it comes from above");
        assertEquals(2, f.sources());
    }

    @Test
    void onlyAFewFloodsAtATimeTheNearestFirst() {
        Place[] many = new Place[8];
        for (int k = 0; k < 8; k++) many[k] = river(3 + 6 * (7 - k), 40, 200);
        RiverWatch w = watch(many);
        Flood f = flood();
        w.follow(HERE, 5);
        w.hour(f, rain(60), 1, 5, N, HERE);
        assertEquals(RiverWatch.MOST_FLOODS, warnings.size());
        for (int k = 0; k < 8; k++) assertEquals(k < 5 ? RiverWatch.State.NORMAL : RiverWatch.State.RISES, state(w, k), "river " + k);
    }

    @Test
    void aTestRainFloodsAfterAnHour() {
        RiverWatch w = watch(river(3, 3, 300));
        Flood f = flood();
        w.follow(HERE, 5);
        w.rain(f, 60, 5, N, HERE);
        assertEquals(1, warnings.size());
        w.hour(f, rain(0), 0.3, 5 + 0.3 / 24, N, HERE);
        assertEquals(0, f.sources(), "too soon after the warning");
        w.hour(f, rain(0), 1, 5 + 1.3 / 24, N, HERE);
        assertEquals(1, f.sources());
        w.quiet();
        f.endSources();
        w.hour(f, rain(0), 1, 5 + 2.3 / 24, N, HERE);
        assertEquals(0, f.sources(), "ended by hand: it stays ended");
        assertEquals(1, warnings.size());
    }

    /** The gauge takes the channel from the river's flow; where the drawn one is smaller it counts. All together stay under a limit. */
    @Test
    void theDrawnChannelAndTheLimitBoundTheWater() {
        RiverWatch w = new RiverWatch(finder(river(3, 3, 300)), 32,
                (x, z) -> CompletableFuture.completedFuture(new FloodLand.River(x, z, 5, 2, 9, new int[] {x / 2}, new int[] {z / 2})), warnings::add);
        Flood f = flood();
        w.follow(HERE, 5);
        for (int h = 0; h < 14; h++) hour(w, f, h, 30, HERE);
        assertEquals(6 * 5 * 2 * 1.5, w.status().get(0).pours(), 1e-6, "6 times what 5 x 2 blocks carry");

        Place small = river(3, 3, 300), a = river(20, 3, 90), b = river(3, 20, 90);
        Gauge g = a.gauge(), k = b.gauge();
        Place big1 = new Place(new Gauge(g.gi(), g.gj(), g.x(), g.z(), g.x(), g.z(), 90, 50, 0.5, 4, 600, g.sampleX(), g.sampleZ()), a.way());
        Place big2 = new Place(new Gauge(k.gi(), k.gj(), k.x(), k.z(), k.x(), k.z(), 90, 50, 0.5, 4, 600, k.sampleX(), k.sampleZ()), b.way());
        RiverWatch v = watch(small, big1, big2);
        f = flood();
        v.follow(HERE, 5);
        for (int h = 0; h < 14; h++) hour(v, f, h, 30, HERE);
        assertEquals(600, v.status().get(0).pours(), 1e-6, "the small one gets all of its water");
        assertEquals((RiverWatch.MOST_POURED - 600) / 2, v.status().get(1).pours(), 1e-6);
        assertEquals(RiverWatch.MOST_POURED, v.status().stream().mapToDouble(RiverWatch.Status::pours).sum(), 1e-6);
    }

    @Test
    void aRiverThatIsNotThereIsLeftAlone() {
        RiverWatch w = new RiverWatch(finder(river(3, 3, 300)), 32, (x, z) -> found(x + 400, z), warnings::add);
        Flood f = flood();
        w.follow(HERE, 5);
        w.rain(f, 60, 5, N, HERE);
        w.hour(f, rain(0), 1, 5.1, N, HERE);
        assertEquals(RiverWatch.State.QUIET, state(w, 0));
        assertEquals(0, f.sources());
        assertEquals(0, warnings.size(), "nobody is told of a flood that can't come");
    }

    @Test
    void savedInTheMiddleItGoesOnTheSame() throws IOException {
        for (int until : new int[] {4, 5, 9}) {
            warnings.clear();
            Place[] r = {river(3, 3, 300), river(30, 10, 90)};
            RiverWatch a = watch(r);
            Flood f = flood();
            a.follow(HERE, 5);
            int h = 0;
            for (; h < until; h++) hour(a, f, h, 5, HERE);
            int told = warnings.size();
            byte[] water = f.write(), saved = a.write();
            Flood g = Flood.read(water, VALLEY);
            RiverWatch b = RiverWatch.read(saved, (x, z) -> fail("known already"), 32, RiverWatchTest::found, warnings::add);
            assertEquals(a.status().toString().replaceAll("\\[I@\\w+", ""), b.status().toString().replaceAll("\\[I@\\w+", ""));
            assertArrayEquals(saved, b.write());
            b.follow(HERE, 5);
            for (int n = 0; n < 12; n++, h++) {
                hour(a, f, h, n < 2 ? 5 : 0, HERE);
                hour(b, g, h, n < 2 ? 5 : 0, HERE);
            }
            assertArrayEquals(a.write(), b.write());
            assertArrayEquals(f.write(), g.write());
            if (told == 2) assertEquals(2, warnings.size(), "not told again");
            assertThrows(IOException.class, () -> RiverWatch.read(java.util.Arrays.copyOf(saved, saved.length / 2), finder(), 32, RiverWatchTest::found, warnings::add));
        }
    }

    // ---- with the runner's threads ----

    private final List<String> problems = Collections.synchronizedList(new ArrayList<>());
    private final List<FloodRunner> open = new ArrayList<>();

    private FloodRunner runner(RiverWatch.Finder finder) {
        FloodLand land = new FloodLand((tx, tz) -> {
            int n = FloodLand.N;
            FloodLand.Tile t = new FloodLand.Tile(new float[n * n], new byte[n * n], new float[n * n]);
            for (int k = 0; k < n * n; k++) {
                int x = tx * n + k % n, z = tz * n + k / n;
                t.height()[k] = x < 0 || z < 0 || x >= 2 * n || z >= 2 * n ? 120 : 64;
                if (x >= 50 && x < 62) {
                    t.kind()[k] = FloodLand.RIVER;
                    t.depth()[k] = 4;
                }
            }
            return t;
        }, (a, b, c, d) -> CompletableFuture.completedFuture(null));
        FloodRunner r = new FloodRunner(dir.resolve("floods/test.dat"), land, finder, 32, (what, e) -> problems.add(what + " " + e));
        open.add(r);
        return r;
    }

    @AfterEach
    void close() {
        open.forEach(FloodRunner::close);
    }

    private static void until(BooleanSupplier what) throws InterruptedException {
        long end = System.nanoTime() + 20_000_000_000L;
        while (!what.getAsBoolean()) {
            assertTrue(System.nanoTime() < end, "it never came");
            Thread.sleep(1);
        }
    }

    /** Makes the river at (112, 112) flood. Returns the day. */
    private double makeFlood(FloodRunner r) throws InterruptedException {
        r.setWatching(true);
        r.follow(HERE, 5);
        r.rain(60, 5, N, HERE);
        until(() -> !r.rivers().isEmpty() && r.rivers().get(0).state() == RiverWatch.State.RISES);
        double[] day = {5};
        until(() -> {
            if (r.info().sources() == 0) r.hour(rain(1), 0.5, day[0] += 0.05, N, HERE);
            return r.info().sources() == 1;
        });
        until(() -> {
            r.tick();
            return r.info().volume() > 5;
        });
        return day[0];
    }

    @Test
    void theRunnerWarnsFloodsAndGoesOnAfterARestart() throws Exception {
        FloodRunner a = runner(finder(river(3, 3, 300)));
        double day = makeFlood(a);
        assertNotNull(a.nextWarning());
        assertNull(a.nextWarning());
        assertFalse(a.done());
        double volume = a.info().volume();
        a.close();
        FloodRunner b = runner((x, z) -> null);
        until(b::watching);
        until(() -> b.info().sources() == 1);
        assertTrue(b.info().volume() >= volume);
        assertEquals(RiverWatch.State.FLOODS, b.rivers().get(0).state());
        b.hour(rain(1), 1, day + 0.05, N, HERE);
        assertNull(b.nextWarning());
        b.clear();
        until(b::over);
        assertFalse(b.done(), "the watch goes on");
        b.hour(rain(1), 1, day + 0.1, N, HERE);
        b.save();
        until(() -> Files.exists(dir.resolve("floods/test.dat")) && b.rivers().get(0).state() == RiverWatch.State.QUIET);
        assertTrue(b.over());
        assertEquals(List.of(), problems);
    }

    @Test
    void theSettingNeverEndsTheWatchAndItsFloods() throws Exception {
        FloodRunner r = runner(finder(river(3, 3, 300)));
        makeFlood(r);
        r.setWatching(false);
        until(() -> !r.watching() && r.rivers().isEmpty());
        until(() -> {
            r.tick();
            return r.info().sources() == 0;
        });
        assertFalse(r.done(), "its water still runs off");
        r.clear();
        until(r::done);
        r.close();
        assertFalse(Files.exists(dir.resolve("floods/test.dat")));
        assertEquals(List.of(), problems);
    }

    @Test
    void anErrorEndsTheWatchNotTheFlood() throws Exception {
        FloodRunner r = runner((x, z) -> {
            if (x > 5000) throw new IllegalStateException("broken map");
            return new RiverWatch.Found(List.of(river(3, 3, 300)), true);
        });
        makeFlood(r);
        r.follow(new int[] {9000, 0}, 5);
        until(() -> !r.watching());
        assertEquals(1, problems.size());
        assertTrue(r.info().volume() > 5);
        r.setWatching(true);
        assertFalse(r.watching(), "not tried again until the world is opened anew");
    }

    @Test
    void withoutAWatchNothingIsKept() throws Exception {
        FloodRunner r = runner(finder(river(3, 3, 300)));
        until(r::done);
        r.follow(HERE, 5);
        r.hour(rain(60), 1, 5, N, HERE);
        r.save();
        r.close();
        assertEquals(0, looked.size());
        assertFalse(Files.exists(dir.resolve("floods/test.dat")));
    }

    @Test
    void floodsAreNormalByDefaultAndNeverUntilTheSettingIsRead() {
        assertEquals(FloodRate.NEVER, com.earthterrain.flood.FloodConfig.howOften());
        assertEquals(FloodRate.NORMAL, com.earthterrain.flood.FloodConfig.SPEC.getSpec().valueMap().get("riverFloods") instanceof com.electronwill.nightconfig.core.UnmodifiableConfig c
                ? ((net.neoforged.neoforge.common.ModConfigSpec.ValueSpec) c.get("howOften")).getDefault() : null);
    }
}
