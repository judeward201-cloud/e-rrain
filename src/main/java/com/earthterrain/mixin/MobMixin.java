package com.earthterrain.mixin;

import com.earthterrain.weather.GameWeather;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Phantom;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A phantom that came with a thunderstorm by day doesn't burn under it: in vanilla the storm's sky is no daylight. */
@Mixin(Mob.class)
abstract class MobMixin {
    @ModifyExpressionValue(method = "isSunBurnTick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;isDay()Z"))
    private boolean earthTerrain$stormHidesTheSun(boolean day) {
        Mob self = (Mob) (Object) this;
        return day && !(self instanceof Phantom && GameWeather.skyDarken(self.level(), self.blockPosition(), 0) >= 4);
    }
}
