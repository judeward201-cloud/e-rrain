package com.earthterrain.flood.write;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Runs a {@link FloodWriter} on every level (G3.1.3). It knows all loaded chunks, shows the {@link FloodWater} it is given and takes flood
 * water away where there is no flood (any more). With neither it does nothing but look through the palettes of chunks that load. Server thread.
 */
public final class FloodWriting implements FloodCells {
    /** Block changes per tick, server-wide (spec), and columns looked at. */
    private static final int BUDGET = 1500, LOOKS = 4096;
    /** To the players only: no neighbour reacts, so nothing pops off or starts to flow. */
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    private static final Map<ServerLevel, FloodWriting> LEVELS = new IdentityHashMap<>();

    private final ServerLevel level;
    private final FloodWriter writer;
    private final BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
    private final LongSet loaded = new LongOpenHashSet();
    private FloodWater water;
    /** Milliseconds of server time per tick lately and at worst, and blocks changed per tick lately. */
    private double millis, worst, changes;

    private FloodWriting(ServerLevel level) {
        this.level = level;
        writer = new FloodWriter(this, null);
    }

    public static void register(IEventBus game) {
        game.addListener((ChunkEvent.Load e) -> {
            if (e.getLevel() instanceof ServerLevel l && e.getChunk() instanceof LevelChunk c) of(l).load(c);
        });
        game.addListener((ChunkEvent.Unload e) -> {
            FloodWriting w = e.getLevel() instanceof ServerLevel l ? LEVELS.get(l) : null;
            if (w == null) return;
            w.loaded.remove(e.getChunk().getPos().toLong());
            w.writer.unload(e.getChunk().getPos().x, e.getChunk().getPos().z);
        });
        game.addListener((ServerTickEvent.Post e) -> {
            int left = BUDGET;
            for (FloodWriting w : LEVELS.values()) left -= w.tick(left);
        });
        game.addListener((LevelEvent.Unload e) -> LEVELS.remove(e.getLevel()));
        game.addListener((ServerStoppedEvent e) -> LEVELS.clear());
    }

    private static FloodWriting of(ServerLevel level) {
        return LEVELS.computeIfAbsent(level, FloodWriting::new);
    }

    /** Shows this water from now on, in place of any other, until it is {@link FloodWater#over}. */
    public static void show(ServerLevel level, FloodWater water) {
        FloodWriting w = of(level);
        w.water = water;
        w.millis = w.worst = w.changes = 0;
        w.writer.show(water);
        // Flood water in them is known already: it is looked for when a chunk loads, flood or not.
        for (long c : w.loaded) w.writer.load(ChunkPos.getX(c), ChunkPos.getZ(c));
    }

    /** What is shown now; null when there is no flood. */
    public static FloodWater shown(ServerLevel level) {
        FloodWriting w = LEVELS.get(level);
        return w == null ? null : w.water;
    }

    /** What this costs the server thread, for {@code /tc flood info}. */
    public static String cost(ServerLevel level) {
        FloodWriting w = of(level);
        return String.format("%.2f ms a tick (worst %.1f), %.0f blocks a tick, %s", w.millis, w.worst, w.changes,
                w.writer.dry() ? "no flood water in the loaded chunks" : "flood water in the loaded chunks");
    }

    private int tick(int budget) {
        if (water != null && water.over()) {
            water = null;
            writer.show(null);
        }
        if (writer.idle() || water != null && !water.refresh()) return 0;
        long t0 = System.nanoTime();
        int n = writer.tick(budget, LOOKS);
        double ms = (System.nanoTime() - t0) / 1e6;
        millis += (ms - millis) * 0.02;
        changes += (n - changes) * 0.02;
        worst = Math.max(worst * 0.999, ms);
        return n;
    }

    private void load(LevelChunk chunk) {
        int cx = chunk.getPos().x, cz = chunk.getPos().z;
        loaded.add(chunk.getPos().toLong());
        if (water != null) writer.load(cx, cz);
        for (int i = 0; i < chunk.getSectionsCount(); i++) {
            LevelChunkSection s = chunk.getSection(i);
            if (s.hasOnlyAir() || !s.maybeHas(FloodWriting::isFlood)) continue;
            int bottom = chunk.getSectionYFromSectionIndex(i) << 4;
            for (int n = 0; n < 4096; n++) {
                int x = n & 15, z = n >> 4 & 15, y = n >> 8;
                if (!isFlood(s.getBlockState(x, y, z))) continue;
                writer.load(cx, cz);
                writer.found(cx << 4 | x, bottom + y, cz << 4 | z);
            }
        }
    }

    private static boolean isFlood(BlockState s) {
        return s.is(FloodWaterBlock.BLOCK.get());
    }

    // ---- the world, as the writer sees it ----

    @Override
    public int get(int x, int y, int z) {
        LevelChunk c = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
        if (c == null || level.isOutsideBuildHeight(y)) return CLOSED;
        BlockState s = c.getBlockState(at.set(x, y, z));
        return s.isAir() ? OPEN : isFlood(s) ? FloodWaterBlock.eighths(s) : CLOSED;
    }

    @Override
    public void put(int x, int y, int z, int eighths) {
        level.setBlock(new BlockPos(x, y, z), eighths == 0 ? Blocks.AIR.defaultBlockState() : FloodWaterBlock.of(eighths), FLAGS);
    }

    @Override
    public int skyFrom(int x, int z) {
        return level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
    }

    @Override
    public boolean ready(int chunkX, int chunkZ) {
        return level.getChunkSource().getChunkNow(chunkX, chunkZ) != null;
    }
}
