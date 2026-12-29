package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.GenSettings;
import com.earthterrain.gen.region.RegionManager;
import com.earthterrain.gen.underground.Aquifers;
import com.earthterrain.gen.underground.BiomeCarvers;
import com.earthterrain.gen.underground.CaveCarver;
import com.earthterrain.gen.underground.CaveEntrances;
import com.earthterrain.gen.underground.CaveField;
import com.earthterrain.gen.underground.CaveRivers;
import com.earthterrain.gen.underground.OreHeights;
import com.earthterrain.gen.underground.OrePlacements;
import com.earthterrain.gen.underground.OreVeinPlacer;
import com.earthterrain.gen.underground.RockOres;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.RandomSupport;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.blending.Blender;

/**
 * Fills chunks from the region maps: air above the surface, a detailed surface band, and single-block deep sections.
 * No 3D noise over the column. Thread-safe: all per-chunk state is local.
 */
public final class TerrainChunkGenerator extends ChunkGenerator {
    public static final Codec<GenSettings> SETTINGS_CODEC =
            Codec.unboundedMap(Codec.STRING, Codec.DOUBLE).xmap(GenSettings::fromMap, GenSettings::toMap);
    public static final MapCodec<TerrainChunkGenerator> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            BiomeSource.CODEC.fieldOf("biome_source").forGetter(g -> g.biomeSource),
            SETTINGS_CODEC.optionalFieldOf("settings", GenSettings.DEFAULT).forGetter(g -> g.settings)
    ).apply(i, i.stable(TerrainChunkGenerator::new)));

    public static final int MIN_Y = -512, HEIGHT = 2544;

    private final GenSettings settings;
    private volatile CaveEntrances caves; // and its CaveField
    private volatile CaveRivers caveRivers;
    private volatile BiomeCarvers biomeCarvers;

    public TerrainChunkGenerator(BiomeSource biomeSource, GenSettings settings) {
        this(biomeSource, settings, new OrePlacements(MIN_Y, MIN_Y + HEIGHT, new RockOres(() -> noise(settings))));
    }

    private TerrainChunkGenerator(BiomeSource biomeSource, GenSettings settings, OrePlacements ores) {
        super(biomeSource, ores::settings);
        this.settings = settings;
        if (biomeSource instanceof ClimateBiomeSource c) c.settings = settings;
    }

    public GenSettings settings() {
        return settings;
    }

    public RegionManager manager() {
        return manager(settings);
    }

    private static RegionManager manager(GenSettings settings) {
        RegionManager rm = RegionManager.get(settings);
        if (rm == null) throw new IllegalStateException("E-rrain: world seed not known yet");
        return rm;
    }

    private static com.earthterrain.gen.core.WorldNoise noise(GenSettings settings) {
        return manager(settings).noise;
    }

    @Override
    protected MapCodec<? extends ChunkGenerator> codec() {
        return CODEC;
    }

    @Override
    public CompletableFuture<ChunkAccess> createBiomes(RandomState randomState, Blender blender, StructureManager sm, ChunkAccess chunk) {
        if (!(biomeSource instanceof ClimateBiomeSource src)) return super.createBiomes(randomState, blender, sm, chunk);
        // G5.2.4: don't hold a (C2ME) worker while the chunk's regions are built; chain on them instead.
        ChunkPos cp = chunk.getPos();
        RegionManager rm = manager();
        CompletableFuture<Void> ready = rm.requestArea(cp.getMinBlockX(), cp.getMinBlockZ(), cp.getMaxBlockX(), cp.getMaxBlockZ(),
                REGION_MARGIN_CELLS * rm.settings.cellSize());
        if (CaveRivers.tries(rm.seed, cp.getMinBlockX(), cp.getMinBlockZ())) {
            // Planning an underground river reads the ground of its whole cell (G1.6.5): don't wait for that in applyCarvers.
            int rx = Math.floorDiv(cp.getMinBlockX(), CaveRivers.CELL) * CaveRivers.CELL, rz = Math.floorDiv(cp.getMinBlockZ(), CaveRivers.CELL) * CaveRivers.CELL;
            CompletableFuture<Void> cell = rm.requestArea(rx, rz, rx + CaveRivers.CELL - 1, rz + CaveRivers.CELL - 1, REGION_MARGIN_CELLS * rm.settings.cellSize());
            if (!cell.isDone()) ready = CompletableFuture.allOf(ready, cell);
        }
        if (ready.isDone()) return CompletableFuture.completedFuture(biomes(src, randomState, chunk));
        return ready.thenApplyAsync(v -> biomes(src, randomState, chunk), net.minecraft.Util.backgroundExecutor());
    }

    /** Cells past the chunk whose regions are asked for before its biomes are made (the gaps between far-apart biomes look farthest, G1.4.8.3). */
    private static final int REGION_MARGIN_CELLS = com.earthterrain.gen.core.BiomeGaps.ASK + 3;

    /** Blocks round a chunk whose cells of underground rivers are planned in the background: over ten seconds of flying with an elytra. */
    private static final int RIVERS_AHEAD = 384;

    /** Has the underground rivers near a chunk planned before a chunk needs them (G5.2.10), where the regions are there. Never waits. */
    void planRiversAhead(int x0, int z0) {
        RegionManager rm = manager();
        CaveRivers rivers = caveRivers();
        int n = CaveRivers.CELL;
        for (int cz = Math.floorDiv(z0 - RIVERS_AHEAD, n); cz <= Math.floorDiv(z0 + 15 + RIVERS_AHEAD, n); cz++) {
            for (int cx = Math.floorDiv(x0 - RIVERS_AHEAD, n); cx <= Math.floorDiv(x0 + 15 + RIVERS_AHEAD, n); cx++) {
                if (CaveRivers.tries(rm.seed, cx * n, cz * n)
                        && rm.areaReady(cx * n, cz * n, cx * n + n - 1, cz * n + n - 1, REGION_MARGIN_CELLS * rm.settings.cellSize())) rivers.ahead(cx, cz);
            }
        }
    }

    private ChunkAccess biomes(ClimateBiomeSource src, RandomState randomState, ChunkAccess chunk) {
        planRiversAhead(chunk.getPos().getMinBlockX(), chunk.getPos().getMinBlockZ());
        long t0 = GenTimes.start();
        ColumnSampler cs = new ColumnSampler(manager());
        ChunkPos p = chunk.getPos();
        long seed = manager().seed;
        int minX = p.getMinBlockX(), minZ = p.getMinBlockZ();
        com.earthterrain.gen.core.BiomeId[] q = new com.earthterrain.gen.core.BiomeId[16];
        cs.chunkBiomes(minX, minZ, q);
        // Cave biomes (G1.6.1.4.2) differ by height, so the surface biome is only the default for each quart.
        chunk.fillBiomesFromNoise((x, y, z, s) -> {
            int qx = x & 3, qz = z & 3;
            Holder<Biome> cave = src.caveAt(cs, seed, minX + qx * 4 + 2, y * 4 + 2, minZ + qz * 4 + 2);
            return cave != null ? cave : src.holder(q[qx + qz * 4]);
        }, randomState.sampler());
        GenTimes.end(GenTimes.Stage.BIOMES, t0);
        return chunk;
    }

    @Override
    public CompletableFuture<ChunkAccess> fillFromNoise(Blender blender, RandomState randomState, StructureManager sm, ChunkAccess chunk) {
        long t0 = GenTimes.start();
        fill(chunk, com.earthterrain.gen.structure.StructureGround.pads(sm, chunk.getPos()));
        long t1 = System.nanoTime();
        GenTimes.end(GenTimes.Stage.FILL, t0);
        veins(randomState).place(chunk);
        GenTimes.end(GenTimes.Stage.VEINS, t1);
        return CompletableFuture.completedFuture(chunk);
    }

    /** The big ore veins of the world {@code state} belongs to. */
    private OreVeinPlacer veins(RandomState state) {
        OreVeinPlacer v = veins;
        if (v == null || v.state != state) veins = v = new OreVeinPlacer(state, new OreHeights(MIN_Y, MIN_Y + HEIGHT));
        return v;
    }

    private volatile OreVeinPlacer veins;

    /** @param pads terraces under structures, or null */
    private void fill(ChunkAccess chunk, com.earthterrain.gen.structure.StructurePads pads) {
        RegionManager rm = manager();
        ColumnSampler sampler = new ColumnSampler(rm);
        Surface surface = new Surface(rm.noise);
        List<com.earthterrain.gen.core.LostTop> lost = rm.lostTops();
        Aquifers water = pads == null ? null : aquifers(rm, entrances(rm));
        ChunkPos pos = chunk.getPos();
        int x0 = pos.getMinBlockX(), z0 = pos.getMinBlockZ();
        sampler.prepareRivers(x0, z0, x0 + 15, z0 + 15);
        sampler.keepGround();
        int minY = chunk.getMinBuildHeight(), maxY = chunk.getMaxBuildHeight() - 1;

        ColumnSampler.Column[] cols = new ColumnSampler.Column[256];
        int minBand = Integer.MAX_VALUE, maxTop = Integer.MIN_VALUE;
        for (int dz = 0; dz < 16; dz++) {
            for (int dx = 0; dx < 16; dx++) {
                ColumnSampler.Column c = new ColumnSampler.Column();
                sampler.sample(x0 + dx, z0 + dz, c);
                if (pads != null) pad(pads, water, x0 + dx, z0 + dz, c);
                c.surfaceY = Math.max(minY + 1, Math.min(maxY - 1, c.surfaceY));
                cols[dz * 16 + dx] = c;
                minBand = Math.min(minBand, c.groundY() - Surface.bandDepth(c));
                maxTop = Math.max(maxTop, Math.max(c.surfaceY, Math.max(c.waterTop, c.fallTop)));
            }
        }

        LevelChunkSection[] sections = chunk.getSections();
        for (int si = 0; si < sections.length; si++) {
            int sBottom = SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(si));
            int sTop = sBottom + 15;
            if (sBottom > maxTop) break;
            LevelChunkSection sec = sections[si];
            if (sTop < minBand) {
                // Deep section: one block type, stored as a single-value palette.
                BlockState fillState = sBottom >= 0 ? Surface.STONE : Surface.DEEPSLATE;
                sections[si] = new LevelChunkSection(
                        new PalettedContainer<>(net.minecraft.world.level.block.Block.BLOCK_STATE_REGISTRY, fillState, PalettedContainer.Strategy.SECTION_STATES),
                        sec.getBiomes());
                continue;
            }
            for (int dz = 0; dz < 16; dz++) {
                for (int dx = 0; dx < 16; dx++) {
                    ColumnSampler.Column c = cols[dz * 16 + dx];
                    int top = Math.min(sTop, Math.max(c.surfaceY, Math.max(c.waterTop, c.fallTop)));
                    if (top < sBottom) continue;
                    int bandBottom = c.groundY() - Surface.bandDepth(c);
                    surface.begin(x0 + dx, z0 + dz, c);
                    for (int y = sBottom; y <= top; y++) {
                        BlockState st;
                        if (y > c.surfaceY) st = Surface.water(c, y);
                        else if (y < bandBottom) st = y < 0 ? Surface.DEEPSLATE : Surface.STONE;
                        else st = surface.at(y);
                        if (y == minY) st = Blocks.BEDROCK.defaultBlockState();
                        if (st != null) sec.setBlockState(dx, y & 15, dz, st, false);
                    }
                }
            }
        }
        // Bedrock floor in the (single-value) bottom section.
        if (minY < minBand) {
            LevelChunkSection bottom = sections[0];
            for (int dz = 0; dz < 16; dz++) for (int dx = 0; dx < 16; dx++) bottom.setBlockState(dx, 0, dz, Blocks.BEDROCK.defaultBlockState(), false);
        }
        Heightmap.primeHeightmaps(chunk, EnumSet.of(Heightmap.Types.OCEAN_FLOOR_WG, Heightmap.Types.WORLD_SURFACE_WG));
        if (!lost.isEmpty()) com.earthterrain.volcano.run.LostTops.made(chunk, lost);
    }

    /** Moves the ground of a column under or beside a house. Water, overhangs and caves by the sea stay as they are. */
    private static void pad(com.earthterrain.gen.structure.StructurePads pads, Aquifers water, int x, int z, ColumnSampler.Column c) {
        if (c.roofLo != Integer.MIN_VALUE || c.waterTop > c.surfaceY || c.fallTop > c.surfaceY) return;
        int y = pads.ground(x, z, c.surfaceY);
        // A bank is not cut below the water beside it.
        if (y < c.surfaceY) y = Math.min(c.surfaceY, Math.max(y, Math.max(c.waterBeside, ColumnSampler.SEA_TOP)));
        // Nor down to the groundwater, whose caves would then open into the terrace.
        if (y < c.surfaceY) y = Math.min(c.surfaceY, Math.max(y, water.highest(x, z) + 3));
        c.surfaceY = y;
    }

    @Override
    public void applyCarvers(WorldGenRegion level, long seed, RandomState random, BiomeManager biomeManager, StructureManager sm,
                             ChunkAccess chunk, GenerationStep.Carving step) {
        if (step == GenerationStep.Carving.AIR) carve(level.registryAccess(), seed, random, sm, chunk);
    }

    /** Digs everything out of a filled chunk; reads no other chunk, so tools can run it without a level. */
    void carve(net.minecraft.core.RegistryAccess registries, long seed, RandomState random, StructureManager sm, ChunkAccess chunk) {
        long t0 = GenTimes.start();
        RegionManager rm = manager();
        CaveEntrances en = entrances(rm);
        ColumnSampler cs = new ColumnSampler(rm);
        Aquifers aq = aquifers(rm, en);
        Aquifers.Chunk[] ask = new Aquifers.Chunk[1]; // only worked out where something digs
        java.util.function.Supplier<Aquifers.Chunk> water = () -> {
            if (ask[0] == null) ask[0] = aq.chunk(chunk.getPos().getMinBlockX(), chunk.getPos().getMinBlockZ(), dryBoxes(sm, chunk));
            return ask[0];
        };
        CaveCarver.carve(en.field, en, cs, chunk, water);
        long t1 = System.nanoTime();
        GenTimes.end(GenTimes.Stage.CAVES, t0);
        BiomeCarvers bc = biomeCarvers;
        if (bc == null) biomeCarvers = bc = new BiomeCarvers(biomeSource, MIN_Y, MIN_Y + HEIGHT);
        bc.carve(registries, seed, random, biomeSource, chunk, this::getBiomeGenerationSettings, c -> {
            long tg = GenTimes.start();
            int[] g = BiomeCarvers.guardCeilings(cs, c, rm.seed());
            GenTimes.end(GenTimes.Stage.CARVER_GUARD, tg);
            return g;
        }, water);
        CaveCarver.carveRiver(caveRivers(), chunk);
        GenTimes.end(GenTimes.Stage.CARVERS, t1);
        long t2 = System.nanoTime();
        com.earthterrain.gen.structure.StructureGround.afterCaves(sm, chunk, water);
        GenTimes.end(GenTimes.Stage.STRUCTURE_GROUND, t2);
    }

    @Override
    public void applyBiomeDecoration(net.minecraft.world.level.WorldGenLevel level, ChunkAccess chunk, StructureManager sm) {
        long t0 = GenTimes.start();
        super.applyBiomeDecoration(level, chunk, sm);
        GenTimes.end(GenTimes.Stage.FEATURES, t0);
    }

    /** The groundwater (G1.6.3) that goes with a world's cave entrances. */
    private record Water(CaveEntrances of, Aquifers aquifers) {}

    private volatile Water groundwater;

    private CaveEntrances entrances(RegionManager rm) {
        CaveEntrances en = caves;
        if (en == null || en.field.seed != rm.seed()) caves = en = new CaveEntrances(new CaveField(rm.seed()), rm);
        return en;
    }

    private Aquifers aquifers(RegionManager rm, CaveEntrances en) {
        Water w = groundwater;
        if (w == null || w.of != en) groundwater = w = new Water(en, new Aquifers(rm, en.field, en, caveRivers()));
        return w.aquifers;
    }

    /** The structure pieces known in this chunk, which groundwater keeps away from (mines and the like). */
    private static List<Aquifers.DryBox> dryBoxes(StructureManager sm, ChunkAccess chunk) {
        List<Aquifers.DryBox> out = new java.util.ArrayList<>();
        ChunkPos p = chunk.getPos();
        for (var start : sm.startsForStructure(p, s -> true)) {
            // Round a city the ground is cleared further than its walls.
            int round = start.getStructure().terrainAdaptation() == net.minecraft.world.level.levelgen.structure.TerrainAdjustment.BEARD_BOX
                    ? com.earthterrain.gen.structure.StructureGround.REACH : Aquifers.DryBox.ROUND_IT;
            int[] whole = box(start.getBoundingBox());
            for (var piece : start.getPieces()) {
                if (piece.isCloseToChunk(p, round + Aquifers.WALL)) out.add(new Aquifers.DryBox(box(piece.getBoundingBox()), whole, round));
            }
        }
        return out;
    }

    private static int[] box(net.minecraft.world.level.levelgen.structure.BoundingBox b) {
        return new int[]{b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ()};
    }

    /** The underground rivers of this world. */
    public CaveRivers caveRivers() {
        RegionManager rm = manager();
        CaveRivers r = caveRivers;
        if (r == null || r.seed != rm.seed()) caveRivers = r = new CaveRivers(rm);
        return r;
    }

    /** The cave entrances of this world (for /tc locate entrance). */
    public CaveEntrances caveEntrances() {
        RegionManager rm = manager();
        CaveEntrances en = caves;
        if (en == null || en.field.seed != rm.seed()) caves = en = new CaveEntrances(new CaveField(rm.seed()), rm);
        return en;
    }

    @Override
    public void buildSurface(WorldGenRegion level, StructureManager sm, RandomState random, ChunkAccess chunk) {
        // The surface band is built in fillFromNoise.
    }

    @Override
    public void spawnOriginalMobs(WorldGenRegion level) {
        ChunkPos chunkpos = level.getCenter();
        Holder<Biome> holder = level.getBiome(chunkpos.getWorldPosition().atY(level.getMaxBuildHeight() - 1));
        WorldgenRandom rand = new WorldgenRandom(new LegacyRandomSource(RandomSupport.generateUniqueSeed()));
        rand.setDecorationSeed(level.getSeed(), chunkpos.getMinBlockX(), chunkpos.getMinBlockZ());
        NaturalSpawner.spawnMobsForChunkGeneration(level, holder, chunkpos, rand);
    }

    @Override
    public int getGenDepth() {
        return HEIGHT;
    }

    @Override
    public int getSeaLevel() {
        return 63;
    }

    @Override
    public int getMinY() {
        return MIN_Y;
    }

    @Override
    public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor level, RandomState random) {
        ColumnSampler.Column c = new ColumnSampler.Column();
        ColumnSampler.forThread(manager()).sample(x, z, c);
        boolean floor = type == Heightmap.Types.OCEAN_FLOOR || type == Heightmap.Types.OCEAN_FLOOR_WG;
        return (floor ? c.surfaceY : Math.max(c.surfaceY, c.waterTop)) + 1;
    }

    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor level, RandomState random) {
        ColumnSampler.Column c = new ColumnSampler.Column();
        ColumnSampler.forThread(manager()).sample(x, z, c);
        Surface surface = new Surface(manager().noise);
        surface.begin(x, z, c);
        int minY = level.getMinBuildHeight();
        BlockState[] states = new BlockState[level.getHeight()];
        for (int k = 0; k < states.length; k++) {
            int y = minY + k;
            BlockState st;
            if (y > c.surfaceY) st = y <= c.waterTop || y <= c.fallTop ? Surface.water(c, y) : Blocks.AIR.defaultBlockState();
            else if (y < c.groundY() - Surface.bandDepth(c)) st = y < 0 ? Surface.DEEPSLATE : Surface.STONE;
            else st = surface.at(y);
            states[k] = st == null ? Blocks.AIR.defaultBlockState() : st;
        }
        return new NoiseColumn(minY, states);
    }

    @Override
    public void addDebugScreenInfo(List<String> info, RandomState random, BlockPos pos) {
        RegionManager rm = RegionManager.get(settings);
        if (rm == null) return;
        ColumnSampler.Column c = new ColumnSampler.Column();
        new ColumnSampler(rm).sample(pos.getX(), pos.getZ(), c);
        info.add(String.format("E-rrain: h=%.0f %s %.1f°C rain=%.2f slope=%.2f", c.height, c.biome.vanillaName(), c.temp * 50 - 15, c.rain, c.slope));
    }
}
