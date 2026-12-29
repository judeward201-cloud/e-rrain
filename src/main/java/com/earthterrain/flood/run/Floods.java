package com.earthterrain.flood.run;

import com.earthterrain.EarthTerrain;
import com.earthterrain.flood.FloodConfig;
import com.earthterrain.flood.watch.FloodRate;
import com.earthterrain.flood.write.FloodWriting;
import com.earthterrain.gen.chunk.TerrainChunkGenerator;
import com.earthterrain.gen.region.RegionManager;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * The floods of the running game, one {@link FloodRunner} per dimension that has one: starts saved ones with the world, steps them, saves
 * them with it and ends them. Rivers near players flood by themselves if the setting {@link FloodConfig#howOften} is not NEVER. Server thread.
 */
public final class Floods {
    /** Most water a source may pour, blocks³ a second. */
    public static final double MOST = 8000;
    private static final int MARGIN_CELLS = 16; // region borders are warped by 160 blocks and blended over 320
    private static final Map<ServerLevel, FloodRunner> RUNNING = new HashMap<>();
    /** The weather for the rivers of the overworld, the only dimension that has any; null while none are watched. */
    private static RiverWeather weather;

    private Floods() {}

    public static void register(IEventBus game) {
        FloodWriting.register(game);
        game.addListener((LevelEvent.Load e) -> {
            if (e.getLevel() instanceof ServerLevel l && land(l) && Files.exists(file(l))) runner(l);
        });
        game.addListener((LevelEvent.Save e) -> {
            FloodRunner r = e.getLevel() instanceof ServerLevel l ? RUNNING.get(l) : null;
            if (r != null) r.save();
        });
        // Comes before the world's lock is given back, unlike ServerStoppedEvent.
        game.addListener((LevelEvent.Unload e) -> {
            if (e.getLevel() instanceof ServerLevel l) end(l);
        });
        game.addListener((ServerStoppedEvent e) -> {
            for (ServerLevel l : RUNNING.keySet().toArray(ServerLevel[]::new)) end(l);
        });
        game.addListener((ServerTickEvent.Post e) -> {
            if (e.getServer().getTickCount() % RiverWeather.EVERY == 0) watch(e.getServer());
            tick();
        });
    }

    /** Turns the flood watch on and off with the setting, and keeps it going. */
    private static void watch(MinecraftServer server) {
        ServerLevel l = server.overworld();
        if (FloodConfig.howOften() == FloodRate.NEVER) {
            weather = null;
            FloodRunner r = RUNNING.get(l);
            if (r != null) r.setWatching(false);
            return;
        }
        if (!land(l) || !l.tickRateManager().runsNormally()) return;
        FloodRunner r = runner(l);
        r.setWatching(true);
        if (weather == null || !weather.of(r)) weather = new RiverWeather(l, r);
        weather.tick();
    }

    private static void tick() {
        if (RUNNING.isEmpty()) return;
        for (ServerLevel l : RUNNING.keySet().toArray(ServerLevel[]::new)) {
            FloodRunner r = RUNNING.get(l);
            if (r.done()) {
                end(l);
                continue;
            }
            // The writer lets go of water that is over; the watch may start a new flood later.
            if (!r.over() && FloodWriting.shown(l) != r.water()) FloodWriting.show(l, r.water());
            if (l.tickRateManager().runsNormally()) r.tick();
        }
    }

    private static void end(ServerLevel level) {
        FloodRunner r = RUNNING.remove(level);
        if (weather != null && weather.of(r)) weather = null;
        if (r != null) r.close(); // deletes the file if the flood is over
    }

    private static boolean land(ServerLevel level) {
        return level.getChunkSource().getGenerator() instanceof TerrainChunkGenerator;
    }

    private static Path file(ServerLevel level) {
        ResourceLocation id = level.dimension().location();
        return level.getServer().getWorldPath(LevelResource.ROOT).resolve(EarthTerrain.MODID).resolve("floods")
                .resolve(id.getNamespace() + "." + id.getPath().replace('/', '.') + ".dat");
    }

    /** The flood of this dimension, or null. */
    public static FloodRunner get(ServerLevel level) {
        return RUNNING.get(level);
    }

    /** The land has changed its shape (a volcano lost its top): floods from now on go by the new one. */
    public static void landChanged() {
        for (FloodRunner r : RUNNING.values()) r.land().forget();
    }

    /** The one there is, or a new one. */
    private static FloodRunner runner(ServerLevel level) {
        return RUNNING.computeIfAbsent(level, l -> {
            RegionManager rm = ((TerrainChunkGenerator) l.getChunkSource().getGenerator()).manager();
            int margin = MARGIN_CELLS * rm.settings.cellSize();
            FloodRunner r = new FloodRunner(file(l), FloodLand.of(rm, (x0, z0, x1, z1) -> rm.requestArea(x0, z0, x1, z1, margin)),
                    l.dimension() == Level.OVERWORLD ? RiverWeather.finder(rm) : null, rm.settings.cellSize(),
                    (what, e) -> EarthTerrain.LOGGER.error("Flood in {}: {}", l.dimension().location(), what, e));
            FloodWriting.show(l, r.water()); // at once: else the first tick would take saved flood water for a leftover
            return r;
        });
    }

    /**
     * Starts a flood at the river nearest to a block. The river is looked for in the background; the answer may come on any thread, null if there is none.
     *
     * @param strength how many times what fits in the river's channel
     */
    public static CompletableFuture<FloodLand.River> startRiver(ServerLevel level, int x, int z, double strength) {
        if (!land(level)) throw new IllegalStateException("not the mod's own ground");
        FloodRunner r = runner(level);
        CompletableFuture<FloodLand.River> river = r.land().nearestRiver(x, z);
        r.start(river.thenApply(v -> v == null ? null : v.source(strength, MOST)));
        return river;
    }

    /** The weather for the watched rivers of this dimension, or null when none are watched. */
    static RiverWeather weather(ServerLevel level) {
        FloodRunner r = RUNNING.get(level);
        return r != null && weather != null && weather.of(r) ? weather : null;
    }

    /** Test tool: pours so many mm of water into the catchments of all watched rivers, without rain in the world. False when none are watched. */
    public static boolean rain(ServerLevel level, double mm) {
        RiverWeather w = weather(level);
        if (w != null) w.rain(mm);
        return w != null;
    }

    /** What the watch costs, as text; empty when no rivers are watched. */
    public static String watchCost(ServerLevel level) {
        RiverWeather w = weather(level);
        return w == null ? "" : w.cost();
    }

    /** Whether floods can run in this dimension. */
    public static boolean possible(ServerLevel level) {
        return land(level);
    }
}
