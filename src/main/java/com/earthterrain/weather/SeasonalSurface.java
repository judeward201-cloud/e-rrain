package com.earthterrain.weather;

import com.earthterrain.volcano.run.Flows;
import com.earthterrain.weather.core.BuriedColumns;
import com.earthterrain.weather.core.ClearedColumns;
import com.earthterrain.weather.core.GroundSnow;
import com.earthterrain.weather.core.SurfaceWeather;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.Fluids;
import com.earthterrain.EarthTerrain;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Lays and melts snow layers and surface ice around players from the simulated weather (G2.2.2), so the snow line comes
 * down in winter and goes back up in spring. Snow is handled a whole chunk at a time: a chunk that loads gets the snowpack
 * its cell already has at once, and a few chunks in view of each player grow every tick by one layer toward their target or melt what is
 * due. After skipped days every chunk catches up at once with the snow that fell and melted in them. How deep it lies and in which order it melts follows the bare ground ({@link GroundSnow}); small plants are buried
 * and come back ({@link BuriedPlants}); snow that was taken away stays gone until it snows again ({@link ClearedSnow}). Ice still visits one random column of about one chunk in sixteen per tick, like
 * vanilla. Only snow layers open to the sky or under leaves, and those
 * a roof was built over later ({@link #meltRoofed}), change (never snow blocks, powder snow or other blocks), and
 * only ice that lies on water.
 */
public final class SeasonalSurface {
    private SeasonalSurface() {}

    /** Snow and ice change this many chunks around each player, or in the whole view where that is more. */
    private static final int RADIUS = 8;
    /** Most columns looked at for ice per player and tick: a view of 16 chunks at the full rate. */
    private static final int ICE_PER_TICK = 68;

    /** The last jump in time all loaded chunks were queued for. */
    private static long skipQueued;
    /** Loaded chunks filled per tick, at most. */
    private static final int FILL_PER_TICK = 8;
    /** No further chunk is filled in a tick after this long: a chunk catching up with skipped days takes ~3 ms. */
    private static final long FILL_NANOS = 5_000_000;

    private static final ConcurrentLinkedQueue<Long> loaded = new ConcurrentLinkedQueue<>();
    /** Loaded chunks with no weather over them yet: a player whose grid still waits for terrain (server thread). */
    private static final java.util.ArrayDeque<Long> waiting = new java.util.ArrayDeque<>();
    private static long fillNanos, fills, lastReport;

    /** The land of chunks near players, kept for a while: the ground rarely changes (server thread). */
    private static final int LAND_KEPT = 4500, LAND_TICKS = 12000;
    private static final LinkedHashMap<Long, Ground> lands = new LinkedHashMap<>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, Ground> e) {
            return size() > LAND_KEPT;
        }
    };

    private static final class Ground {
        final int[] y = new int[256]; // the ground block of each column
        final boolean[] warmBiome = new boolean[16]; // per 4x4 columns
        int lowest = Integer.MAX_VALUE;
        GroundSnow.Land land;
        long made, slot; // game time it was read, last melt slot done
    }

    /** A chunk was loaded or generated: it gets its cell's snowpack in a later tick. Any thread. */
    public static void chunkLoaded(ServerLevel level, ChunkPos pos) {
        if (level.dimension() == net.minecraft.world.level.Level.OVERWORLD) loaded.add(pos.toLong());
    }

    public static void clear() {
        loaded.clear();
        waiting.clear();
        lands.clear();
        skipQueued = 0;
    }

    /** Looks again at the chunks that had no weather; those unloaded meanwhile drop out. */
    static void retryWaiting() {
        loaded.addAll(waiting);
        waiting.clear();
    }

    static void tick(ServerLevel level, SurfaceWeather.Snapshots weather, int maxLayers) {
        RandomSource r = level.random;
        long t0 = System.nanoTime();
        int filled = 0;
        int view = Math.max(RADIUS, level.getServer().getPlayerList().getViewDistance()), across = 2 * view + 1;
        long skip = weather.lastSkip();
        if (skip != 0 && skip != skipQueued) {
            skipQueued = skip;
            for (int d = 0; d <= view; d++) for (var p : level.players()) { // rings, nearest first
                ChunkPos c = p.chunkPosition();
                for (int dz = -d; dz <= d; dz++) for (int dx = -d; dx <= d; dx += Math.abs(dz) == d ? 1 : 2 * d) {
                    if (level.getChunkSource().getChunkNow(c.x + dx, c.z + dz) != null) loaded.add(ChunkPos.asLong(c.x + dx, c.z + dz));
                }
            }
        }
        for (int i = 0; i < FILL_PER_TICK && System.nanoTime() - t0 < FILL_NANOS; i++) {
            Long c = loaded.poll();
            if (c == null) break;
            LevelChunk chunk = level.getChunkSource().getChunkNow(ChunkPos.getX(c), ChunkPos.getZ(c));
            if (chunk == null) continue;
            // No weather there yet, or a neighbour whose ground it needs isn't loaded: try again later.
            if (pass(level, weather, chunk, maxLayers, GroundSnow.MOST)) filled++;
            else waiting.add(c);
        }
        for (var p : level.players()) {
            ChunkPos c = p.chunkPosition();
            // All chunks in view alike, also those that don't tick: a smaller area showed as a straight edge in the snow.
            for (int i = GroundSnow.visits(view); i > 0; i--) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(c.x + r.nextInt(across) - view, c.z + r.nextInt(across) - view);
                if (chunk == null) continue;
                pass(level, weather, chunk, maxLayers, 1);
                filled++;
            }
        }
        if (filled > 0) { fillNanos += System.nanoTime() - t0; fills += filled; }
        long now = level.getGameTime();
        if (now - lastReport >= 6000 && fills > 0) {
            EarthTerrain.LOGGER.info("Seasonal snow: {} chunk fills, {} us each, {} us per tick", fills,
                    fillNanos / 1000 / fills, fillNanos / 1000 / Math.max(1, now - lastReport));
            fillNanos = 0; fills = 0; lastReport = now;
        }
        for (var p : level.players()) {
            ChunkPos c = p.chunkPosition();
            for (int i = 0; i < Math.min(ICE_PER_TICK, across * across / 16); i++) {
                int cx = c.x + r.nextInt(across) - view, cz = c.z + r.nextInt(across) - view;
                if (level.getChunkSource().getChunkNow(cx, cz) == null) continue;
                visit(level, weather, (cx << 4) + r.nextInt(16), (cz << 4) + r.nextInt(16), r);
            }
        }
    }

    /** Ice on one column. */
    private static void visit(ServerLevel level, SurfaceWeather.Snapshots weather, int x, int z, RandomSource r) {
        BlockPos top = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, new BlockPos(x, 0, z));
        SurfaceWeather.Column w = weather.at(x + 0.5, top.getY() - level.getSeaLevel(), z + 0.5);
        if (w == null) return;
        BlockPos below = top.below();
        BlockState ground = level.getBlockState(below);
        if (ground.is(Blocks.ICE)) {
            if (iceOnWater(level, below.below()) && SurfaceWeather.thaws(w, r.nextDouble())) {
                level.setBlockAndUpdate(below, Blocks.WATER.defaultBlockState());
            }
        } else if (ground.getBlock() instanceof LiquidBlock && ground.getFluidState().is(Fluids.WATER)
                && SurfaceWeather.freezes(w) && level.getBrightness(LightLayer.BLOCK, below) < 10 && atEdge(level, below)
                && !Flows.warm(ChunkPos.asLong(below), level.getGameTime())) {
            level.setBlockAndUpdate(below, Blocks.ICE.defaultBlockState());
        }
    }

    /**
     * Brings a chunk's snow up to date: every column grows toward the depth its weather and land allow, by at most
     * {@code step} layers, and loses the layers that melted since the last pass. False if it can't be done yet.
     */
    private static boolean pass(ServerLevel level, SurfaceWeather.Snapshots weather, LevelChunk chunk, int maxLayers, int step) {
        int bx = chunk.getPos().getMinBlockX(), bz = chunk.getPos().getMinBlockZ(), sea = level.getSeaLevel();
        SurfaceWeather.Column a = weather.at(bx, 0, bz), b = weather.at(bx + 16, 0, bz), c = weather.at(bx, 0, bz + 16), d = weather.at(bx + 16, 0, bz + 16);
        if (a == null || b == null || c == null || d == null) return false;
        boolean grows = Math.max(Math.max(a.snowCm(), b.snowCm()), Math.max(c.snowCm(), d.snowCm())) >= 2
                || Math.max(Math.max(a.precip(), b.precip()), Math.max(c.precip(), d.precip())) > SurfaceWeather.FALLS;
        ClearedColumns cleared = ClearedSnow.of(chunk, k -> mix(a.snowCm(), b.snowCm(), c.snowCm(), d.snowCm(),
                ((k & 15) + 0.5) / 16, ((k >> 4) + 0.5) / 16));
        long now = level.getGameTime(), slot = GroundSnow.slot(now);
        long skip = weather.skipId(bx + 8, bz + 8);
        boolean behind = skip != 0 && !ClearedSnow.caughtUp(chunk, skip);
        Ground g = lands.get(chunk.getPos().toLong());
        boolean fresh = g != null && now - g.made < LAND_TICKS && now >= g.made;
        if (behind && step == 1 && !loaded.isEmpty()) return true; // its turn in the queue comes, within the time limit
        if (!grows && !behind && fresh && g.slot >= slot) return true; // nothing lies or falls, nothing to melt yet: the usual case
        if (!fresh) {
            Ground read = readGround(level, chunk);
            if (read == null) return false;
            read.made = now;
            read.slot = g == null ? slot : Math.min(slot, g.slot);
            lands.put(chunk.getPos().toLong(), g = read);
        }
        if (behind) {
            catchUp(level, weather, chunk, g, maxLayers);
            ClearedSnow.setCaughtUp(chunk, skip);
            g.slot = slot;
            cleared = ClearedSnow.of(chunk, k -> weather.leastSnowCm(bx + (k & 15) + 0.5, bz + (k >> 4) + 0.5));
        }
        long from = Math.max(g.slot + 1, slot - 40); // at most two rounds of melt to catch up
        g.slot = slot;
        BuriedColumns buried = BuriedPlants.of(chunk);
        double warmestC = Math.max(Math.max(a.tempC(), b.tempC()), Math.max(c.tempC(), d.tempC()))
                - ((buried == null ? g.lowest : buried.lowest(g.lowest)) - sea) * SurfaceWeather.LAPSE;
        boolean melts = from <= slot && warmestC + 3 > 1; // sun, slope and noise never add 3 °C
        if (melts || cleared != null) BuriedPlants.comeUpWhereCleared(level, chunk);
        if (!grows && !melts) return true;

        Heightmap top = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.MOTION_BLOCKING);
        Heightmap noLeaves = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int lz = 0; lz < 16; lz++) for (int lx = 0; lx < 16; lx++) {
            int k = lz * 16 + lx, y = top.getFirstAvailable(lx, lz), bare = noLeaves.getFirstAvailable(lx, lz);
            double fx = (lx + 0.5) / 16, fz = (lz + 0.5) / 16;
            double air = mix(a.tempC(), b.tempC(), c.tempC(), d.tempC(), fx, fz) - (y - sea) * SurfaceWeather.LAPSE;
            float warm = g.land.warm()[k], hold = g.land.hold()[k], order = g.land.order()[k];
            boolean onGround = y == g.y[k] + 1;
            double depth = 0;
            if (grows) {
                double pack = mix(a.snowCm(), b.snowCm(), c.snowCm(), d.snowCm(), fx, fz), falls = mix(a.precip(), b.precip(), c.precip(), d.precip(), fx, fz);
                float holds = onGround ? hold : 1;
                boolean warmBiome = g.warmBiome[(lz >> 2) * 4 + (lx >> 2)];
                depth = cleared != null && cleared.has(k)
                        ? GroundSnow.depthAgain(air, pack, falls, warm, holds, warmBiome, maxLayers, cleared.oldCm(k), cleared.left(k))
                        : GroundSnow.depth(air, pack, falls, warm, holds, warmBiome, maxLayers);
            }
            int gone = 0;
            if (melts) for (long s = from; s <= slot; s++) if (GroundSnow.melts(s, order, air + warm)) gone++;
            if (depth < 0.5 && gone == 0) continue;
            // Branches and roofs carry the plain pack, not the land's drifts; leaves one layer.
            int layers = GroundSnow.layers(depth);
            column(level, chunk, pos.set(bx + lx, y, bz + lz), y > bare ? Math.min(1, layers) : layers, gone, step);
            if (y > bare && bare == g.y[k] + 1) {
                column(level, chunk, pos.set(bx + lx, bare, bz + lz), GroundSnow.underLeaves(depth * hold), gone, step);
            }
        }
        GroundSnow.Land land = g.land;
        if (melts) meltRoofed(level, chunk, g, (column, y) -> {
            double air = mix(a.tempC(), b.tempC(), c.tempC(), d.tempC(), ((column & 15) + 0.5) / 16, ((column >> 4) + 0.5) / 16) - (y - sea) * SurfaceWeather.LAPSE;
            int gone = 0;
            for (long s = from; s <= slot; s++) if (GroundSnow.melts(s, land.order()[column], air + land.warm()[column])) gone++;
            return gone;
        });
        return true;
    }

    /** Layers melted in a column (z * 16 + x) at height y. */
    private interface Melted {
        int layers(int column, int y);
    }

    /**
     * Snow that had a roof built over it melts like the snow outside, but none falls there (G2.2.2.13). Only snow kept in
     * {@link BuriedPlants}: what a player laid under a roof stays.
     */
    private static void meltRoofed(ServerLevel level, LevelChunk chunk, Ground g, Melted melted) {
        BuriedColumns buried = BuriedPlants.of(chunk);
        if (buried == null) return;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int k : buried.columns()) {
            int lx = k & 15, lz = k >> 4, y = buried.y(k);
            // getHeight is one below the first free block
            int top = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, lx, lz) + 1, bare = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, lx, lz) + 1;
            if (BuriedColumns.open(y, top, bare, g.y[k])) continue;
            int gone = melted.layers(k, y);
            if (gone > 0) column(level, chunk, pos.set(chunk.getPos().getMinBlockX() + lx, y, chunk.getPos().getMinBlockZ() + lz), 0, gone, 0);
        }
    }

    /** Lays the snow that fell in skipped days and takes away what melted in them. */
    private static void catchUp(ServerLevel level, SurfaceWeather.Snapshots weather, LevelChunk chunk, Ground g, int maxLayers) {
        int bx = chunk.getPos().getMinBlockX(), bz = chunk.getPos().getMinBlockZ(), sea = level.getSeaLevel();
        Heightmap top = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.MOTION_BLOCKING);
        Heightmap noLeaves = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int k = 0; k < 256; k++) {
            int lx = k & 15, lz = k >> 4, y = top.getFirstAvailable(lx, lz), bare = noLeaves.getFirstAvailable(lx, lz);
            double warm = g.land.warm()[k], hold = g.land.hold()[k], order = g.land.order()[k];
            // In a warm biome snow lies only in a real cold snap, whatever the shade.
            if (g.warmBiome[(lz >> 2) * 4 + (lx >> 2)]) warm = Math.max(warm, 0) + 0.5 - SurfaceWeather.WARM_SNOW_MAX_C;
            SurfaceWeather.Skipped s = weather.skippedAt(bx + lx + 0.5, y - sea, bz + lz + 0.5, warm);
            if (s == null || s.gone() <= 0 && s.fresh() <= 0) continue;
            boolean crown = y > bare;
            settle(level, chunk, pos.set(bx + lx, y, bz + lz), s, order, y == g.y[k] + 1 ? hold : 1, crown ? 1 : maxLayers);
            if (crown && bare == g.y[k] + 1) {
                settle(level, chunk, pos.set(bx + lx, bare, bz + lz),
                        new SurfaceWeather.Skipped(s.gone(), GroundSnow.underLeaves(Math.min(maxLayers, s.fresh()) * hold)), order, 1, 1);
            }
        }
        meltRoofed(level, chunk, g, (column, y) -> {
            SurfaceWeather.Skipped s = weather.skippedAt(bx + (column & 15) + 0.5, y - sea, bz + (column >> 4) + 0.5, g.land.warm()[column]);
            return s == null ? 0 : GroundSnow.MOST - GroundSnow.afterSkip(GroundSnow.MOST, new SurfaceWeather.Skipped(s.gone(), 0), g.land.order()[column], 1, 0);
        });
    }

    private static void settle(ServerLevel level, LevelChunk chunk, BlockPos pos, SurfaceWeather.Skipped s, double order, double holds, int max) {
        BlockState at = chunk.getBlockState(pos);
        int now = at.is(Blocks.SNOW) ? at.getValue(SnowLayerBlock.LAYERS) : 0, then = GroundSnow.afterSkip(now, s, order, holds, max);
        if (then > now) column(level, chunk, pos, then, 0, GroundSnow.MOST);
        else if (then < now) column(level, chunk, pos, 0, now - then, 0);
    }

    /**
     * One layer more of drifted snow (G2.5.1.3) at the first free block of a column, if it freezes there and less lies than {@code target} says for a deepest drift
     * of so many layers. By the same rules as all snow of the weather, so it buries plants, spares crops, and melts and comes back like the rest.
     */
    public static boolean drift(ServerLevel level, LevelChunk chunk, BlockPos pos, SurfaceWeather.Column weather, java.util.function.IntUnaryOperator target) {
        if (!WeatherConfig.seasonalSnow() || weather.tempC() > 0) return false;
        int to = target.applyAsInt(Math.min(GroundSnow.MOST, 2 * WeatherConfig.maxSnowLayers()));
        if (to <= 0) return false;
        BlockState before = chunk.getBlockState(pos);
        column(level, chunk, pos, to, 0, 1);
        return chunk.getBlockState(pos) != before;
    }

    /** One place where snow can lie: grows toward {@code target}, or loses {@code gone} layers. */
    private static void column(ServerLevel level, LevelChunk chunk, BlockPos pos, int target, int gone, int step) {
        BlockState at = chunk.getBlockState(pos);
        boolean snow = at.is(Blocks.SNOW);
        int layers = snow ? at.getValue(SnowLayerBlock.LAYERS) : 0;
        if (layers < target) {
            if (!snow && !at.isAir() && !BuriedPlants.canBury(chunk, pos, at, target) || level.getBrightness(LightLayer.BLOCK, pos) >= 10) return;
            BlockState next = Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, Math.min(target, layers + step));
            if (!next.canSurvive(level, pos)) return;
            if (!snow) {
                BuriedPlants.bury(chunk, pos, at);
                BuriedPlants.removeTop(level, pos, at);
            }
            ClearedSnow.setByWeather(level, pos.immutable(), next);
        } else if (snow && gone > 0 && target == 0) {
            BlockState next = layers > gone ? at.setValue(SnowLayerBlock.LAYERS, layers - gone) : BuriedPlants.comeBack(level, chunk, pos);
            ClearedSnow.setByWeather(level, pos.immutable(), next);
            BuriedPlants.growTop(level, pos.immutable(), next);
        }
    }

    private static double mix(double a, double b, double c, double d, double fx, double fz) {
        return (a + (b - a) * fx) * (1 - fz) + (c + (d - c) * fx) * fz;
    }

    /** The bare ground in and around a chunk, or null while a neighbour isn't loaded. */
    private static Ground readGround(ServerLevel level, LevelChunk chunk) {
        ChunkPos p = chunk.getPos();
        LevelChunk[] near = new LevelChunk[9];
        for (int i = 0; i < 9; i++) {
            near[i] = i == 4 ? chunk : level.getChunkSource().getChunkNow(p.x + i % 3 - 1, p.z + i / 3 - 1);
            if (near[i] == null) return null;
        }
        int m = GroundSnow.MARGIN;
        int[] h = new int[GroundSnow.SIDE * GroundSnow.SIDE];
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int z = -m; z < 16 + m; z++) for (int x = -m; x < 16 + m; x++) {
            LevelChunk c = near[((z >> 4) + 1) * 3 + (x >> 4) + 1];
            int y = c.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15);
            h[(z + m) * GroundSnow.SIDE + x + m] = groundBelow(c, pos.set(p.getMinBlockX() + x, y, p.getMinBlockZ() + z));
        }
        Ground g = new Ground();
        for (int k = 0; k < 256; k++) g.lowest = Math.min(g.lowest, g.y[k] = h[((k >> 4) + m) * GroundSnow.SIDE + (k & 15) + m]);
        for (int q = 0; q < 16; q++) {
            int y = g.y[(q >> 2) * 64 + 32 + (q & 3) * 4 + 2];
            g.warmBiome[q] = chunk.getNoiseBiome((p.getMinBlockX() >> 2) + (q & 3), y >> 2, (p.getMinBlockZ() >> 2) + (q >> 2)).value().getBaseTemperature() >= SurfaceWeather.WARM_BIOME;
        }
        g.land = GroundSnow.land(h, p.getMinBlockX(), p.getMinBlockZ());
        return g;
    }

    /** Height of the ground at or below {@code pos}: down through trunks, branches, plants and snow. Moves {@code pos}. */
    public static int groundBelow(BlockGetter level, BlockPos.MutableBlockPos pos) {
        int y = pos.getY();
        for (int i = 0; i < 48; i++) {
            BlockState s = level.getBlockState(pos);
            boolean tree = s.is(BlockTags.LOGS) || s.is(BlockTags.LEAVES);
            if (!tree && (s.blocksMotion() || !s.getFluidState().isEmpty())) return pos.getY();
            pos.move(Direction.DOWN);
        }
        return y;
    }

    /**
     * Ice counts as lying on water if water is under it, or if it lies on natural ground: a one-block-deep pond or river
     * that froze, which would otherwise never thaw. Ice on anything else (planks, bricks, other ice, snow) is a build, a
     * spike or a glacier and stays.
     */
    private static boolean iceOnWater(ServerLevel level, BlockPos under) {
        BlockState s = level.getBlockState(under);
        return s.getFluidState().is(Fluids.WATER) || s.is(BlockTags.DIRT) || s.is(BlockTags.SAND)
                || s.is(BlockTags.BASE_STONE_OVERWORLD) || s.is(BlockTags.TERRACOTTA) || s.is(Blocks.GRAVEL)
                || s.is(Blocks.CLAY) || s.is(Blocks.SANDSTONE) || s.is(Blocks.RED_SANDSTONE) || s.is(Blocks.CALCITE) || s.is(Blocks.BASALT);
    }

    /** As in vanilla, ice grows inward from the shore. */
    private static boolean atEdge(ServerLevel level, BlockPos p) {
        for (Direction d : Direction.Plane.HORIZONTAL) if (!level.getFluidState(p.relative(d)).is(Fluids.WATER)) return true;
        return false;
    }
}
