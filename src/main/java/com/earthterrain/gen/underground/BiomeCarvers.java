package com.earthterrain.gen.underground;

import com.earthterrain.gen.chunk.ColumnSampler;
import java.lang.reflect.Field;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.util.RandomSource;
import net.minecraft.util.valueproviders.FloatProvider;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeGenerationSettings;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.RandomSupport;
import net.minecraft.world.level.levelgen.WorldGenerationContext;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.carver.CanyonCarverConfiguration;
import net.minecraft.world.level.levelgen.carver.CarverConfiguration;
import net.minecraft.world.level.levelgen.carver.CarvingContext;
import net.minecraft.world.level.levelgen.carver.CaveCarverConfiguration;
import net.minecraft.world.level.levelgen.carver.ConfiguredWorldCarver;
import net.minecraft.world.level.levelgen.heightproviders.HeightProvider;
import net.minecraft.world.level.levelgen.heightproviders.HeightProviderType;
import net.minecraft.world.level.chunk.ProtoChunk;

/**
 * Runs the biomes' own carvers, vanilla and modded (G1.6.1.3), the way vanilla does: every carver of every chunk within
 * 8 chunks may start a tunnel that reaches this one. Two changes:
 * <ul>
 * <li>The carvers ask an {@link Aquifer} what to put in each block; ours answers from {@link WaterGuard}, so nothing
 * digs above its limit: 10 blocks of ground, 12 under rivers, lakes and the sea, and their 8-block side reach.</li>
 * <li>Cave and canyon carvers get a copy of their config whose height is drawn as in vanilla and moved by
 * {@link OreHeights}, like ores. Tries are repeated {@link #tries} times and thinned where the stretch is smaller, so
 * there are as many tunnels per block of rock as in vanilla. Other config classes keep vanilla heights.</li>
 * </ul>
 * The biome of each start chunk comes from the biome source alone (no neighbour chunk is read), so the result doesn't
 * depend on the order chunks are made in.
 */
public final class BiomeCarvers {
    private static final int RANGE = 8;
    /** A height that carves nothing: far below the world, so tunnels started there never reach it. */
    private static final int NOWHERE = -1_000_000;
    private static final Field CAVE_FLOOR;

