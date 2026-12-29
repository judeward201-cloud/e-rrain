package com.earthterrain.mixin;

import com.earthterrain.flood.write.FloodWaterBlock;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.neoforged.neoforge.common.extensions.IBlockExtension;
import org.spongepowered.asm.mixin.Mixin;

/** A river under a flood is one body of water: nothing wet draws flood water's face against it (G3.1.3). Sodium asks here too. */
@Mixin(Block.class)
abstract class BlockFluidFaceMixin implements IBlockExtension {
    @Override
    public boolean shouldHideAdjacentFluidFace(BlockState state, Direction face, FluidState adjacent) {
        return FloodWaterBlock.sameBody(state.getFluidState(), adjacent);
    }
}
