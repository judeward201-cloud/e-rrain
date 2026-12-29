package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.BiomeId;
import com.earthterrain.gen.feature.ClimateFreezeFeature;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.SnowyDirtBlock;
import net.minecraft.world.level.block.state.BlockState;

/** The chunk fill's blocks for {@link FarColumn}: the same {@link Surface}, so far terrain wears the same top blocks. */
public final class FarBlocks implements FarColumn.Palette<BlockState> {
    private final Surface surface;
    private final ClimateBiomeSource biomes;

    public FarBlocks(TerrainChunkGenerator gen) {
        surface = new Surface(gen.manager().noise);
        biomes = (ClimateBiomeSource) gen.getBiomeSource();
    }

    public BlockState water() { return Surface.WATER; }
    public BlockState air() { return Blocks.AIR.defaultBlockState(); }
    public BlockState stone() { return Surface.STONE; }
    public BlockState deepslate() { return Surface.DEEPSLATE; }

    public BlockState ice() { return Blocks.ICE.defaultBlockState(); }
    public BlockState snow(int layers) { return Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, layers); }
    public boolean cold(BiomeId b) { return ClimateFreezeFeature.cold(biomes.holder(b).value()); }

    public BlockState underSnow(BlockState top) {
        return top.hasProperty(SnowyDirtBlock.SNOWY) ? top.setValue(SnowyDirtBlock.SNOWY, true) : top;
    }

    public BlockState leaves(FarColumn.Tree t) {
        return (switch (t) {
            case OAK -> Blocks.OAK_LEAVES;
            case SPRUCE -> Blocks.SPRUCE_LEAVES;
            case BIRCH -> Blocks.BIRCH_LEAVES;
            case DARK_OAK -> Blocks.DARK_OAK_LEAVES;
            case JUNGLE -> Blocks.JUNGLE_LEAVES;
            case ACACIA -> Blocks.ACACIA_LEAVES;
            case MANGROVE -> Blocks.MANGROVE_LEAVES;
        }).defaultBlockState();
    }

    public void begin(int x, int z, ColumnSampler.Column c) { surface.begin(x, z, c); }
    public BlockState at(int y) { return surface.at(y); }
}
