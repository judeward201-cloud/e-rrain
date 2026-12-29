package com.earthterrain.volcano.run;

import com.earthterrain.gen.chunk.ColumnSampler;
import com.earthterrain.gen.chunk.TerrainChunkGenerator;
import com.earthterrain.gen.core.BiomeGaps;
import com.earthterrain.gen.core.Simplex;
import com.earthterrain.gen.core.Volcanoes.Volcano;
import com.earthterrain.gen.region.RegionManager;
import com.earthterrain.quake.core.Quakes;
import com.earthterrain.quake.run.Quaking;
import com.earthterrain.volcano.core.Activity;
import com.earthterrain.volcano.core.EruptionClock;
import com.earthterrain.volcano.core.EruptionClock.Eruption;
import com.earthterrain.volcano.core.EruptionClock.Stage;
import com.earthterrain.volcano.core.Eruptions;
import com.earthterrain.volcano.core.Fountain;
import com.earthterrain.volcano.core.Plume;
import com.earthterrain.volcano.core.PyroFlow;
import com.earthterrain.volcano.core.Signs;
import com.earthterrain.volcano.core.TopLoss;
import com.earthterrain.weather.WeatherConfig;
import com.earthterrain.weather.WeatherManager;
import com.earthterrain.weather.core.SurfaceWeather;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.Util;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Volcanoes in the running world (G4.1.1.7): every two seconds each player is told which volcanoes near them smoke or rumble, and
 * how much. {@link Flows} and {@link Lavas} do the rest. Which volcanoes there are is looked up once per square, off the server thread.
 */
public final class Volcanism {
    /** Blocks from which a volcano is seen; ticks between two looks. */
    public static final int REACH = 8192;
    private static final int EVERY = 40, SQUARE = 4096, SEA = 63;

    private static final Map<Long, CompletableFuture<List<Volcano>>> squares = new ConcurrentHashMap<>();
    /** Height of crater floors, and those being looked up. */
    private static final Map<Long, Integer> floors = new ConcurrentHashMap<>();
    private static final Set<Long> looking = ConcurrentHashMap.newKeySet();
    /** Volcanoes whose past eruptions have been looked through for one that took the top off. */
    private static final Set<Long> asked = new HashSet<>();
    /** The world all this belongs to. */
    private static RegionManager world;
    /** Players who were last told of a volcano, so they have to hear when it is over. */
    private static final Set<UUID> told = new HashSet<>();
    private static EruptionClock clock;
    private static double clockLo, clockHi;
    /** The quakes around a volcano being worked out. */
    private static CompletableFuture<?> working;

    private Volcanism() {}

    public static void register(IEventBus modBus, IEventBus game) {
        AshBlock.register(modBus);
        Flows.register(modBus, game);
        Lavas.register(modBus, game);
        Buryings.register(modBus, game);
        Mudflows.register(modBus, game);
        Bombs.register(game);
        LostTops.register(modBus, game);
        SignGround.register(modBus, game);
        game.addListener((ServerTickEvent.Post e) -> {
            if (e.getServer().getTickCount() % EVERY == 7) tick(e.getServer().overworld());
        });
        game.addListener((ServerStoppedEvent e) -> forget(null));
    }

    private static void forget(RegionManager next) {
        squares.clear();
        floors.clear();
        looking.clear();
        asked.clear();
        told.clear();
        clock = null;
        world = next;
    }

    /** The level's terrain, or null if it is not made by this mod. */
    static RegionManager land(ServerLevel level) {
        if (level == null || level != level.getServer().overworld() || !(level.getChunkSource().getGenerator() instanceof TerrainChunkGenerator g)) return null;
        RegionManager rm = g.manager();
        if (rm != world) forget(rm);
        return rm;
    }

