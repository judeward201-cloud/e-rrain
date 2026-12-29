package com.earthterrain.mixin;

import com.earthterrain.gen.chunk.TerrainChunkGenerator;
import com.earthterrain.gen.underground.CaveCarver;
import com.earthterrain.gen.underground.RiverKeep;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Lava lakes, mines, geodes, springs and all other features and structures, modded ones too, leave underground rivers whole (G1.6.5.1). */
@Mixin(WorldGenRegion.class)
abstract class WorldGenRegionMixin {
    @Unique
    private RiverKeep earthTerrain$keep;
    @Unique
    private boolean earthTerrain$asked;

    @Inject(method = "setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;II)Z", at = @At("HEAD"), cancellable = true)
    private void earthTerrain$keepRivers(BlockPos pos, BlockState state, int flags, int recursion, CallbackInfoReturnable<Boolean> cir) {
        if (!earthTerrain$asked) {
            earthTerrain$asked = true;
            WorldGenRegion me = (WorldGenRegion) (Object) this;
            if (me.getLevel().getChunkSource().getGenerator() instanceof TerrainChunkGenerator g) {
                earthTerrain$keep = g.caveRivers().keep(me.getCenter().getMinBlockX(), me.getCenter().getMinBlockZ());
            }
        }
        if (earthTerrain$keep != null && !earthTerrain$keep.allows(pos.getX(), pos.getY(), pos.getZ(), CaveCarver.kind(state))) cir.setReturnValue(false);
    }
}
