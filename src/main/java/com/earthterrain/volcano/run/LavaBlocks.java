package com.earthterrain.volcano.run;

import com.earthterrain.gen.core.Simplex;
import com.earthterrain.gen.region.RegionManager;
import com.earthterrain.placed.PlayerBlocks;
import com.earthterrain.placed.core.PlacedBlocks.Origin;
import com.earthterrain.volcano.core.LavaCover;
import com.earthterrain.volcano.core.LavaFlow;
import com.earthterrain.volcano.core.PyroFlow;
import com.earthterrain.volcano.core.StreamPlan;
import com.earthterrain.weather.WeatherConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

/** What lava finds in the blocks of loaded chunks and does to them (G4.1.1.8). Server thread only; never a neighbour update for the lava itself. */
final class LavaBlocks implements LavaCover.Blocks {
    /** What {@link #ground} returns besides a height. */
    static final int WALL = Integer.MIN_VALUE, WATER = WALL + 1;
    /** Blocks looked down through. */
    private static final int DEEP = 64;
    private static final int QUIET = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    private final ServerLevel level;
    private final boolean builds = WeatherConfig.destroyBuilds();
    private final BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();

    private final RegionManager rm;
    /** Ticks since the lava being laid came. */
    long ago;
    /** Y of the water {@link #ground} last came to. */
    int water;

    LavaBlocks(ServerLevel level, RegionManager rm) {
        this.level = level;
        this.rm = rm;
    }

    /** Y of the first block from the top lava can lie on, below what burns or is not a full block; or {@link #WATER}, or {@link #WALL} for a spared build. */
    int ground(int x, int z) {
        int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
        for (int y = top; y > Math.max(top - DEEP, level.getMinBuildHeight()); y--) {
            BlockState s = level.getBlockState(at.set(x, y, z));
            if (s.isAir()) continue;
            water = y;
            if (!s.getFluidState().isEmpty()) return s.getFluidState().is(FluidTags.LAVA) ? y : WATER;
            if (s.is(BlockTags.ICE)) {
                // A frozen river or lake stops it like an open one.
                int under = y - 1;
                while (under > level.getMinBuildHeight() && level.getBlockState(at.set(x, under, z)).is(BlockTags.ICE)) under--;
                if (level.getFluidState(at.set(x, under, z)).is(FluidTags.WATER)) return WATER;
                at.set(x, y, z);
            }
            if (spared(s)) return WALL;
            if (!burns(s) && (s.is(MoltenRock.BLOCK) || Block.isFaceFull(s.getCollisionShape(level, at), Direction.UP))) return y;
        }
        return WALL;
    }

    private static boolean plant(BlockState s) {
        return s.getBlock() instanceof BushBlock || s.is(BlockTags.LEAVES) || s.is(Blocks.SNOW) || s.is(Blocks.POWDER_SNOW) || s.is(AshBlock.BLOCK);
    }

    private static boolean burns(BlockState s) {
        return plant(s) || s.ignitedByLava();
    }

    boolean spared(BlockPos pos, BlockState s) {
        at.set(pos);
        return spared(s);
    }

    /** Whether the block at {@link #at} is a build that must stay. Where nobody kept track, only plain land and trees are not. */
    private boolean spared(BlockState s) {
        return !builds && spared(level, at, s);
    }

    /** Whether a block has to stay with destroyBuilds off. */
    static boolean spared(ServerLevel level, BlockPos at, BlockState s) {
        if (s.is(AshBlock.BLOCK)) return false;
        Origin by = PlayerBlocks.origin(level, at);
        return by == Origin.PLAYER || by == Origin.UNKNOWN && !plant(s) && !s.is(BlockTags.LOGS) && !land(s);
    }

    static boolean land(BlockState s) {
        return s.is(BlockTags.BASE_STONE_OVERWORLD) || s.is(BlockTags.DIRT) || s.is(BlockTags.SAND) || s.is(BlockTags.TERRACOTTA) || s.is(BlockTags.ICE) || s.is(Blocks.GRAVEL)
                || s.is(Blocks.CLAY) || s.is(Blocks.SNOW_BLOCK) || s.is(Blocks.SANDSTONE) || s.is(Blocks.RED_SANDSTONE) || s.is(Blocks.CALCITE) || s.is(Blocks.DRIPSTONE_BLOCK) || lava(s);
    }

