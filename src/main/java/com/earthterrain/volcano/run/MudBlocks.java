package com.earthterrain.volcano.run;

import com.earthterrain.gen.core.Simplex;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** What a mudflow lays down: mostly mud, with drier lumps, earth and gravel in it. */
final class MudBlocks {
    private MudBlocks() {}

    /** The k-th of 64. */
    static BlockState of(int k) {
        k = k * 27 & 63;
        return (k < 34 ? Blocks.MUD : k < 44 ? Blocks.PACKED_MUD : k < 55 ? Blocks.COARSE_DIRT : Blocks.GRAVEL).defaultBlockState();
    }

    static BlockState of(int x, int y, int z) {
        return of((int) (Simplex.hash01(0x4D5544L + y, x, z) * 64));
    }
}
