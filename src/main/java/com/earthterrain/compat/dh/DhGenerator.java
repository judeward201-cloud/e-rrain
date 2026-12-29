package com.earthterrain.compat.dh;

import com.earthterrain.EarthTerrain;
import com.earthterrain.gen.chunk.ClimateBiomeSource;
import com.earthterrain.gen.chunk.ColumnSampler;
import com.earthterrain.gen.chunk.FarBlocks;
import com.earthterrain.gen.chunk.FarColumn;
import com.earthterrain.gen.chunk.TerrainChunkGenerator;
import com.earthterrain.gen.core.BiomeId;
import com.seibel.distanthorizons.api.DhApi;
import com.seibel.distanthorizons.api.enums.worldGeneration.EDhApiDistantGeneratorMode;
import com.seibel.distanthorizons.api.enums.worldGeneration.EDhApiWorldGeneratorReturnType;
import com.seibel.distanthorizons.api.interfaces.block.IDhApiBiomeWrapper;
import com.seibel.distanthorizons.api.interfaces.block.IDhApiBlockStateWrapper;
import com.seibel.distanthorizons.api.interfaces.override.worldGenerator.IDhApiWorldGenerator;
import com.seibel.distanthorizons.api.interfaces.world.IDhApiLevelWrapper;
import com.seibel.distanthorizons.api.objects.data.DhApiTerrainDataPoint;
import com.seibel.distanthorizons.api.objects.data.IDhApiFullDataSource;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.function.Consumer;

/**
 * Fills Distant Horizons data sources from the region maps: one {@link FarColumn} per DH data column, sampled at the
 * column's centre (so a coarse LOD costs one column, not the chunks under it). Points go top down, touching, as DH
 * wants them.
 */
final class DhGenerator implements IDhApiWorldGenerator {
    private static final int SKY = 15, UNDER_LEAVES = 10;

    private final IDhApiLevelWrapper level;
    private final TerrainChunkGenerator gen;
    private final int minY, maxY;
    private final Map<BlockState, IDhApiBlockStateWrapper> blocks = new ConcurrentHashMap<>();
    private final Map<BiomeId, IDhApiBiomeWrapper> biomes = new ConcurrentHashMap<>();
    private final ThreadLocal<FarColumn<BlockState>> columns;
    private volatile boolean warned;

    DhGenerator(IDhApiLevelWrapper level, TerrainChunkGenerator gen, ServerLevel sl) {
        this.level = level;
        this.gen = gen;
        this.minY = sl.getMinBuildHeight();
        this.maxY = sl.getMaxBuildHeight();
        this.columns = ThreadLocal.withInitial(() -> new FarColumn<>(new ColumnSampler(gen.manager()), new FarBlocks(gen), minY, maxY));
    }

    @Override
    public EDhApiWorldGeneratorReturnType getReturnType() {
        return EDhApiWorldGeneratorReturnType.API_DATA_SOURCES;
    }

    @Override
    public boolean runApiValidation() {
        return false; // FarColumnTest checks the shape; validation costs time on every LOD
    }

    @Override
    public CompletableFuture<Void> generateLod(int chunkMinX, int chunkMinZ, int lodX, int lodZ, byte detail, IDhApiFullDataSource source,
            EDhApiDistantGeneratorMode mode, ExecutorService pool, Consumer<IDhApiFullDataSource> done) {
        return CompletableFuture.runAsync(() -> {
            try {
                fill(chunkMinX << 4, chunkMinZ << 4, detail, source);
            } catch (Throwable t) {
                if (!warned) {
                    warned = true;
                    EarthTerrain.LOGGER.error("E-rrain: far terrain for Distant Horizons failed (shown once)", t);
                }
                throw t;
            }
            done.accept(source);
        }, pool);
    }

    private void fill(int x0, int z0, byte detail, IDhApiFullDataSource source) {
        int w = source.getWidthInDataColumns(), step = 1 << detail;
        FarColumn<BlockState> far = columns.get();
        far.prepare(x0, z0, x0 + w * step - 1, z0 + w * step - 1);
        boolean trees = DhConfig.trees();
        List<DhApiTerrainDataPoint> points = new ArrayList<>(12);
        for (int rz = 0; rz < w; rz++) {
            for (int rx = 0; rx < w; rx++) {
                int x = x0 + rx * step + step / 2, z = z0 + rz * step + step / 2;
                List<FarColumn.Run<BlockState>> runs = far.build(x, z, trees);
                IDhApiBiomeWrapper biome = biome(far.col.biome);
                points.clear();
                int light = SKY;
                for (FarColumn.Run<BlockState> r : runs) {
                    // DH wants Y relative to the world floor (it adds the level's min height when rendering), not absolute Y
                    points.add(DhApiTerrainDataPoint.create(detail, 0, light, r.bottom() - minY, r.top() - minY, block(r.state()), biome));
                    // Daylight reaches the ground under a snow layer, and some of it what is under a tree crown
                    if (r.state().is(BlockTags.LEAVES)) light = Math.min(light, UNDER_LEAVES);
                    else if (!r.state().isAir() && !r.state().is(Blocks.SNOW)) light = 0;
                }
                source.setApiDataPointColumn(rx, rz, points);
            }
        }
    }

    private IDhApiBlockStateWrapper block(BlockState s) {
        return blocks.computeIfAbsent(s, k -> DhApi.Delayed.wrapperFactory.getBlockStateWrapper(new Object[] {k}, level));
    }

    private IDhApiBiomeWrapper biome(BiomeId id) {
        return biomes.computeIfAbsent(id, k -> DhApi.Delayed.wrapperFactory.getBiomeWrapper(
                new Object[] {((ClimateBiomeSource) gen.getBiomeSource()).holder(k)}, level));
    }

    @Override
    public void preGeneratorTaskStart() {}

    @Override
    public void close() {}
}
