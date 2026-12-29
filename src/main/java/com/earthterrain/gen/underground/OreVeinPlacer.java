package com.earthterrain.gen.underground;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Noises;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

/** Puts the {@link OreVeins} into chunks, with vanilla's vein noises of the world. */
public final class OreVeinPlacer {
    /** The world's noises this was made for. */
    public final RandomState state;
    private final OreVeins veins;

    public OreVeinPlacer(RandomState state, OreHeights heights) {
        this.state = state;
        veins = new OreVeins(noise(state, Noises.ORE_VEININESS), noise(state, Noises.ORE_VEIN_A), noise(state, Noises.ORE_VEIN_B),
                noise(state, Noises.ORE_GAP), state.oreRandom().at(0, 0, 0).nextLong(), heights);
    }

    private static OreVeins.Noise noise(RandomState state, ResourceKey<NormalNoise.NoiseParameters> key) {
        return state.getOrCreateNoise(key)::getValue;
    }

    /** Replaces plain stone and deepslate only. Call after the rock is filled, before caves and ores. */
    public void place(ChunkAccess chunk) {
        int bottom = chunk.getMinBuildHeight();
        veins.chunk(chunk.getPos().getMinBlockX(), chunk.getPos().getMinBlockZ(), (x, y, z, kind) -> {
            if (y <= bottom) return;
            LevelChunkSection sec = chunk.getSection(chunk.getSectionIndex(y));
            BlockState old = sec.getBlockState(x & 15, y & 15, z & 15);
            if (old.is(Blocks.STONE) || old.is(Blocks.DEEPSLATE)) sec.setBlockState(x & 15, y & 15, z & 15, block(kind), false);
        });
    }

    private static BlockState block(OreVeins.Kind kind) {
        return (switch (kind) {
            case COPPER_ORE -> Blocks.COPPER_ORE;
            case RAW_COPPER -> Blocks.RAW_COPPER_BLOCK;
            case GRANITE -> Blocks.GRANITE;
            case IRON_ORE -> Blocks.DEEPSLATE_IRON_ORE;
            case RAW_IRON -> Blocks.RAW_IRON_BLOCK;
            case TUFF -> Blocks.TUFF;
        }).defaultBlockState();
    }
}
