package com.earthterrain.mixin;

import com.earthterrain.placed.PlayerBlocks;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import org.spongepowered.asm.mixin.Mixin;

/** Blocks put down with a block item are remembered (G3.3.1): players, dispensers and other mods' machines all come by here. */
@Mixin(BlockItem.class)
abstract class BlockItemMixin {
    @WrapMethod(method = "place")
    private InteractionResult earthTerrain$placed(BlockPlaceContext context, Operation<InteractionResult> original) {
        if (!PlayerBlocks.begin(context.getLevel())) return original.call(context);
        try {
            return original.call(context);
        } finally {
            PlayerBlocks.end();
        }
    }
}
