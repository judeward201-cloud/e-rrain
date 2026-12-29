package com.earthterrain.mixin;

import com.earthterrain.weather.GameWeather;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Rain and thunder in our overworld come from the simulation; also for other mods that ask. */
@Mixin(Level.class)
abstract class LevelMixin {
    @Inject(method = "isRainingAt", at = @At("HEAD"), cancellable = true)
    private void earthTerrain$rainAtPlace(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        Boolean b = GameWeather.rainingAt((Level) (Object) this, pos);
        if (b != null) cir.setReturnValue(b);
    }

    @Inject(method = "isRaining", at = @At("HEAD"), cancellable = true)
    private void earthTerrain$rainOverAPlayer(CallbackInfoReturnable<Boolean> cir) {
        Boolean b = GameWeather.raining((Level) (Object) this);
        if (b != null) cir.setReturnValue(b);
    }

    @Inject(method = "isThundering", at = @At("HEAD"), cancellable = true)
    private void earthTerrain$thunderOverAPlayer(CallbackInfoReturnable<Boolean> cir) {
        Boolean b = GameWeather.thundering((Level) (Object) this);
        if (b != null) cir.setReturnValue(b);
    }
}
