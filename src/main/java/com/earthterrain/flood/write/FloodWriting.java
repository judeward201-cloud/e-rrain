package com.earthterrain.flood.write;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Runs a {@link FloodWriter} on a level (G3.1.3). Switched off: nothing listens to the game until somebody calls {@link #start},
 * and so far only the test command does.
 */
public final class FloodWriting implements FloodCells {
    /** Block changes per tick, server-wide (spec), and columns looked at. */
    private static final int BUDGET = 1500, LOOKS = 4096;
    /** To the players only: no neighbour reacts, so nothing pops off or starts to flow. */
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    private static FloodWriting running;

    private final ServerLevel level;
    private final FloodWriter writer;
    private final BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();

    private FloodWriting(ServerLevel level, FloodWater water) {
        this.level = level;
        writer = new FloodWriter(this, water);
    }

    /** Shows this water from now on (server thread). Flood water already in the loaded chunks is taken over. */
    public static void start(ServerLevel level, FloodWater water) {
        stop();
        FloodWriting w = new FloodWriting(level, water);
        int r = level.getServer().getPlayerList().getViewDistance() + 1;
        for (ServerPlayer p : level.players()) {
            for (int cx = p.chunkPosition().x - r; cx <= p.chunkPosition().x + r; cx++) {
                for (int cz = p.chunkPosition().z - r; cz <= p.chunkPosition().z + r; cz++) {
                    LevelChunk c = level.getChunkSource().getChunkNow(cx, cz);
                    if (c != null) w.load(c);
                }
            }
        }
        running = w;
        NeoForge.EVENT_BUS.register(w);
    }

    /** Stops where it is. The water stays in the world until a writer runs again. */
    public static void stop() {
        if (running != null) NeoForge.EVENT_BUS.unregister(running);
        running = null;
    }

    public static boolean isRunning() {
        return running != null;
    }

    /** Whether no loaded chunk holds flood water any more. */
    public static boolean dry() {
        return running == null || running.writer.dry();
    }

    private void load(LevelChunk chunk) {
        int cx = chunk.getPos().x, cz = chunk.getPos().z;
        writer.load(cx, cz);
        for (int i = 0; i < chunk.getSectionsCount(); i++) {
            LevelChunkSection s = chunk.getSection(i);
            if (s.hasOnlyAir() || !s.maybeHas(FloodWriting::isFlood)) continue;
            int bottom = chunk.getSectionYFromSectionIndex(i) << 4;
            for (int n = 0; n < 4096; n++) {
                int x = n & 15, z = n >> 4 & 15, y = n >> 8;
                if (isFlood(s.getBlockState(x, y, z))) writer.found(cx << 4 | x, bottom + y, cz << 4 | z);
            }
        }
    }

    private static boolean isFlood(BlockState s) {
        return s.is(FloodWaterBlock.BLOCK.get());
    }

    @SubscribeEvent
    public void tick(ServerTickEvent.Post e) {
        writer.tick(BUDGET, LOOKS);
    }

    @SubscribeEvent
    public void chunkLoaded(ChunkEvent.Load e) {
        if (e.getLevel() == level && e.getChunk() instanceof LevelChunk c) load(c);
    }

    @SubscribeEvent
    public void chunkUnloaded(ChunkEvent.Unload e) {
        if (e.getLevel() == level) writer.unload(e.getChunk().getPos().x, e.getChunk().getPos().z);
    }

    @SubscribeEvent
    public void serverStopped(ServerStoppedEvent e) {
        stop();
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
