package com.earthterrain.mixin;

import com.earthterrain.placed.PlayerBlocks;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import com.llamalad7.mixinextras.sugar.Local;

/** Create (when installed): the schematicannon and printed schematics build for a player (G3.3.1). Seen in 6.0.10. */
@Pseudo
@Mixin(targets = "com.simibubi.create.foundation.utility.BlockHelper", remap = false)
abstract class CreateSchematicMixin {
    @Inject(method = "placeSchematicBlock", at = @At("HEAD"), require = 0, remap = false)
    private static void earthTerrain$begin(CallbackInfo ci, @Local(argsOnly = true) Level level) {
        PlayerBlocks.begin(level);
    }

    @Inject(method = "placeSchematicBlock", at = @At("RETURN"), require = 0, remap = false)
    private static void earthTerrain$end(CallbackInfo ci, @Local(argsOnly = true) Level level) {
        if (!level.isClientSide) PlayerBlocks.end();
    }
}
