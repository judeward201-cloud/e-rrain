package com.earthterrain.mixin;

import com.earthterrain.gen.chunk.TerrainChunkGenerator;
import com.earthterrain.gen.structure.StructureFit;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Every structure start of our worlds is fitted to the ground before it counts (G1.6.4). Other generators are left alone. */
@Mixin(Structure.class)
abstract class StructureMixin {
    @ModifyReturnValue(method = "generate", at = @At("RETURN"))
    private StructureStart earthTerrain$fit(StructureStart start, @Local Structure.GenerationContext context) {
        return start.isValid() && context.chunkGenerator() instanceof TerrainChunkGenerator ? StructureFit.fit(start, context) : start;
    }
}
