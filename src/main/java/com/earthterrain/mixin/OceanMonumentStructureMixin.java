package com.earthterrain.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.structures.OceanMonumentStructure;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Vanilla lays a monument out again when its chunk is loaded, always at its own height: put it back on our sea floor (G1.6.4). */
@Mixin(OceanMonumentStructure.class)
abstract class OceanMonumentStructureMixin {
    @ModifyReturnValue(method = "regeneratePiecesAfterLoad", at = @At("RETURN"))
    private static PiecesContainer earthTerrain$sameHeight(PiecesContainer made, ChunkPos pos, long seed, PiecesContainer saved) {
        if (made == saved || made.isEmpty() || saved.isEmpty()) return made;
        int dy = saved.pieces().get(0).getBoundingBox().minY() - made.pieces().get(0).getBoundingBox().minY();
        if (dy != 0) made.pieces().forEach(p -> p.move(0, dy, 0));
        return made;
    }
}
