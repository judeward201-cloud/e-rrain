package com.earthterrain.mixin;

import com.earthterrain.placed.PlayerBlocks;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A player's block stays theirs when a piston moves it, and a natural one stays natural (G3.3.1). */
@Mixin(PistonBaseBlock.class)
abstract class PistonBaseBlockMixin {
    @ModifyExpressionValue(method = "moveBlocks", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/piston/PistonStructureResolver;getToPush()Ljava/util/List;"))
    private List<BlockPos> earthTerrain$lift(List<BlockPos> blocks, Level level, BlockPos pos, Direction facing, boolean extending,
            @Share("lift") LocalRef<PlayerBlocks.Lift> lift) {
        lift.set(PlayerBlocks.lift(level, blocks));
        return blocks;
    }

    @Inject(method = "moveBlocks", at = @At("TAIL"))
    private void earthTerrain$putDown(Level level, BlockPos pos, Direction facing, boolean extending, CallbackInfoReturnable<Boolean> cir,
            @Share("lift") LocalRef<PlayerBlocks.Lift> lift) {
        if (lift.get() != null) PlayerBlocks.putDown(level, lift.get(), pos, facing, extending);
    }
}
