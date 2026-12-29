package com.earthterrain.mixin;

import com.earthterrain.EarthTerrain;
import com.earthterrain.compat.iris.PackMaterials;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Iris (when installed): our blocks join the list of a shader pack's materials as soon as it is made. Seen in 1.8.14. */
@Pseudo
@Mixin(targets = "net.irisshaders.iris.shaderpack.materialmap.BlockMaterialMapping", remap = false)
abstract class IrisBlockIdsMixin {
    @Inject(method = "createBlockStateIdMap", at = @At("RETURN"), require = 0, remap = false)
    private static void earthTerrain$ourBlocks(CallbackInfoReturnable<Object2IntMap<BlockState>> cir) {
        try {
            PackMaterials.add(cir.getReturnValue());
        } catch (RuntimeException e) {
            EarthTerrain.LOGGER.warn("Shader packs won't know our blocks: {}", e.toString());
        }
    }
}
