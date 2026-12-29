package com.earthterrain.mixin;

import java.util.List;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceType;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** An ocean monument is one piece with its rooms inside; vanilla never moves it, so its rooms stayed behind (G1.6.4). */
@Mixin(targets = "net.minecraft.world.level.levelgen.structure.structures.OceanMonumentPieces$MonumentBuilding")
abstract class MonumentBuildingMixin extends StructurePiece {
    @Shadow @Final private List<StructurePiece> childPieces;

    private MonumentBuildingMixin(StructurePieceType type, int depth, BoundingBox box) {
        super(type, depth, box);
    }

    @Override
    public void move(int x, int y, int z) {
        super.move(x, y, z);
        for (StructurePiece room : childPieces) room.move(x, y, z);
    }
}
