package com.earthterrain.mixin;

import com.earthterrain.hazard.Lightning;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The game's own lightning strike with our chance (by the storm over the chunk) and our place (high and lone ones first), in our overworld (G2.5.1). */
@Mixin(ServerLevel.class)
abstract class LightningMixin {
    /** The first roll of tickChunk is lightning's 1 in 100,000. */
    @WrapOperation(method = "tickChunk", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/RandomSource;nextInt(I)I", ordinal = 0))
    private int earthTerrain$chanceByStorm(RandomSource random, int bound, Operation<Integer> nextInt, LevelChunk chunk, int randomTickSpeed) {
        ServerLevel self = (ServerLevel) (Object) this;
        if (!Lightning.ours(self)) return nextInt.call(random, bound);
        return Lightning.strikes(self, chunk, nextInt.call(random, Lightning.bound(bound)), random) ? 0 : 1;
    }

    @WrapOperation(method = "tickChunk", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;findLightningTargetAround(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/core/BlockPos;"))
    private BlockPos earthTerrain$highPlace(ServerLevel self, BlockPos pos, Operation<BlockPos> find) {
        return find.call(self, Lightning.ours(self) ? Lightning.place(self, pos) : pos);
    }
}
