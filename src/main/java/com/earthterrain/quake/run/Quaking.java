package com.earthterrain.quake.run;

import com.earthterrain.EarthTerrain;
import com.earthterrain.gen.chunk.TerrainChunkGenerator;
import com.earthterrain.gen.core.RegionMaps;
import com.earthterrain.gen.core.Simplex;
import com.earthterrain.gen.region.RegionManager;
import com.earthterrain.quake.core.Quake;
import com.earthterrain.quake.core.QuakeRate;
import com.earthterrain.quake.core.QuakeWatch;
import com.earthterrain.quake.core.Quakes;
import com.earthterrain.quake.core.Shaking;
import com.earthterrain.quake.core.Site;
import com.earthterrain.volcano.run.Volcanism;
import com.earthterrain.weather.WeatherConfig;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.Util;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Earthquakes in the running world (G4.2.2): when one starts, each player who will notice it is told once, and whoever listens hears of it.
 * They follow from the ground and the day; only quakes started by hand are saved. No block changes here.
 */
public final class Quaking {
    /** Hears of every quake that starts near a player, on the server thread. */
    @FunctionalInterface
    public interface Listener {
        /** The quake starts now. Its shaking gets to a place {@link Shaking#shakeAfter} seconds later, as strong as {@link #strength} says. */
        void quake(ServerLevel level, Quake quake);
    }

    private static final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private static RegionManager world;
    private static Quakes quakes;
    private static QuakeRate rate;
    private static StartedQuakes started;
    private static final QuakeWatch watch = new QuakeWatch(Quaking::ask);

    private Quaking() {}

    public static void register(IEventBus game) {
        game.addListener((ServerTickEvent.Post e) -> tick(e.getServer().overworld()));
        game.addListener((ServerStoppedEvent e) -> forget(null));
    }

    /** For what quakes set off, such as landslides: called for each quake near players, also those started by command. */
    public static void listen(Listener l) {
        listeners.add(l);
    }

    /** How strongly a quake is felt at a place (1 to 12, see {@link Shaking}), with what the ground there adds if its region is in memory. */
    public static double strength(ServerLevel level, Quake q, double x, double z) {
        RegionManager rm = land(level);
        return Shaking.at(q, x, z, rm == null ? 0 : site(rm, x, z));
    }

    private static void forget(RegionManager next) {
        world = next;
        quakes = null;
        started = null;
        watch.reset();
    }

    /** The level's terrain, or null if it is not made by this mod. */
    private static RegionManager land(ServerLevel level) {
        if (level == null || level != level.getServer().overworld() || !(level.getChunkSource().getGenerator() instanceof TerrainChunkGenerator g)) return null;
        RegionManager rm = g.manager();
        if (rm != world) forget(rm);
        return rm;
    }

    /** The quakes of the seed at the rate set now; null for none. */
    private static Quakes quakes(RegionManager rm) {
        QuakeRate now = QuakeConfig.howOften();
        if (now == QuakeRate.NEVER) return quakes = null;
        double lo = WeatherConfig.eruptionDaysMin(), hi = Math.max(lo, WeatherConfig.eruptionDaysMax());
        if (quakes == null || rate != now || quakes.clock().lo != lo || quakes.clock().hi != hi) {
            quakes = new Quakes(rm.noise, now.times, lo, hi);
            rate = now;
            watch.reset();
        }
        return quakes;
    }

    /** The quakes of the level's world at the rate set now; null if there are none. */
    public static Quakes of(ServerLevel level) {
        RegionManager rm = land(level);
        return rm == null ? null : quakes(rm);
    }

    private static void tick(ServerLevel level) {
        RegionManager rm = land(level);
        if (rm == null) return;
        if (started == null) started = StartedQuakes.of(level);
        double day = Volcanism.day(level);
        if (quakes(rm) == null && !started.any(day)) {
            watch.reset();
            return;
        }
        List<double[]> places = new ArrayList<>(level.players().size());
        for (ServerPlayer p : level.players()) places.add(new double[] {p.getX(), p.getZ()});
        for (Quake q : watch.tick(day, places)) begin(level, rm, q);
    }

    private static CompletableFuture<List<Quake>> ask(double from, double to, List<double[]> places) {
        List<Quake> made = started.between(from, to);
        Quakes of = quakes;
        if (of == null) return CompletableFuture.completedFuture(made);
        return CompletableFuture.supplyAsync(() -> {
            List<Quake> all = new ArrayList<>(made);
            all.addAll(of.near(from, to, places));
            return all;
        }, Util.backgroundExecutor()).exceptionally(t -> {
            EarthTerrain.LOGGER.error("Earthquakes between day {} and {} could not be worked out", from, to, t);
            return made;
        });
    }

    private static void begin(ServerLevel level, RegionManager rm, Quake q) {
        boolean near = false;
        for (ServerPlayer p : level.players()) {
            if (Shaking.at(q, p.getX(), p.getZ(), Site.MOST) < Shaking.FELT) continue;
            near = true;
            double site = site(rm, p.getX(), p.getZ());
            if (Shaking.at(q, p.getX(), p.getZ(), site) >= Shaking.FELT) PacketDistributor.sendToPlayer(p, new QuakeSync(q, (float) site, level.getGameTime()));
        }
        if (near) for (Listener l : listeners) l.quake(level, q);
    }

    private static double site(RegionManager rm, double x, double z) {
        int bx = (int) Math.floor(x), bz = (int) Math.floor(z), size = rm.regionBlocks(), rx = Math.floorDiv(bx, size), rz = Math.floorDiv(bz, size);
        RegionMaps m = rm.areaReady(bx, bz, bx, bz, 0) ? rm.request(rx, rz).getNow(null) : null;
        return m == null ? 0 : Site.of(m, m.index(Math.floorDiv(bx, m.cellSize), Math.floorDiv(bz, m.cellSize))).adds();
    }

    // For /tc quake.

    /** Quakes felt at a place in a span of days, in order of time; null where the mod does not make the land. Later days than today are looked up apart. */
    public static List<Quake> list(ServerLevel level, double from, double to, double x, double z) {
        RegionManager rm = land(level);
        if (rm == null) return null;
        double site = site(rm, x, z);
        Quakes of = quakes(rm);
        List<Quake> all = new ArrayList<>(of == null ? List.of() : (to > Volcanism.day(level) ? of.ahead() : of).between(from, to, x, z, Shaking.FELT - site));
        for (Quake q : StartedQuakes.of(level).between(from, to)) if (Shaking.at(q, x, z, site) >= Shaking.FELT) all.add(q);
        all.sort(Comparator.comparingDouble(Quake::day));
        return all;
    }

    /** Starts a quake now, whatever the setting says; its aftershocks follow over 8 days. Returns it and them; null where the mod does not make the land. */
    public static List<Quake> start(ServerLevel level, double x, double z, double magnitude) {
        RegionManager rm = land(level);
        if (rm == null) return null;
        double day = Volcanism.day(level);
        List<Quake> made = Quakes.made(Simplex.mix(rm.seed ^ level.getGameTime()), day, x, z, magnitude);
        StartedQuakes.of(level).add(made, day);
        begin(level, rm, made.get(0));
        return made;
    }

    /** Leaves out the aftershocks still to come of quakes started by hand; returns how many. */
    public static int stop(ServerLevel level) {
        return land(level) == null ? 0 : StartedQuakes.of(level).stop(Volcanism.day(level));
    }
}