    private static void tick(ServerLevel level) {
        if (level == null || level.players().isEmpty()) return;
        RegionManager rm = land(level);
        if (rm == null) return;
        Eruptions eruptions = eruptions(level, rm);
        double day = day(level);
        Quakes quakes = WeatherConfig.eruptions() ? Quaking.of(level) : null;
        for (ServerPlayer p : level.players()) {
            List<VolcanoSync.One> list = new ArrayList<>();
            for (Volcano v : near(rm, p.getX(), p.getZ(), REACH, false)) {
                if (quakes != null && !quakes.ready(v, day)) {
                    if (working == null || working.isDone()) working = CompletableFuture.runAsync(() -> quakes.clock().current(v, day), Util.backgroundExecutor());
                    continue; // two seconds later
                }
                Eruption e = eruptions.next(v, day);
                Signs s = eruptions.signs(v, day);
                SavedTops.Entry lost = LostTops.get(level, v.key());
                if (lost == null && TopLoss.can(v) && floor(rm, v) >= SEA) {
                    double due = TopLoss.due(v, e);
                    if (!Double.isNaN(due) && LostTops.open(level, v.key(), e.seed())) {
                        s = TopLoss.signs(e, day, s);
                        if (day >= due && due >= LostTops.since(level)) LostTops.lose(level, rm, v, e.seed(), due);
                    }
                    if (e != null && e.number() > 0 && WeatherConfig.eruptions() && asked.add(v.key())) past(level, rm, v, e.number());
                }
                SignGround.look(rm, v, floor(rm, v) < SEA ? 0 : s.restless(), lost != null, Math.hypot(v.x() - p.getX(), v.z() - p.getZ()));
                for (int n = 0; n < PyroFlow.MOST && e != null && (e.stage(day) == Stage.ERUPTION || e.stage(day) == Stage.COOLING); n++) {
                    double due = PyroFlow.due(v, e, n);
                    if (day >= due && !Flows.has(level, v.key(), PyroFlow.seed(e, n))) Flows.start(level, rm, v, PyroFlow.seed(e, n), (long) ((day - due) * 24000));
                }
                // Out of a crater under water no lava comes to the land.
                if (e != null && (e.stage(day) == Stage.ERUPTION || e.stage(day) == Stage.COOLING) && !Lavas.has(level, e.seed()) && floor(rm, v) >= SEA)
                    Lavas.start(level, rm, v, e, (long) ((day - e.start()) * 24000));
                // The rest of its lava comes out of the new opening, once the land there has its new shape.
                boolean opened = lost != null && e != null && lost.eruption() == e.seed() && lost.from() <= level.getGameTime();
                if (opened && lost.rest() && e.stage(day) == Stage.ERUPTION && !Lavas.has(level, TopLoss.lava(e.seed())) && LostTops.settled(lost)) {
                    Eruption rest = TopLoss.rest(e, day);
                    Lavas.start(level, rm, v, rest, 0);
                }
                double spouts = floor(rm, v) < SEA ? 0 : Fountain.strength(v, e, day);
                if (spouts > 0) Bombs.erupts(level, v, floor(rm, v), spouts);
                if (!s.none()) list.add(one(level, rm, v, s, p, spouts, spouts > 0 ? Lavas.out(opened && lost.rest() ? TopLoss.lava(e.seed()) : e.seed()) : null,
                        lost != null && LostTops.hidden(level, lost) ? (float) (1.4 * lost.top().room()) : 0));
            }
            if (list.isEmpty() ? told.remove(p.getUUID()) : told.add(p.getUUID()) || true) PacketDistributor.sendToPlayer(p, new VolcanoSync(list));
        }
        told.removeIf(id -> level.getServer().getPlayerList().getPlayer(id) == null);
    }

    private static VolcanoSync.One one(ServerLevel level, RegionManager rm, Volcano v, Signs s, ServerPlayer p, double spouts, int[] out, float veil) {
        int x = (int) Math.floor(v.x()), z = (int) Math.floor(v.z()), y = floor(rm, v);
        WeatherManager w = WeatherManager.get();
        SurfaceWeather.Snapshots snap = w == null ? null : w.snapshot();
        SurfaceWeather.Wind wind = snap == null ? null : snap.windAt(x, y + 150, z);
        if (wind == null && snap != null) wind = snap.windAt(p.getX(), y + 150, p.getZ());
        // Under water nothing is seen of it, only felt.
        return new VolcanoSync.One(v.key(), x, y, z, (float) v.crater(), y < SEA ? 0 : (float) s.smoke(), (float) s.dark(), (float) s.rumble(),
                wind == null ? 0.3f : Plume.wind(wind.u()), wind == null ? 0 : Plume.wind(wind.v()),
                v.shield(), (float) (spouts * Fountain.height(v.shield(), SEA + v.base() + v.profile(v.crater()) - y)),
                out == null ? 0 : (float) spouts, out == null ? 0 : out[0], out == null ? 0 : out[1], out == null ? 0 : out[2], veil, (float) s.restless());
    }

