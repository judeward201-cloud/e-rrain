package com.earthterrain.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SpreadingSnowyDirtBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Vanilla grass only survives one layer of snow: under two or more it turns to dirt, so a thaw left brown meadows (G2.2.2.8). */
@Mixin(SpreadingSnowyDirtBlock.class)
abstract class SpreadingSnowyDirtBlockMixin {
    @Inject(method = "canBeGrass", at = @At("HEAD"), cancellable = true)
    private static void earthTerrain$sleepsUnderSnow(BlockState state, LevelReader level, BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        if (level.getBlockState(pos.above()).is(Blocks.SNOW)) cir.setReturnValue(true);
    }
}
