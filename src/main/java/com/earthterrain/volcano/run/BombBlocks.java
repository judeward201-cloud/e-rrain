package com.earthterrain.volcano.run;

import com.earthterrain.volcano.core.BombStrike;
import com.earthterrain.weather.WeatherConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** The blocks a volcanic bomb finds and changes (G4.1.1.10). Server thread, only where the chunks round it are loaded. */
final class BombBlocks implements BombStrike.Blocks {
    private final ServerLevel level;
    private final LavaBlocks builds;

    BombBlocks(ServerLevel level) {
        this.level = level;
        builds = new LavaBlocks(level, null); // only asked what is spared
    }

    @Override
    public BombStrike.Kind kind(int x, int y, int z) {
        if (level.isOutsideBuildHeight(y)) return BombStrike.Kind.HARD;
        BlockPos pos = new BlockPos(x, y, z);
        BlockState s = level.getBlockState(pos);
        if (s.isAir()) return BombStrike.Kind.AIR;
        if (builds.spared(pos, s)) return BombStrike.Kind.SPARED;
        if (!s.getFluidState().isEmpty()) return BombStrike.Kind.WATER;
        if (s.is(MoltenRock.BLOCK) || s.getDestroySpeed(level, pos) < 0 || s.getBlock().getExplosionResistance() >= 100) return BombStrike.Kind.HARD;
        return s.canBeReplaced() || s.is(BlockTags.FIRE) || s.getCollisionShape(level, pos).isEmpty() ? BombStrike.Kind.SOFT : BombStrike.Kind.SOLID;
    }

    @Override
    public void put(int x, int y, int z, BombStrike.Put what) {
        BlockPos pos = new BlockPos(x, y, z);
        BlockState to = switch (what) {
            case NOTHING -> Blocks.AIR.defaultBlockState();
            // Glows and burns, and turns to rock by itself.
            case HOT -> MoltenRock.BLOCK.get().defaultBlockState();
            case ROCK -> ((x + y + z & 1) == 0 ? Blocks.BASALT : Blocks.BLACKSTONE).defaultBlockState();
            case FIRE -> BaseFireBlock.getState(level, pos);
        };
        if (what == BombStrike.Put.FIRE && !to.canSurvive(level, pos)) return;
        level.setBlock(pos, to, Block.UPDATE_ALL);
        if (what == BombStrike.Put.HOT || what == BombStrike.Put.ROCK) Block.pushEntitiesUp(Blocks.AIR.defaultBlockState(), to, level, pos);
    }

    /** Fire spreads, and nobody can say how far: so none is lit where builds have to stay. */
    static boolean fires(ServerLevel level) {
        return WeatherConfig.destroyBuilds() && level.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_DOFIRETICK);
    }
}
