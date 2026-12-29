package com.earthterrain.hazard;

import com.earthterrain.hazard.core.BlizzardAhead;
import com.earthterrain.hazard.core.Hazard;
import com.earthterrain.weather.core.SurfaceWeather;
import com.earthterrain.weather.core.WeatherGrids;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/** Looks some minutes ahead for a blizzard over each player where it is cold (G2.5.1.3). The runs go to the forecast's thread; the server only copies the weather. */
public final class BlizzardWatch {
    private BlizzardWatch() {}

    /** Ticks between two looks, and after which one is too old. */
    private static final int EVERY = 400, OLD = 1200;
    /** Warmer than this (°C) no snowstorm comes within minutes. */
    private static final double COLD = 6;

    private record Seen(BlizzardAhead ahead, long at) {}

    private static final Map<UUID, Seen> SEEN = new ConcurrentHashMap<>();
    private static long next;
    static volatile long lastMicros;

    /** Server thread, only while no weather step runs. */
    public static void look(ServerLevel level, WeatherGrids now, SurfaceWeather.Snapshots weather, Executor worker) {
        long time = level.getGameTime();
        if (time < next && next - time <= EVERY || !HazardConfig.on(Hazard.BLIZZARD)) return;
        next = time + EVERY;
        SEEN.keySet().removeIf(id -> level.getPlayerByUUID(id) == null);
        int sea = level.getSeaLevel();
        for (ServerPlayer p : level.players()) {
            int x = p.getBlockX(), y = p.getBlockY(), z = p.getBlockZ();
            UUID id = p.getUUID();
            SurfaceWeather.Column c = weather.at(x, y - sea, z);
            WeatherGrids copy = c == null || c.tempC() > COLD ? null : now.copyAt(x, z, time);
            if (copy == null) {
                SEEN.remove(id);
                continue;
            }
            worker.execute(() -> {
                long t0 = System.nanoTime();
                SEEN.put(id, new Seen(BlizzardAhead.look(copy, x, y, z, sea), time));
                lastMicros = (System.nanoTime() - t0) / 1000;
            });
        }
    }

    /** What sky and wind show of one that is coming for a player, 0 if none is. */
    static double signs(UUID id, long time) {
        Seen s = SEEN.get(id);
        return s == null || Math.abs(time - s.at) > OLD ? 0 : s.ahead.signs((time - s.at) / 20.0);
    }

    /** For /tc hazard info. */
    static String about(UUID id, long time) {
        Seen s = id == null ? null : SEEN.get(id);
        if (s == null || Math.abs(time - s.at) > OLD) return "nothing looked ahead for (too warm, or no player)";
        String what = s.ahead.power() <= 0 ? "none within 4 minutes" : String.format("strength %.2f in %.0f s", s.ahead.power(), Math.max(0, s.ahead.seconds() - (time - s.at) / 20.0));
        return what + String.format(" (looked in %.1f ms on the forecast's thread)", lastMicros / 1000.0);
    }

    static void clear() {
        SEEN.clear();
        next = 0;
    }
}
