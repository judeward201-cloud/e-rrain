package com.earthterrain.mixin;

import com.earthterrain.weather.GameWeather;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.FireBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Fire asks "does it rain at all" before "does it rain here"; in our overworld only the second question counts. */
@Mixin(FireBlock.class)
abstract class FireBlockMixin {
    @ModifyExpressionValue(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;isRaining()Z"))
    private boolean earthTerrain$askThePlace(boolean raining, BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        return raining || GameWeather.ours(level);
    }
}