    static {
        try {
            CAVE_FLOOR = CaveCarverConfiguration.class.getDeclaredField("floorLevel");
            CAVE_FLOOR.setAccessible(true);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private final OreHeights heights;
    private final int tries;
    private final NoiseBasedChunkGenerator dummy;
    private final WorldGenerationContext vanillaContext;
    private final Map<ConfiguredWorldCarver<?>, ConfiguredWorldCarver<?>> fitted = Collections.synchronizedMap(new IdentityHashMap<>());

    public BiomeCarvers(BiomeSource biomes, int minY, int topY) {
        heights = new OreHeights(minY, topY);
        tries = (int) Math.ceil(heights.maxStretch());
        dummy = new NoiseBasedChunkGenerator(biomes, Holder.direct(NoiseGeneratorSettings.dummy()));
        vanillaContext = new WorldGenerationContext(dummy, LevelHeightAccessor.create(OreHeights.VANILLA_MIN,
                OreHeights.VANILLA_TOP - OreHeights.VANILLA_MIN)) {
            @Override
            public int getMinGenY() {
                return OreHeights.VANILLA_MIN;
            }

            @Override
            public int getGenDepth() {
                return OreHeights.VANILLA_TOP - OreHeights.VANILLA_MIN;
            }
        };
    }

    public int tries() {
        return tries;
    }

    /**
     * Carves the chunk. {@code settings} gives a biome's generation settings (the generator's, so ores are already
     * fitted); {@code ceilings} computes the guard's per-column limits and is only called if some carver starts nearby.
     */
    public void carve(RegistryAccess registries, long seed, RandomState random, BiomeSource source, ChunkAccess chunk,
                      Function<Holder<Biome>, BiomeGenerationSettings> settings, Function<ChunkAccess, int[]> ceilings,
                      java.util.function.Supplier<Aquifers.Chunk> water) {
        ChunkPos pos = chunk.getPos();
        WorldgenRandom rand = new WorldgenRandom(new LegacyRandomSource(RandomSupport.generateUniqueSeed()));
        int minY = chunk.getMinBuildHeight(), depth = chunk.getHeight();
        int top = Integer.MIN_VALUE;
        Heightmap surface = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG);
        for (int i = 0; i < 256; i++) top = Math.max(top, surface.getFirstAvailable(i & 15, i >> 4));
        int cullAbove = top + CULL_MARGIN;
        CarvingContext ctx = new FittedContext(dummy, registries, chunk, random, cullAbove) {
            @Override
            public int getMinGenY() {
                return minY;
            }

            @Override
            public int getGenDepth() {
                return depth;
            }

            @Override
            public java.util.Optional<BlockState> topMaterial(Function<BlockPos, Holder<Biome>> biomes, ChunkAccess c, BlockPos p, boolean fluid) {
                return java.util.Optional.empty(); // carvers opening at the surface (G1.6.1.6) leave the dirt below as it is
            }
        };
        GuardAquifer aquifer = new GuardAquifer(chunk, ceilings, water);
        var mask = ((ProtoChunk) chunk).getOrCreateCarvingMask(GenerationStep.Carving.AIR);
        Function<BlockPos, Holder<Biome>> biomeAt = p -> source.getNoiseBiome(QuartPos.fromBlock(p.getX()),
                QuartPos.fromBlock(p.getY()), QuartPos.fromBlock(p.getZ()), random.sampler());
        for (int dx = -RANGE; dx <= RANGE; dx++) {
            for (int dz = -RANGE; dz <= RANGE; dz++) {
                ChunkPos start = new ChunkPos(pos.x + dx, pos.z + dz);
                Holder<Biome> biome = startBiome(source, random, start);
                int l = 0;
                for (Holder<ConfiguredWorldCarver<?>> h : settings.apply(biome).getCarvers(GenerationStep.Carving.AIR)) {
                    ConfiguredWorldCarver<?> c = fit(h.value());
                    int n = c == h.value() ? 1 : tries;
                    for (int t = 0; t < n; t++) {
                        // t = 0 is vanilla's own seed; further tries take seeds far from any carver index.
                        rand.setLargeFeatureSeed(seed + l + 7919L * t, start.x, start.z);
                        if (c.isStartChunk(rand)) c.carve(ctx, chunk, biomeAt, rand, aquifer, start, mask);
                    }
                    l++;
                }
            }
        }
    }

    /** A start chunk's biome is read by the 289 chunks around it; a lossy cache saves 288 column samples (~9 ms a chunk). */
    private record StartBiome(long key, BiomeSource source, Holder<Biome> biome) {}

    private static final int CACHE = 1 << 13;
    private final java.util.concurrent.atomic.AtomicReferenceArray<StartBiome> startBiomes = new java.util.concurrent.atomic.AtomicReferenceArray<>(CACHE);

    Holder<Biome> startBiome(BiomeSource source, RandomState random, ChunkPos start) {
        long key = start.toLong();
        int slot = (int) (it.unimi.dsi.fastutil.HashCommon.mix(key) & (CACHE - 1));
        StartBiome e = startBiomes.get(slot);
        if (e != null && e.key == key && e.source == source) return e.biome;
        Holder<Biome> b = source.getNoiseBiome(QuartPos.fromBlock(start.getMinBlockX()), 0, QuartPos.fromBlock(start.getMinBlockZ()), random.sampler());
        startBiomes.set(slot, new StartBiome(key, source, b));
        return b;
    }

    /**
     * Tunnels starting this far above the carved chunk's highest ground can't sink to its rock (vanilla tunnels drift a
     * few dozen blocks up or down; rooms and canyons are smaller): their starts are sent {@link #NOWHERE}, which skips
     * the costly block loops (G1.6.1.5). The random draws stay the same, so every other tunnel is unchanged.
     */
    static final int CULL_MARGIN = 96;

    /** The carving context for one chunk; {@link FittedY} reads its cull height. */
    private static class FittedContext extends CarvingContext {
        final int cullAbove;

        FittedContext(NoiseBasedChunkGenerator dummy, RegistryAccess registries, ChunkAccess chunk, RandomState random, int cullAbove) {
            super(dummy, registries, chunk.getHeightAccessorForGeneration(), null, random, null);
            this.cullAbove = cullAbove;
        }
    }

    ConfiguredWorldCarver<?> fit(ConfiguredWorldCarver<?> c) {
        return fitted.computeIfAbsent(c, this::copy);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private ConfiguredWorldCarver<?> copy(ConfiguredWorldCarver<?> c) {
        CarverConfiguration cfg = c.config();
        HeightProvider y = new FittedY(cfg.y);
        CarverConfiguration out;
        if (cfg.getClass() == CaveCarverConfiguration.class) {
            CaveCarverConfiguration cc = (CaveCarverConfiguration) cfg;
            FloatProvider floor;
            try {
                floor = (FloatProvider) CAVE_FLOOR.get(cc);
            } catch (IllegalAccessException e) {
                return c;
            }
            out = new CaveCarverConfiguration(cc.probability, y, cc.yScale, cc.lavaLevel, cc.debugSettings, cc.replaceable,
                    cc.horizontalRadiusMultiplier, cc.verticalRadiusMultiplier, floor);
        } else if (cfg.getClass() == CanyonCarverConfiguration.class) {
            CanyonCarverConfiguration cc = (CanyonCarverConfiguration) cfg;
            out = new CanyonCarverConfiguration(cc.probability, y, cc.yScale, cc.lavaLevel, cc.debugSettings, cc.replaceable,
                    cc.verticalRotation, cc.shape);
        } else {
            return c; // unknown config: vanilla heights, still behind the guard
        }
        return new ConfiguredWorldCarver(c.worldCarver(), out);
    }

    /** A vanilla height moved by {@link OreHeights}; tries in less stretched layers are sent {@link #NOWHERE}. */
    final class FittedY extends HeightProvider {
        private final HeightProvider vanilla;

        FittedY(HeightProvider vanilla) {
            this.vanilla = vanilla;
        }

        @Override
        public int sample(RandomSource random, WorldGenerationContext context) {
            int y = heights.fittedStart(tries, NOWHERE, vanilla.sample(random, vanillaContext), random::nextDouble);
            return context instanceof FittedContext f && y > f.cullAbove ? NOWHERE : y;
        }

        @Override
        public HeightProviderType<?> getType() {
            throw new UnsupportedOperationException("E-rrain carver heights are made at run time and can't be saved");
        }
    }

    /** Answers the carvers from the water guard and the groundwater: what {@link Aquifers} says below the limit, nothing above it. */
    static final class GuardAquifer implements Aquifer {
        private final ChunkAccess chunk;
        private final Function<ChunkAccess, int[]> compute;
        private final java.util.function.Supplier<Aquifers.Chunk> water;
        private int[] ceiling;

        GuardAquifer(ChunkAccess chunk, Function<ChunkAccess, int[]> compute, java.util.function.Supplier<Aquifers.Chunk> water) {
            this.water = water;
            this.chunk = chunk;
            this.compute = compute;
        }

        @Override
        public BlockState computeSubstance(DensityFunction.FunctionContext p, double density) {
            int x = p.blockX(), z = p.blockZ(), y = p.blockY();
            int dx = x - chunk.getPos().getMinBlockX(), dz = z - chunk.getPos().getMinBlockZ();
            if ((dx | dz) < 0 || dx > 15 || dz > 15) return null;
            if (ceiling == null) ceiling = compute.apply(chunk);
            if (y > ceiling[dz * 16 + dx]) return null;
            return CaveCarver.state(water.get().at(x, y, z)); // null: rock between two pockets stays
        }

        @Override
        public boolean shouldScheduleFluidUpdate() {
            return false;
        }
    }

    /** The guard's limits for a filled chunk, as {@link CaveCarver} computes them. */
    public static int[] guardCeilings(ColumnSampler sampler, ChunkAccess chunk, long seed) {
        Heightmap floor = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR_WG);
        Heightmap top = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG);
        int[] ground = new int[256];
        boolean[] wet = new boolean[256];
        for (int i = 0; i < 256; i++) {
            ground[i] = floor.getFirstAvailable(i & 15, i >> 4) - 1;
            wet[i] = top.getFirstAvailable(i & 15, i >> 4) - 1 > ground[i];
            if (!wet[i]) ground[i] = CaveCarver.groundBelow(chunk, i & 15, i >> 4, ground[i]);
        }
        int x0 = chunk.getPos().getMinBlockX(), z0 = chunk.getPos().getMinBlockZ();
        // In an open patch (G1.6.1.6) the carvers may break through the ground; the water rule still holds.
        if (!WaterGuard.opens(seed, x0, z0)) return WaterGuard.ceilings(sampler, x0, z0, ground, wet, true);
        return WaterGuard.keepLips(sampler, x0, z0, ground, WaterGuard.ceilings(sampler, x0, z0, ground, wet, false));
    }
}
