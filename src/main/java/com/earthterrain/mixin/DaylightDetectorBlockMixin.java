package com.earthterrain.mixin;

import com.earthterrain.weather.GameWeather;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DaylightDetectorBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A daylight detector under a simulated thunderstorm reads the storm's dark sky, as in vanilla. */
@Mixin(DaylightDetectorBlock.class)
abstract class DaylightDetectorBlockMixin {
    @ModifyExpressionValue(method = "updateSignalStrength", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getSkyDarken()I"))
    private static int earthTerrain$stormAtPlace(int darken, BlockState state, Level level, BlockPos pos) {
        return GameWeather.skyDarken(level, pos, darken);
    }
}
