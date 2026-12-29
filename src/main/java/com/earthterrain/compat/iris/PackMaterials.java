package com.earthterrain.compat.iris;

import com.earthterrain.flood.write.FloodWaterBlock;
import com.earthterrain.volcano.run.AshBlock;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Shader packs know blocks by a number each pack gives to their names, and none names ours. Our blocks get the number of the game's block
 * they look like. A pack that does name them keeps its own choice.
 */
public final class PackMaterials {
    private PackMaterials() {}

    /** @param ids the list Iris just made from the pack, before anything reads it */
    public static void add(Object2IntMap<BlockState> ids) {
        for (BlockState s : states(FloodWaterBlock.BLOCK.get())) {
            same(ids, s, Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, s.getValue(LiquidBlock.LEVEL)));
        }
        // Not snow: packs let light shine through that and give it gloss. A carpet is matte, and as thin to their coloured light.
        for (BlockState s : states(AshBlock.BLOCK.get())) {
            boolean full = s.getValue(SnowLayerBlock.LAYERS) == SnowLayerBlock.MAX_HEIGHT;
            same(ids, s, (full ? Blocks.GRAVEL : Blocks.GRAY_CARPET).defaultBlockState());
        }
    }

    private static Iterable<BlockState> states(Block b) {
        return b.getStateDefinition().getPossibleStates();
    }

    static <S> void same(Object2IntMap<S> ids, S ours, S theirs) {
        if (ids.containsKey(theirs)) ids.putIfAbsent(ours, ids.getInt(theirs));
    }
}
