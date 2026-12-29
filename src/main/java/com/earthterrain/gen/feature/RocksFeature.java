package com.earthterrain.gen.feature;

import com.earthterrain.gen.chunk.RockGround;
import com.earthterrain.gen.chunk.TerrainChunkGenerator;
import com.earthterrain.gen.core.BiomeId;
import com.earthterrain.gen.core.Rocks;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

/**
 * Boulders and crags (G1.9.7.2, G1.9.33), one call per chunk; {@link Rocks} says where and what shape. Does nothing in
 * other world types. Each column is filled from just below the ground up to the rock's top, so no rock floats.
 */
public final class RocksFeature extends Feature<NoneFeatureConfiguration> {
    public RocksFeature() {
        super(NoneFeatureConfiguration.CODEC);
    }

    @Override
    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> ctx) {
        if (!(ctx.chunkGenerator() instanceof TerrainChunkGenerator gen)) return false;
        WorldGenLevel level = ctx.level();
        ChunkPos cp = new ChunkPos(ctx.origin());
        var rm = gen.manager();
        RockGround ground = new RockGround(rm, cp.x, cp.z);
        boolean any = false;
        for (Rocks.Rock r : Rocks.inChunk(rm.noise(), cp.x, cp.z, ground)) {
            if (!nearStructure(level, r)) any |= place(level, ground, r);
        }
        return any;
    }

    private static boolean place(WorldGenLevel level, RockGround ground, Rocks.Rock r) {
        int gy = ground.surfaceY(r.x(), r.z());
        // A cave mouth or ravine opens here.
        if (groundY(level, r.x(), r.z()) < gy - 1 || level.isEmptyBlock(new BlockPos(r.x(), gy, r.z()))) return false;
        BiomeId biome = ground.biome(r.x(), r.z());
        if (biome == null) return false;
        Rocks.Stone main = ground.material(r);
        boolean damp = Rocks.damp(biome);
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        int reach = r.skirtReach();
        for (int x = r.x() - reach; x <= r.x() + reach; x++) {
            for (int z = r.z() - reach; z <= r.z() + reach; z++) {
                int g = groundY(level, x, z);
                if (Math.abs(g - gy) > 8) continue;
                int top = r.topY(x, z, gy, g);
                Rocks.Stone beside = r.top(x, z) <= 0 ? r.skirt(main, damp, x, z) : null;
                if (top == Integer.MIN_VALUE && beside == null) continue;
                if (hollow(level, p, x, g, z) || !level.getFluidState(p.set(x, g + 1, z)).isEmpty()) continue;
                if (beside != null) {
                    if (level.getBlockState(p.set(x, g, z)).is(BlockTags.DIRT)) level.setBlock(p, block(beside), Block.UPDATE_CLIENTS);
                    continue;
                }
                for (int y = g - Rocks.ROOT; y <= top; y++) {
                    if (!replaceable(level.getBlockState(p.set(x, y, z)))) {
                        if (y > g) break; // a tree or a building stands here
                        continue;
                    }
                    BlockState s = block(r.at(main, damp, x, y, z));
                    level.setBlock(p, s, Block.UPDATE_CLIENTS);
                    if (y < top) continue;
                    Rocks.Stone grown = r.cover(main, damp, x, z, levelSides(level, r, gy, x, z, top));
                    if (grown != null) level.setBlock(p, block(grown), Block.UPDATE_CLIENTS);
                }
            }
        }
        return true;
    }

    /** How many of the four columns around are within a block of this one's top. */
    private static int levelSides(WorldGenLevel level, Rocks.Rock r, int gy, int x, int z, int top) {
        int n = 0;
        for (int k = 0; k < 4; k++) {
            int px = x + (k == 0 ? 1 : k == 1 ? -1 : 0), pz = z + (k == 2 ? 1 : k == 3 ? -1 : 0), g = groundY(level, px, pz);
            if (Math.abs(Math.max(g, r.topY(px, pz, gy, g)) - top) <= 1) n++;
        }
        return n;
    }

    /** The ground here is an overhang or the thin roof of a cave. */
    private static boolean hollow(WorldGenLevel level, BlockPos.MutableBlockPos p, int x, int g, int z) {
        for (int y = g; y >= g - 4; y--) if (level.isEmptyBlock(p.set(x, y, z))) return true;
        return false;
    }

    private static BlockState block(Rocks.Stone s) {
        return (switch (s) {
            case STONE -> Blocks.STONE;
            case GRANITE -> Blocks.GRANITE;
            case DIORITE -> Blocks.DIORITE;
            case ANDESITE -> Blocks.ANDESITE;
            case CALCITE -> Blocks.CALCITE;
            case SANDSTONE -> Blocks.SANDSTONE;
            case RED_SANDSTONE -> Blocks.RED_SANDSTONE;
            case COBBLESTONE -> Blocks.COBBLESTONE;
            case MOSSY_COBBLESTONE -> Blocks.MOSSY_COBBLESTONE;
            case TUFF -> Blocks.TUFF;
            case GRASS -> Blocks.GRASS_BLOCK;
            case GRAVEL -> Blocks.GRAVEL;
            case COARSE_DIRT -> Blocks.COARSE_DIRT;
            case MOSS -> Blocks.MOSS_BLOCK;
        }).defaultBlockState();
    }

    /** Top ground block of a column, without trees. */
    private static int groundY(WorldGenLevel level, int x, int z) {
        return level.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x, z) - 1;
    }

    private static boolean replaceable(BlockState s) {
        return s.isAir() || s.canBeReplaced() && s.getFluidState().isEmpty() || s.is(BlockTags.DIRT) || s.is(BlockTags.SAND)
                || s.is(BlockTags.BASE_STONE_OVERWORLD) || s.is(BlockTags.TERRACOTTA) || s.is(BlockTags.SNOW)
                || s.is(Blocks.GRAVEL) || s.is(Blocks.SANDSTONE) || s.is(Blocks.CALCITE) || s.is(Blocks.BASALT) || s.is(Blocks.CLAY)
                || s.is(Blocks.COBBLESTONE) || s.is(Blocks.MOSSY_COBBLESTONE);
    }

    /** A village or other surface structure reaches into a chunk the rock touches. */
    private static boolean nearStructure(WorldGenLevel level, Rocks.Rock r) {
        int m = r.reach();
        for (int cx = r.x() - m >> 4; cx <= r.x() + m >> 4; cx++) {
            for (int cz = r.z() - m >> 4; cz <= r.z() + m >> 4; cz++) {
                for (var e : level.getChunk(cx, cz, ChunkStatus.STRUCTURE_REFERENCES).getAllReferences().entrySet()) {
                    if (e.getKey().step() == GenerationStep.Decoration.SURFACE_STRUCTURES && !e.getValue().isEmpty()) return true;
                }
            }
        }
        return false;
    }
}
