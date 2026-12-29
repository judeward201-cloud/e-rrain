package com.earthterrain.mixin;

import com.earthterrain.placed.PlayerBlocks;
import com.earthterrain.weather.BuriedPlants;
import com.earthterrain.weather.ClearedSnow;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Snow that is taken away stays gone until it snows again: no event covers every way it can go (G2.2.2.11).
 * Snow that a roof is built over still melts (G2.2.2.13). Marks of player blocks follow every change (G3.3.1). */
@Mixin(LevelChunk.class)
abstract class LevelChunkMixin {
    @Inject(method = "setBlockState", at = @At("RETURN"))
    private void earthTerrain$snowTaken(BlockPos pos, BlockState state, boolean moving, CallbackInfoReturnable<BlockState> cir) {
        BlockState old = cir.getReturnValue();
        if (old == null) return;
        ClearedSnow.blockChanged((LevelChunk) (Object) this, pos, old, state);
        BuriedPlants.roofBuilt((LevelChunk) (Object) this, pos, old, state);
        PlayerBlocks.blockChanged((LevelChunk) (Object) this, pos, old, state);
    }
}
