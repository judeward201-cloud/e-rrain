package com.earthterrain.mixin;

import com.earthterrain.weather.GameWeather;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.Biome;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerLevel.class)
abstract class ServerLevelMixin {
    /**
     * Vanilla's timers (world data, shared by all dimensions) go on, so other dimensions keep their weather; our
     * overworld's own rain and thunder stay at 0 and nothing is sent to its players.
     */
    @Inject(method = "advanceWeatherCycle", cancellable = true, at = @At(value = "FIELD", opcode = Opcodes.PUTFIELD,
            target = "Lnet/minecraft/server/level/ServerLevel;oThunderLevel:F", ordinal = 0))
    private void earthTerrain$noVanillaWeather(CallbackInfo ci) {
        ServerLevel self = (ServerLevel) (Object) this;
        if (!GameWeather.ours(self)) return;
        self.setRainLevel(0);
        self.setThunderLevel(0);
        ci.cancel();
    }

    /** Lightning only under a simulated thunderstorm. */
    @WrapOperation(method = "tickChunk", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;isRainingAt(Lnet/minecraft/core/BlockPos;)Z"))
    private boolean earthTerrain$lightningAtPlace(ServerLevel self, BlockPos pos, Operation<Boolean> rainingAt) {
        return GameWeather.thunderAt(self, pos, true) && rainingAt.call(self, pos);
    }

    @ModifyExpressionValue(method = "tickPrecipitation", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;isRaining()Z"))
    private boolean earthTerrain$fallsAtPlace(boolean raining, BlockPos pos) {
        ServerLevel self = (ServerLevel) (Object) this;
        return GameWeather.fallsAt(self, self.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, pos), raining);
    }

    /** Cauldrons fill with what the simulation lets fall, not with what the biome would. */
    @WrapOperation(method = "tickPrecipitation", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/biome/Biome;getPrecipitationAt(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/biome/Biome$Precipitation;"))
    private Biome.Precipitation earthTerrain$kindAtPlace(Biome biome, BlockPos pos, Operation<Biome.Precipitation> original) {
        Biome.Precipitation p = GameWeather.precipitationAt((ServerLevel) (Object) this, pos);
        return p != null ? p : original.call(biome, pos);
    }

    @ModifyExpressionValue(method = "tickPrecipitation", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/biome/Biome;shouldFreeze(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;)Z"))
    private boolean earthTerrain$noBiomeIce(boolean freeze) {
        return freeze && !GameWeather.laysSnow((ServerLevel) (Object) this);
    }

    @ModifyExpressionValue(method = "tickPrecipitation", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/biome/Biome;shouldSnow(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;)Z"))
    private boolean earthTerrain$noBiomeSnow(boolean snow) {
        return snow && !GameWeather.laysSnow((ServerLevel) (Object) this);
    }
}
