package com.earthterrain.flood.run;

import com.earthterrain.EarthTerrain;
import com.earthterrain.flood.write.FloodWriting;
import com.earthterrain.gen.chunk.TerrainChunkGenerator;
import com.earthterrain.gen.region.RegionManager;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * The floods of the running game, one {@link FloodRunner} per dimension that has one: starts saved ones with the world, steps them, saves
 * them with it and ends them. Nothing here starts a flood by itself; so far only {@code /tc flood start} does. Server thread.
 */
public final class Floods {
    /** Most water a source may pour, blocks³ a second. */
    public static final double MOST = 8000;
    private static final int MARGIN_CELLS = 16; // region borders are warped by 160 blocks and blended over 320
    private static final Map<ServerLevel, FloodRunner> RUNNING = new HashMap<>();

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
        game.addListener((ServerTickEvent.Post e) -> tick());
    }

    private static void tick() {
        if (RUNNING.isEmpty()) return;
        for (ServerLevel l : RUNNING.keySet().toArray(ServerLevel[]::new)) {
            FloodRunner r = RUNNING.get(l);
            if (r.over()) end(l);
            else if (l.tickRateManager().runsNormally()) r.tick();
        }
    }

    private static void end(ServerLevel level) {
        FloodRunner r = RUNNING.remove(level);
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

    /** The one there is, or a new one. */
    private static FloodRunner runner(ServerLevel level) {
        return RUNNING.computeIfAbsent(level, l -> {
            RegionManager rm = ((TerrainChunkGenerator) l.getChunkSource().getGenerator()).manager();
            int margin = MARGIN_CELLS * rm.settings.cellSize();
            FloodRunner r = new FloodRunner(file(l), FloodLand.of(rm, (x0, z0, x1, z1) -> rm.requestArea(x0, z0, x1, z1, margin)),
                    (what, e) -> EarthTerrain.LOGGER.error("Flood in {}: {}", l.dimension().location(), what, e));
            FloodWriting.show(l, r.water());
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

    /** Whether floods can run in this dimension. */
    public static boolean possible(ServerLevel level) {
        return land(level);
    }
}