    /** Looks in the background whether an eruption nobody was near took a volcano's top off, since this world keeps count. */
    private static void past(ServerLevel level, RegionManager rm, Volcano v, long before) {
        EruptionClock c = clock(level, rm);
        double since = LostTops.since(level);
        Util.backgroundExecutor().execute(() -> {
            for (long n = 0; n < before; n++) {
                Eruption e = c.eruption(v, n);
                double due = TopLoss.due(v, e);
                if (Double.isNaN(due) || due < since) continue;
                level.getServer().execute(() -> {
                    if (rm == world) LostTops.lose(level, rm, v, e.seed(), due);
                });
                return;
            }
        });
    }

    /** A volcano's ground is new: its crater is looked at again. */
    static void changed(ServerLevel level, long key) {
        floors.remove(key);
        looking.remove(key);
        tick(level);
    }

    /** Game days since the world began, as its daylight counts them: sleeping moves eruptions nearer too. */
    public static double day(ServerLevel level) {
        return level.getDayTime() / 24000.0;
    }

    /** With earthquakes on it is theirs, as strong ones set eruptions off. */
    private static EruptionClock clock(ServerLevel level, RegionManager rm) {
        Quakes quakes = Quaking.of(level);
        if (quakes != null) return quakes.clock();
        double lo = WeatherConfig.eruptionDaysMin(), hi = Math.max(lo, WeatherConfig.eruptionDaysMax());
        if (clock == null || clockLo != lo || clockHi != hi) clock = new EruptionClock(rm.noise, clockLo = lo, clockHi = hi, null);
        return clock;
    }

    private static Eruptions eruptions(ServerLevel level, RegionManager rm) {
        return new Eruptions(WeatherConfig.eruptions() ? clock(level, rm) : null, StartedEruptions.of(level).all);
    }

    /** Volcanoes that can erupt around a place, unordered. Without {@code wait} those of squares not looked up yet are missing. */
    private static List<Volcano> near(RegionManager rm, double x, double z, int reach, boolean wait) {
        List<Volcano> out = new ArrayList<>();
        for (int j = (int) Math.floor((z - reach) / SQUARE); j <= Math.floor((z + reach) / SQUARE); j++) for (int i = (int) Math.floor((x - reach) / SQUARE); i <= Math.floor((x + reach) / SQUARE); i++) {
            int cx = i, cz = j;
            CompletableFuture<List<Volcano>> f = squares.computeIfAbsent((long) i << 32 ^ j & 0xFFFFFFFFL, k -> CompletableFuture.supplyAsync(() ->
                    rm.noise.volcanoes.in((double) cx * SQUARE, (double) cz * SQUARE, (cx + 1.0) * SQUARE, (cz + 1.0) * SQUARE).stream()
                            .filter(v -> Activity.of(v) != Activity.DEAD).toList(), Util.backgroundExecutor()));
            if (!wait && !f.isDone() || f.isCompletedExceptionally()) continue;
            for (Volcano v : f.join()) if (Math.hypot(v.x() - x, v.z() - z) <= reach) out.add(v);
        }
        return out;
    }

    /** Y of the crater's floor or the lake in it: of the real ground once its region is made, until then of the fresh volcano. */
    private static int floor(RegionManager rm, Volcano v) {
        Integer known = floors.get(v.key());
        if (known != null) return known;
        int x = (int) Math.floor(v.x()), z = (int) Math.floor(v.z()), margin = (BiomeGaps.ASK + 3) * rm.settings.cellSize();
        if (rm.areaReady(x, z, x, z, margin) && looking.add(v.key())) {
            CompletableFuture.runAsync(() -> {
                ColumnSampler.Column c = new ColumnSampler.Column();
                new ColumnSampler(rm).sample(x, z, c);
                floors.put(v.key(), Math.max(c.surfaceY, c.waterTop));
            }, Util.backgroundExecutor());
        }
        return SEA + (int) (v.base() + v.profile(0));
    }

    // For /tc volcano.

    /** A volcano and what it does now or next; {@code eruption} is null if nothing is to come; {@code full}: {@link EruptionClock#full}. */
    public record State(Volcano volcano, int y, Activity activity, Stage stage, Eruption eruption, boolean started, double distance, double full, double restless) {}

