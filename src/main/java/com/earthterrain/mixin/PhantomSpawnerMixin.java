package com.earthterrain.mixin;

import com.earthterrain.weather.GameWeather;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.PhantomSpawner;
import net.neoforged.neoforge.event.entity.player.PlayerSpawnPhantomsEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Phantoms come by day in a simulated thunderstorm, but only to the players who are under it. */
@Mixin(PhantomSpawner.class)
abstract class PhantomSpawnerMixin {
    @ModifyExpressionValue(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;getSkyDarken()I"))
    private int earthTerrain$stormOverAPlayer(int darken, ServerLevel level, boolean monsters, boolean animals) {
        return GameWeather.darkestSky(level, darken);
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/neoforged/neoforge/event/entity/player/PlayerSpawnPhantomsEvent;shouldSpawnPhantoms(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;)Z"))
    private boolean earthTerrain$darkAtPlace(PlayerSpawnPhantomsEvent event, ServerLevel level, BlockPos pos, Operation<Boolean> original) {
        return GameWeather.skyDarken(level, pos, level.getSkyDarken()) >= 5 && original.call(event, level, pos);
    }
}
