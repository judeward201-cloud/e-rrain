package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.Simplex;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** The bare rubble where a volcano blew its top off (G4.1.1.12): the same in land being made and in land already there. */
public final class LostGround {
    /** Blocks of rubble on the ground. */
    public static final int DEEP = 3;
    private static final BlockState[] ROCKS = {Blocks.TUFF.defaultBlockState(), Blocks.GRAVEL.defaultBlockState(), Blocks.ANDESITE.defaultBlockState(), Blocks.BASALT.defaultBlockState(),
            Blocks.COBBLESTONE.defaultBlockState(), Blocks.COARSE_DIRT.defaultBlockState()};
    private static final Simplex NOISE = new Simplex(0x52554242L);

    private LostGround() {}

    /** @param seed the world's */
    public static BlockState rubble(long seed, int x, int y, int z) {
        double n = NOISE.noise(x / 14.0, z / 14.0 + y / 9.0), h = Simplex.hash01(seed + y, x, z);
        return ROCKS[h < 0.12 ? 5 : h < 0.24 ? 4 : n > 0.35 ? h < 0.7 ? 2 : 3 : n < -0.3 ? 1 : 0];
    }
}
