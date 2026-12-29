package com.earthterrain.mixin;

import com.earthterrain.gen.chunk.TerrainChunkGenerator;
import com.earthterrain.gen.structure.StructureFit;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import java.util.Optional;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.WorldGenerationContext;
import net.minecraft.world.level.levelgen.heightproviders.HeightProvider;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.structures.JigsawStructure;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** Jigsaw structures that start underground (trial chambers, ancient cities, many mods') start at depths of our world (G1.6.4). */
@Mixin(JigsawStructure.class)
abstract class JigsawStructureMixin implements StructureFit.SurfaceStart {
    @Shadow @Final private Optional<Heightmap.Types> projectStartToHeightmap;

    @Override
    public boolean earthTerrain$startsOnSurface() {
        return projectStartToHeightmap.isPresent();
    }

    @WrapOperation(method = "findGenerationPoint", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/levelgen/heightproviders/HeightProvider;sample(Lnet/minecraft/util/RandomSource;Lnet/minecraft/world/level/levelgen/WorldGenerationContext;)I"))
    private int earthTerrain$startHeight(HeightProvider heights, RandomSource random, WorldGenerationContext world, Operation<Integer> original,
                                         Structure.GenerationContext context) {
        if (projectStartToHeightmap.isPresent() || !(context.chunkGenerator() instanceof TerrainChunkGenerator)) return original.call(heights, random, world);
        int y = original.call(heights, random, new WorldGenerationContext(context.chunkGenerator(), StructureFit.vanillaHeights()));
        return StructureFit.startHeight(y, context);
    }
}