    /** Volcanoes that can erupt, nearest first; null where the mod does not make the land. */
    public static List<State> list(ServerLevel level, double x, double z, int reach) {
        RegionManager rm = land(level);
        if (rm == null) return null;
        Eruptions eruptions = eruptions(level, rm);
        double day = day(level);
        Map<Long, Eruption> started = StartedEruptions.of(level).all;
        EruptionClock clock = clock(level, rm);
        return near(rm, x, z, reach, true).stream().map(v -> {
            Eruption e = eruptions.next(v, day);
            return new State(v, floor(rm, v), Activity.of(v), e == null ? Stage.QUIET : e.stage(day), e, e != null && e == started.get(v.key()),
                    Math.hypot(v.x() - x, v.z() - z), clock.full(v, day), eruptions.signs(v, day).restless());
        }).sorted(Comparator.comparingDouble(State::distance)).toList();
    }

    /** Starts the next eruption of a volcano early, from a stage on. */
    public static Eruption start(ServerLevel level, Volcano v, Stage from) {
        Eruption e = Eruptions.start(clock(level, land(level)), v, from, day(level));
        // One of its own: the volcano's next eruption still comes, and starting it again brings new lava.
        long seed = Simplex.mix(e.seed() + 1);
        while (Lavas.has(level, seed)) seed = Simplex.mix(seed + 1);
        e = new Eruption(e.number(), e.smoke(), e.rumbling(), e.start(), e.end(), e.cold(), e.lava(), seed);
        Eruption old = StartedEruptions.of(level).put(v.key(), e, day(level));
        // Its lava stops with it, or nothing could stop it any more.
        if (old != null) {
            Lavas.stop(level, old.seed());
            Lavas.stop(level, TopLoss.lava(old.seed()));
        }
        tick(level);
        return e;
    }

    /** Sends a pyroclastic flow down now, with an eruption if there is none; false if this volcano has none. */
    public static boolean flow(ServerLevel level, Volcano v) {
        if (!PyroFlow.can(v)) return false;
        if (eruptions(level, land(level)).stage(v, day(level)) != Stage.ERUPTION) start(level, v, Stage.ERUPTION);
        Flows.start(level, land(level), v, Simplex.mix(v.key() ^ level.getGameTime()), 0);
        return true;
    }

    /** Blows a volcano's top off now, with an eruption if there is none; null if it begins, else why not. */
    public static String top(ServerLevel level, Volcano v) {
        if (!PyroFlow.can(v) || v.sea()) return "only a steep volcano on land has a top to lose";
        if (LostTops.get(level, v.key()) != null) return "it has lost its top already";
        if (eruptions(level, land(level)).stage(v, day(level)) != Stage.ERUPTION) start(level, v, Stage.ERUPTION);
        LostTops.lose(level, land(level), v, eruptions(level, land(level)).next(v, day(level)).seed(), day(level));
        return null;
    }

    /** For /tc volcano: whether a volcano has lost its top or is about to, or null. */
    public static String top(ServerLevel level, State v) {
        if (LostTops.get(level, v.volcano().key()) != null) return "has lost its top";
        double due = TopLoss.due(v.volcano(), v.eruption());
        return Double.isNaN(due) || !LostTops.open(level, v.volcano().key(), v.eruption().seed()) ? null : String.format(java.util.Locale.ROOT, "will LOSE ITS TOP in %.1f days", due - day(level));
    }

    /** Lava spouts from a volcano now, with an eruption if there is none; false if its crater is under water. */
    public static boolean fountain(ServerLevel level, Volcano v) {
        if (floor(land(level), v) < SEA) return false;
        if (eruptions(level, land(level)).stage(v, day(level)) != Stage.ERUPTION) start(level, v, Stage.ERUPTION);
        return true;
    }

    /** Throws bombs now, {@code n} round the volcano or, with a place, one that comes down there; seconds that one flies, 0 for many, -1 if the crater is under water. */
    public static double bombs(ServerLevel level, Volcano v, int n, net.minecraft.world.phys.Vec3 to) {
        if (!fountain(level, v)) return -1;
        if (to != null) return Bombs.at(level, v, floor(land(level), v), to);
        Bombs.salvo(level, v, floor(land(level), v), n, 1);
        return 0;
    }

    /** Sends a mudflow down from the ash of the hot flow nearest to a place, as after much rain; what came of it in words. */
    public static String mud(ServerLevel level, double x, double z) {
        return Mudflows.start(level, x, z);
    }

    /** Ends an eruption that was started early; false if this one was not. */
    public static boolean stop(ServerLevel level, Volcano v) {
        Eruption e = StartedEruptions.of(level).all.get(v.key());
        boolean done = StartedEruptions.of(level).remove(v.key());
        if (done) {
            Lavas.stop(level, e.seed());
            Lavas.stop(level, TopLoss.lava(e.seed()));
            tick(level);
        }
        return done;
    }
}
