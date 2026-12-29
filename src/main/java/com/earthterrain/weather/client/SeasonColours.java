package com.earthterrain.weather.client;

import com.earthterrain.EarthTerrain;
import com.earthterrain.weather.core.Foliage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.FoliageColor;
import net.minecraft.world.level.GrassColor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;

/**
 * Grass and leaf colours by season (G2.2.2.2). The vanilla biome tint stays the base; the server's per-cell season
 * state ({@link Foliage.Patch}) shifts it. What is drawn moves toward the server's patch in steps of 1/8, and after
 * each step the loaded chunks are re-meshed a few columns per tick, nearest first, so a change never re-renders the
 * whole view in one frame. Without the server's data (vanilla or older server) the colours are vanilla's.
 */
@EventBusSubscriber(modid = EarthTerrain.MODID, value = Dist.CLIENT)
public final class SeasonColours {
    private SeasonColours() {}

    /** Most a cell's drawn value moves per redraw sweep. */
    static final float STEP = 0.125f;
    /** A difference smaller than this is not worth a redraw. */
    static final float REDRAW_AT = 0.03f;
    /** Chunk columns re-meshed per tick during a sweep. */
    static final int COLUMNS_PER_TICK = 3;

    private static volatile Foliage.Patch target = Foliage.Patch.EMPTY;
    /** Read by the chunk meshing threads. */
    private static volatile Foliage.Patch shown = Foliage.Patch.EMPTY;
    private static int[] sweep; // chunk columns (x, z pairs) still to re-mesh
    private static int sweepAt;
    private static ClientLevel sweepLevel;
    private static long sweepNanos;
    private static int sweepColumns;
    private static int sweepsLogged;

    public static void receive(Foliage.Patch p) {
        target = p;
    }

    @SubscribeEvent
    public static void colours(RegisterColorHandlersEvent.Block e) {
        e.register((state, level, pos, tint) -> level == null || pos == null ? GrassColor.getDefaultColor()
                        : grass(BiomeColors.getAverageGrassColor(level, lower(state, pos)), pos),
                Blocks.GRASS_BLOCK, Blocks.SHORT_GRASS, Blocks.FERN, Blocks.POTTED_FERN, Blocks.TALL_GRASS, Blocks.LARGE_FERN);
        e.register((state, level, pos, tint) -> level == null || pos == null ? FoliageColor.getDefaultColor()
                        : leaf(BiomeColors.getAverageFoliageColor(level, pos), pos),
                Blocks.OAK_LEAVES, Blocks.JUNGLE_LEAVES, Blocks.ACACIA_LEAVES, Blocks.DARK_OAK_LEAVES, Blocks.VINE, Blocks.MANGROVE_LEAVES);
        e.register((state, level, pos, tint) -> pos == null ? FoliageColor.getEvergreenColor()
                : Foliage.evergreen(FoliageColor.getEvergreenColor(), shown.leafAt(pos.getX(), pos.getZ())), Blocks.SPRUCE_LEAVES);
        e.register((state, level, pos, tint) -> pos == null ? FoliageColor.getBirchColor()
                : Foliage.birch(FoliageColor.getBirchColor(), shown.leafAt(pos.getX(), pos.getZ()),
                        Foliage.treeHash(pos.getX(), pos.getY(), pos.getZ())), Blocks.BIRCH_LEAVES);
    }

    private static BlockPos lower(BlockState state, BlockPos pos) {
        return state.hasProperty(DoublePlantBlock.HALF) && state.getValue(DoublePlantBlock.HALF) == DoubleBlockHalf.UPPER ? pos.below() : pos;
    }

    static int grass(int base, BlockPos pos) {
        return Foliage.grass(base, shown.dryAt(pos.getX(), pos.getZ()));
    }

    static int leaf(int base, BlockPos pos) {
        return Foliage.leaf(base, shown.leafAt(pos.getX(), pos.getZ()), Foliage.treeHash(pos.getX(), pos.getY(), pos.getZ()));
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post e) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) {
            target = shown = Foliage.Patch.EMPTY;
            sweep = null;
            return;
        }
        if (sweep != null) {
            if (sweepLevel != level) { sweep = null; return; }
            long t0 = System.nanoTime();
            for (int n = 0; n < COLUMNS_PER_TICK && sweepAt < sweep.length; n++, sweepAt += 2) remesh(mc, level, sweep[sweepAt], sweep[sweepAt + 1]);
            sweepNanos += System.nanoTime() - t0;
            if (sweepAt >= sweep.length) {
                // the first few sweeps and any slow one are logged, so the cost shows without a JVM flag (G2.2.2.6)
                if (Boolean.getBoolean("earth_terrain.foliageLog") || sweepsLogged++ < 6 || sweepNanos > 5_000_000L)
                    EarthTerrain.LOGGER.info("Season colours: re-meshed {} columns, {} us on the main thread", sweepColumns, sweepNanos / 1000);
                sweep = null;
            }
            return;
        }
        Foliage.Patch t = target, s = shown;
        if (t.w() == 0) return;
        if (s.w() == 0) { shown = t; startSweep(mc, level); return; } // first data: chunks drawn so far were vanilla green
        if (s.ci0() != t.ci0() || s.cj0() != t.cj0() || t.maxDiff(s) > REDRAW_AT || s.maxDiff(t) > REDRAW_AT) {
            Foliage.Patch next = s.stepToward(t, STEP);
            boolean redraw = next.maxDiff(s) > REDRAW_AT || s.maxDiff(next) > REDRAW_AT;
            shown = next;
            if (redraw) startSweep(mc, level);
        }
    }

    private static void startSweep(Minecraft mc, ClientLevel level) {
        if (mc.player == null) return;
        int r = mc.options.getEffectiveRenderDistance() + 1;
        int px = mc.player.chunkPosition().x, pz = mc.player.chunkPosition().z;
        // nearest first: ring by ring
        int[] cols = new int[(2 * r + 1) * (2 * r + 1) * 2];
        int k = 0;
        for (int d = 0; d <= r; d++)
            for (int dz = -d; dz <= d; dz++)
                for (int dx = -d; dx <= d; dx++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != d) continue;
                    cols[k++] = px + dx;
                    cols[k++] = pz + dz;
                }
        sweep = cols;
        sweepAt = 0;
        sweepLevel = level;
        sweepNanos = 0;
        sweepColumns = k / 2;
    }

    private static void remesh(Minecraft mc, ClientLevel level, int cx, int cz) {
        LevelChunk c = level.getChunkSource().getChunk(cx, cz, false);
        if (c == null) return;
        var sections = c.getSections();
        int min = level.getMinSection();
        for (int i = 0; i < sections.length; i++) {
            if (sections[i].hasOnlyAir()) continue;
            mc.levelRenderer.setSectionDirty(cx, min + i, cz);
        }
    }
}
