package com.earthterrain.gen.feature;

import com.earthterrain.gen.chunk.TerrainChunkGenerator;
import com.earthterrain.weather.BuriedPlants;
import com.earthterrain.weather.SeasonalSurface;
import com.earthterrain.weather.core.GroundSnow;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowyDirtBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
import net.minecraft.world.level.material.Fluids;

/**
 * Replaces vanilla's freeze_top_layer in E-rrain worlds (G1.4.5). Vanilla freezes water and lays snow where the biome's
 * temperature, lowered with altitude, is below 0.15: on this mod's high terrain that put snow layers in warm biomes.
 * Here only the biome's own temperature counts (biomes already follow the climate, cold mountains get snowy biomes).
 * In other world types it runs vanilla's feature unchanged.
 */
public final class ClimateFreezeFeature extends Feature<NoneFeatureConfiguration> {
    public ClimateFreezeFeature() {
        super(NoneFeatureConfiguration.CODEC);
    }

    /** Vanilla's freezing temperature (Biome.warmEnoughToRain). */
    static final float FREEZE = 0.15f;

    @Override
    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> ctx) {
        if (!(ctx.chunkGenerator() instanceof TerrainChunkGenerator)) return Feature.FREEZE_TOP_LAYER.place(ctx);
        WorldGenLevel level = ctx.level();
        BlockPos origin = ctx.origin();
        BlockPos.MutableBlockPos top = new BlockPos.MutableBlockPos(), below = new BlockPos.MutableBlockPos();
        ChunkAccess chunk = level.getChunk(origin);
        float[] hold = null, inside = null;
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                int x = origin.getX() + dx, z = origin.getZ() + dz;
                int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
                top.set(x, y, z);
                below.set(x, y - 1, z);
                Biome biome = level.getBiome(top).value();
                if (!cold(biome)) continue;
                BlockState b = level.getBlockState(below);
                if (b.getFluidState().getType() == Fluids.WATER && b.getBlock() == Blocks.WATER
                        && level.getBrightness(LightLayer.BLOCK, below) < 10) {
                    level.setBlock(below, Blocks.ICE.defaultBlockState(), 2);
                }
                if (hold == null) { // the first cold column: read the land once
                    hold = hold(level, origin);
                    inside = inside(level, origin, y);
                }
                int k = dz * 16 + dx, bare = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                // Same depth rule as the weather's snow (SeasonalSurface), so the two covers look like one where they meet.
                double depth = GroundSnow.permanentDepth(hold[k], inside[k]);
                lay(level, chunk, top, y > bare ? 1 : GroundSnow.layers(depth));
                if (y > bare && !level.getBlockState(below.set(x, bare - 1, z)).is(BlockTags.LOGS)) {
                    lay(level, chunk, top.set(x, bare, z), GroundSnow.underLeaves(depth));
                }
            }
        }
        return true;
    }

    private static void lay(WorldGenLevel level, ChunkAccess chunk, BlockPos at, int layers) {
        BlockState old = level.getBlockState(at), snow = Blocks.SNOW.defaultBlockState();
        if (layers == 0 || !old.isAir() && !BuriedPlants.canBury(old) || level.getBrightness(LightLayer.BLOCK, at) >= 10
                || !snow.canSurvive(level, at)) return;
        BuriedPlants.bury(chunk, at, old);
        level.setBlock(at, snow.setValue(SnowLayerBlock.LAYERS, layers), 2);
        BlockPos below = at.below();
        BlockState under = level.getBlockState(below);
        if (under.hasProperty(SnowyDirtBlock.SNOWY)) level.setBlock(below, under.setValue(SnowyDirtBlock.SNOWY, true), 2);
    }

    /** {@link GroundSnow.Land#hold} of the chunk. */
    private static float[] hold(WorldGenLevel level, BlockPos origin) {
        int m = GroundSnow.MARGIN, side = GroundSnow.SIDE;
        int[] h = new int[side * side];
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int i = 0; i < h.length; i++) {
            int x = origin.getX() + i % side - m, z = origin.getZ() + i / side - m;
            h[i] = SeasonalSurface.groundBelow(level, pos.set(x, level.getHeight(Heightmap.Types.WORLD_SURFACE_WG, x, z) - 1, z));
        }
        return GroundSnow.land(h, origin.getX(), origin.getZ()).hold();
    }

    /** Share of cold biome within about 8 blocks of each column: 1 deep inside, about a half at the border. */
    private static float[] inside(WorldGenLevel level, BlockPos origin, int y) {
        boolean[] cold = new boolean[81]; // every 4 blocks from -8 to 24
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int i = 0; i < 81; i++) cold[i] = cold(level.getBiome(pos.set(origin.getX() + i % 9 * 4 - 8, y, origin.getZ() + i / 9 * 4 - 8)).value());
        float[] out = new float[256];
        for (int k = 0; k < 256; k++) {
            double fx = (k & 15) / 4.0 + 2, fz = (k >> 4) / 4.0 + 2, sum = 0, all = 0; // a smooth bump two samples wide
            for (int j = (int) fz - 1; j <= (int) fz + 2; j++) for (int i = (int) fx - 1; i <= (int) fx + 2; i++) {
                double w = Math.max(0, 2 - Math.abs(i - fx)) * Math.max(0, 2 - Math.abs(j - fz));
                all += w;
                if (cold[j * 9 + i]) sum += w;
            }
            out[k] = (float) (sum / all);
        }
        return out;
    }

    /** Cold by the biome's own temperature, without vanilla's altitude cooling. */
    public static boolean cold(Biome biome) {
        return biome.hasPrecipitation() && biome.getBaseTemperature() < FREEZE;
    }
}
