package com.earthterrain.mixin;

import com.earthterrain.weather.GameWeather;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.level.ServerLevelAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Monsters spawn by day only where the simulated thunderstorm is. */
@Mixin(Monster.class)
abstract class MonsterMixin {
    @ModifyExpressionValue(method = "isDarkEnoughToSpawn", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;isThundering()Z"))
    private static boolean earthTerrain$thunderAtPlace(boolean thunder, ServerLevelAccessor level, BlockPos pos, RandomSource random) {
        return GameWeather.thunderAt(level.getLevel(), pos, thunder);
    }
}
