package com.earthterrain.flood.run;

import com.earthterrain.flood.FloodConfig;
import com.earthterrain.flood.watch.FloodRate;
import com.earthterrain.flood.watch.Gauge;
import com.earthterrain.flood.watch.Gauges;
import com.earthterrain.flood.watch.Place;
import com.earthterrain.flood.watch.Sky;
import com.earthterrain.flood.watch.SkyShot;
import com.earthterrain.gen.core.RegionMaps;
import com.earthterrain.gen.region.RegionManager;
import com.earthterrain.weather.WeatherManager;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * Connects the {@link RiverWatch} of the overworld with the game: once an hour of the game (50 s) it copies the weather over the watched rivers, while no
 * step of the weather runs, and hands it to the flood's thread. It also passes on where the players are and tells them of rising rivers.
 * Server thread; it never waits.
 */
final class RiverWeather {
    /** Ticks between two calls of {@link #tick}, and calls between two looks at where the players are. */
    static final int EVERY = 20;
    private static final int FOLLOW = 5;
    /** Map cells of a river's way that are kept (over 6 km). */
    private static final int WAY = 200;

    private final ServerLevel level;
    private final FloodRunner runner;
    /** Day the watch was brought up to; NaN at first. The weather's day then. */
    private double day = Double.NaN, weatherDay = Double.NaN;
    private int calls;
    /** Milliseconds the last copy of the weather took, and the longest. */
    private double millis, worst;

    RiverWeather(ServerLevel level, FloodRunner runner) {
        this.level = level;
        this.runner = runner;
    }

    boolean of(FloodRunner r) {
        return r == runner;
    }

    private int[] players() {
        return level.players().stream().flatMapToInt(p -> java.util.stream.IntStream.of(p.getBlockX(), p.getBlockZ())).toArray();
    }

    void tick() {
        WeatherManager w = WeatherManager.get();
        if (w == null) return;
        if (calls++ % FOLLOW == 0) runner.follow(players(), w.day(level));
        double now = w.day(level);
        if (!(now >= day)) day = now; // the first time, or the clock was set back
        if ((now - day) * 24 >= 1) hour(w, now, FloodConfig.howOften());
        // Two rivers that rise in the same second are one message, about the water that comes first.
        Map<ServerPlayer, Double> told = new HashMap<>();
        for (RiverWatch.Warning a = runner.nextWarning(); a != null; a = runner.nextWarning()) {
            if (!FloodConfig.warning()) continue;
            for (ServerPlayer p : level.players()) {
                double s = a.seconds(p.getX(), p.getZ());
                if (s < Double.POSITIVE_INFINITY) told.merge(p, s, Math::min);
            }
        }
        told.forEach((p, s) -> p.sendSystemMessage(warning(RiverWatch.Ahead.of(s))));
    }

    private static Component warning(RiverWatch.Ahead t) {
        String key = "message.earth_terrain.flood.";
        Component hours = t.hours() == 1 ? Component.translatable(key + "hour") : Component.translatable(key + "hours", t.hours());
        return Component.translatable(key + "warning", hours, Component.translatable(key + (t.minutes() ? "minutes" : "seconds"), t.real())).withStyle(ChatFormatting.YELLOW);
    }

    /** Brings the watch up to now; a moment later when a step of the weather runs. */
    private boolean hour(WeatherManager w, double now, FloodRate rate) {
        if (w.stepping()) return false;
        long t0 = System.nanoTime();
        double at = w.lastDay();
        SkyShot sky = new SkyShot();
        // Without players the weather stands still with its last rain: then it is dry, and the floods there are run out.
        if (at != weatherDay || WeatherManager.frozen(level)) {
            for (RiverWatch.Status s : runner.rivers()) {
                Gauge g = s.gauge();
                w.withBackground(g.x(), g.z(), grid -> {
                    if (grid != null && grid.cellAt(g.x(), g.z()) >= 0) sky.keep(g, Sky.of(grid));
                    return null;
                });
            }
        }
        millis = (System.nanoTime() - t0) / 1e6;
        worst = Math.max(worst, millis);
        runner.hour(sky, (now - day) * 24, now, rate, players());
        weatherDay = at;
        day = now;
        return true;
    }

    /** Test tool: rain into the watched catchments. */
    void rain(double mm) {
        WeatherManager w = WeatherManager.get();
        if (w != null) runner.rain(mm, w.day(level), FloodConfig.howOften(), players());
    }

    String cost() {
        double[] c = runner.watchCost();
        return String.format("%.2f ms an hour on the server thread (worst %.2f), %.1f ms on the flood's thread (worst %.1f)", millis, worst, c[0], c[1]);
    }

    /** Gauges from the maps in memory. Asks for those of the square itself, and two at a time for the ones beside it; waits for none. */
    static RiverWatch.Finder finder(RegionManager rm) {
        int size = rm.settings.cellSize() * rm.settings.cellsPerRegion();
        return (x, z) -> {
            CompletableFuture<Void> own = rm.requestArea(x - RiverWatch.RADIUS, z - RiverWatch.RADIUS, x + RiverWatch.RADIUS, z + RiverWatch.RADIUS, 0);
            if (!own.isDone() || own.isCompletedExceptionally()) return null;
            List<int[]> missing = new ArrayList<>();
            Gauges find = new Gauges((rx, rz) -> {
                RegionMaps m = rm.areaReady(rx * size, rz * size, rx * size, rz * size, 0) ? rm.request(rx, rz).getNow(null) : null;
                if (m == null && Math.abs(rx - Math.floorDiv(x, size)) <= 1 && Math.abs(rz - Math.floorDiv(z, size)) <= 1
                        && missing.stream().noneMatch(r -> r[0] == rx && r[1] == rz)) missing.add(new int[] {rx, rz});
                return m;
            }, rm.settings.cellsPerRegion(), rm.settings.cellSize(), Gauges.Channels.BY_FLOW);
            List<Place> places = find.find(x, z, RiverWatch.RADIUS).stream().map(g -> find.place(g, WAY)).toList();
            for (int[] r : missing.subList(0, Math.min(2, missing.size()))) rm.request(r[0], r[1]);
            return new RiverWatch.Found(places, missing.isEmpty());
        };
    }
}
