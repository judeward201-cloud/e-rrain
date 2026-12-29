package com.earthterrain.mixin;

import com.earthterrain.placed.PlayerBlocks;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Sand, gravel and anvils a player placed stay theirs when they fall (G3.3.1). */
@Mixin(FallingBlockEntity.class)
abstract class FallingBlockEntityMixin {
    @WrapMethod(method = "fall")
    private static FallingBlockEntity earthTerrain$fall(Level level, BlockPos pos, BlockState state, Operation<FallingBlockEntity> original) {
        boolean placed = PlayerBlocks.startsToFall(level, pos);
        FallingBlockEntity e = original.call(level, pos, state);
        if (placed) PlayerBlocks.carry(e);
        return e;
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"))
    private boolean earthTerrain$land(Level level, BlockPos pos, BlockState state, int flags, Operation<Boolean> original) {
        boolean set = original.call(level, pos, state, flags);
        if (set) PlayerBlocks.landed((FallingBlockEntity) (Object) this, pos);
        return set;
    }
}
