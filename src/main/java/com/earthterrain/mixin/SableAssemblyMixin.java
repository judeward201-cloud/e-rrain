package com.earthterrain.mixin;

import com.earthterrain.placed.PlayerBlocks;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import com.llamalad7.mixinextras.sugar.Local;

/** Sable (when installed): airships are built of player blocks, on the way up and when they are put back (G3.3.1). Seen in 2.0.3. */
@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.api.SubLevelAssemblyHelper", remap = false)
abstract class SableAssemblyMixin {
    @Inject(method = "moveBlocks", at = @At("HEAD"), require = 0, remap = false)
    private static void earthTerrain$begin(CallbackInfo ci, @Local(argsOnly = true) ServerLevel level) {
        PlayerBlocks.begin(level);
    }

    @Inject(method = "moveBlocks", at = @At("RETURN"), require = 0, remap = false)
    private static void earthTerrain$end(CallbackInfo ci, @Local(argsOnly = true) ServerLevel level) {
        if (!level.isClientSide) PlayerBlocks.end();
    }
}
