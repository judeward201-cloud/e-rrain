package com.earthterrain.mixin;

import com.earthterrain.weather.GameWeather;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.level.storage.loot.predicates.WeatherCheck;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The data packs' "weather_check" (Channeling, loot, advancements) answers for the place it is asked at, if it has one. */
@Mixin(WeatherCheck.class)
abstract class WeatherCheckMixin {
    @ModifyExpressionValue(method = "test(Lnet/minecraft/world/level/storage/loot/LootContext;)Z", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;isRaining()Z"))
    private boolean earthTerrain$rainAtPlace(boolean raining, LootContext context) {
        Vec3 at = context.getParamOrNull(LootContextParams.ORIGIN);
        return at == null ? raining : GameWeather.fallsAt(context.getLevel(), BlockPos.containing(at), raining);
    }

    @ModifyExpressionValue(method = "test(Lnet/minecraft/world/level/storage/loot/LootContext;)Z", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;isThundering()Z"))
    private boolean earthTerrain$thunderAtPlace(boolean thunder, LootContext context) {
        Vec3 at = context.getParamOrNull(LootContextParams.ORIGIN);
        return at == null ? thunder : GameWeather.thunderAt(context.getLevel(), BlockPos.containing(at), thunder);
    }
}