    /** What may lie on a buried stream and goes with it when it opens. */
    static boolean loose(BlockState s) {
        return plant(s) || lava(s);
    }

    private static boolean lava(BlockState s) {
        return s.is(MoltenRock.BLOCK) || s.is(Blocks.MAGMA_BLOCK) || s.is(Blocks.BASALT) || s.is(Blocks.BLACKSTONE);
    }

    @Override
    public int open(int x, int z) {
        int y = ground(x, z), c = (z & 15) << 4 | x & 15;
        if (y == WALL) return LavaCover.BLOCKED;
        LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
        StreamPlan plan = Beds.get(rm, PyroFlow.key(x >> 4, z >> 4));
        if (plan == null || chunk == null) {
            if (y == WATER) return LavaCover.BLOCKED;
        } else if (y == WATER) {
            if (!Buryings.lava(level, chunk, plan, c, ago)) return LavaCover.BLOCKED;
            y = plan.top[c];
        } else {
            Buryings.over(level, chunk, plan, c, ago);
        }
        for (int k = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1; k > y; k--) {
            BlockState s = level.getBlockState(at.set(x, k, z));
            if (!s.isAir()) remove(s);
        }
        return y;
    }

    private void remove(BlockState s) {
        // Leaves must hear that their trunk is gone, or they hang in the air.
        level.setBlock(at.immutable(), Blocks.AIR.defaultBlockState(), plant(s) ? QUIET : Block.UPDATE_ALL);
        if (s.ignitedByLava() && level.random.nextInt(6) == 0) level.sendParticles(ParticleTypes.LARGE_SMOKE, at.getX() + 0.5, at.getY() + 0.5, at.getZ() + 0.5, 4, 0.3, 0.3, 0.3, 0.02);
        if (level.random.nextInt(24) == 0) level.playSound(null, at, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.4f, 0.8f + level.random.nextFloat() * 0.4f);
    }

    @Override
    public void lay(int x, int y, int z, int heat) {
        if (LostTops.above(x, y, z)) return;
        BlockState was = level.getBlockState(at.set(x, y, z)), to = of(x, y, z, heat);
        if (!was.isAir() && (spared(was) || was.getFluidState().is(FluidTags.WATER))) return;
        BlockPos pos = at.immutable();
        level.setBlock(pos, to, was.isAir() || plant(was) ? QUIET : Block.UPDATE_ALL);
        Block.pushEntitiesUp(Blocks.AIR.defaultBlockState(), to, level, pos);
    }

    @Override
    public void turn(int x, int y, int z, int heat, boolean top) {
        // Somebody may have dug it away or built there since.
        if (!lava(level.getBlockState(at.set(x, y, z))) || PlayerBlocks.origin(level, at) == Origin.PLAYER) return;
        level.setBlock(at.immutable(), of(x, y, z, heat), QUIET);
        if (top && heat == LavaFlow.MOLTEN && plant(level.getBlockState(at.set(x, y + 1, z))) && PlayerBlocks.origin(level, at) != Origin.PLAYER) {
            level.setBlock(at.immutable(), Blocks.AIR.defaultBlockState(), QUIET);
        }
    }

    /** Basalt with patches of blackstone, as the volcanic rock of the land has basalt too. */
    private static BlockState of(int x, int y, int z, int heat) {
        return heat == LavaFlow.MOLTEN ? MoltenRock.BLOCK.get().defaultBlockState() : heat == LavaFlow.CRUST ? Blocks.MAGMA_BLOCK.defaultBlockState()
                : (Simplex.hash01(0x424C4B53L + (y >> 1), x >> 1, z >> 1) < 0.3 ? Blocks.BLACKSTONE : Blocks.BASALT).defaultBlockState();
    }
}
