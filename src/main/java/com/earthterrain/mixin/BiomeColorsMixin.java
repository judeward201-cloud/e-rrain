package com.earthterrain.mixin;

import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.world.level.ColorResolver;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Lets crater lakes have a colour of their own ({@code LakeLook}): the game and Sodium both ask this one for water, with the place. Set before there is any level. */
@Mixin(BiomeColors.class)
public interface BiomeColorsMixin {
    @Mutable
    @Accessor("WATER_COLOR_RESOLVER")
    static void earth_terrain$setWater(ColorResolver water) {
        throw new AssertionError();
    }
}
