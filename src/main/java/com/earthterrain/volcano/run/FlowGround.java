package com.earthterrain.volcano.run;

import com.earthterrain.placed.PlayerBlocks;
import com.earthterrain.placed.core.PlacedBlocks.Origin;
import com.earthterrain.volcano.core.Melt;
import com.earthterrain.volcano.core.PyroFlow;
import com.earthterrain.weather.WeatherConfig;
import java.util.function.IntBinaryOperator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

/** What a pyroclastic flow does to one column of blocks, and who is safe from it (G4.1.1.13). Server thread, loaded chunks only. */
final class FlowGround {
    /** Blocks looked down through; speed from which trees do not stay standing. */
    private static final int DEEP = 128;
    static final int FELLS = 28;
    /** No neighbour reacts: for what grows. */
    private static final int QUIET = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    private FlowGround() {}

    /**
     * Burns what burns from the top down to the first thing that does not, melts ice ({@link Melt}), and leaves ash there, unless ice or
     * water was on top. Doing it twice changes nothing more.
     *
     * @param water Y of the highest water the land was made with at x, z
     */
    static void column(ServerLevel level, int x, int z, int speed, int ash, IntBinaryOperator water) {
        boolean builds = WeatherConfig.destroyBuilds();
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
        int wetUpTo = Integer.MIN_VALUE;
        boolean wet = false, iced = false;
        for (int y = top; y > Math.max(top - DEEP, level.getMinBuildHeight()); y--) {
            BlockState s = level.getBlockState(at.set(x, y, z));
            if (s.isAir()) continue;
            if (!s.getFluidState().isEmpty()) {
                if (water(level, at, s)) sunk(level, x, y - 1, z, builds);
                return;
            }
            boolean ashes = s.is(AshBlock.BLOCK), snow = s.is(Blocks.SNOW) || s.is(Blocks.SNOW_BLOCK) || s.is(Blocks.POWDER_SNOW), plant = s.getBlock() instanceof BushBlock || s.is(BlockTags.LEAVES),
                    log = s.is(BlockTags.LOGS);
            Origin by = ashes ? Origin.NATURAL : PlayerBlocks.origin(level, at);
            boolean spared = !builds && (by == Origin.PLAYER || by == Origin.UNKNOWN && !snow && !plant && !log);
            if (s.is(BlockTags.ICE)) {
                if (spared) return;
                if (!iced) {
                    int bottom = y;
                    while (bottom > level.getMinBuildHeight() && level.getBlockState(at.set(x, bottom - 1, z)).is(BlockTags.ICE)) bottom--;
                    wetUpTo = Melt.level(water.applyAsInt(x, z), y, bottom, level.getFluidState(at.set(x, bottom - 1, z)).is(FluidTags.WATER));
                    iced = true;
                    at.set(x, y, z);
                }
                wet |= Melt.water(y, wetUpTo);
                level.setBlock(at.immutable(), Melt.water(y, wetUpTo) ? Blocks.WATER.defaultBlockState() : Blocks.AIR.defaultBlockState(), QUIET);
                continue;
            }
            // Under what melted to water: nothing more is done.
            if (wet) return;
            // Ash an earlier flow left on ice goes with the ice.
            if (ashes && level.getBlockState(at.below()).is(BlockTags.ICE)) {
                level.setBlock(at.immutable(), Blocks.AIR.defaultBlockState(), QUIET);
                continue;
            }
            if (snow || plant || s.ignitedByLava()) {
                if (spared) return;
                // Trunks stay as bare poles, but for the fastest part of the way.
                if (log && by != Origin.PLAYER && speed < FELLS) return;
                level.setBlock(at.immutable(), Blocks.AIR.defaultBlockState(), snow || plant ? QUIET : Block.UPDATE_ALL);
                continue;
            }
            if (ashes) {
                if (s.getValue(AshBlock.LAYERS) < ash) level.setBlock(at.immutable(), AshBlock.of(ash), QUIET);
                return;
            }
            if (!spared && Block.isFaceFull(s.getCollisionShape(level, at), Direction.UP)) {
                BlockPos over = new BlockPos(x, y + 1, z);
                BlockState layer = AshBlock.of(ash);
                if (level.getBlockState(over).isAir() && layer.canSurvive(level, over)) level.setBlock(over, layer, QUIET);
            }
            return;
        }
    }

    private static boolean water(ServerLevel level, BlockPos at, BlockState s) {
        return s.getFluidState().is(FluidTags.WATER) && s.getCollisionShape(level, at).isEmpty();
    }

    /** Ice under the water's top, as an iceberg's foot, melts too. */
    private static void sunk(ServerLevel level, int x, int from, int z, boolean builds) {
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        Melt.sunk(y -> {
            BlockState s = level.getBlockState(at.set(x, y, z));
            if (!s.is(BlockTags.ICE)) return water(level, at, s) ? Melt.Cell.WATER : Melt.Cell.OTHER;
            Origin by = builds ? Origin.NATURAL : PlayerBlocks.origin(level, at);
            return by == Origin.PLAYER || by == Origin.UNKNOWN ? Melt.Cell.OTHER : Melt.Cell.ICE;
        }, from, level.getMinBuildHeight(), y -> level.setBlock(new BlockPos(x, y, z), Blocks.WATER.defaultBlockState(), QUIET));
    }

    /**
     * Damage a second to somebody the cloud goes over: 8 in the open, 2 behind stone with one side open, 0 when safe. Safe are: being under water
     * with two more blocks of it over the eyes, being more than 4 blocks under the ground with rock overhead (not in an open pit or cutting), and a closed room: from
     * the eyes up and to the four sides the first full block within reach is one that neither burns nor breaks easily (glass does), or a closed door.
     */
    static float harm(ServerLevel level, Entity e, PyroFlow.Chunk chunk, int cell) {
        double eye = e.getEyeY();
        if (e.getY() > chunk.ground[cell] + chunk.high(cell)) return 0;
        BlockPos at = BlockPos.containing(e.getX(), eye, e.getZ());
        // The roof has to be under the old ground too: a bridge over a cutting keeps nothing out.
        if (eye < chunk.ground[cell] - 4 && closed(level, at, Direction.UP, chunk.ground[cell] - at.getY())) return 0;
        if (level.getFluidState(at).is(FluidTags.WATER) && level.getFluidState(at.above(2)).is(FluidTags.WATER)) return 0;
        if (!closed(level, at, Direction.UP, 24)) return 8;
        int open = 0;
        for (Direction d : Direction.Plane.HORIZONTAL) if (!closed(level, at, d, 12)) open++;
        return open == 0 ? 0 : open == 1 ? 2 : 8;
    }

    private static boolean closed(ServerLevel level, BlockPos from, Direction way, int reach) {
        BlockPos.MutableBlockPos at = from.mutable();
        for (int k = 0; k < reach; k++) {
            at.move(way);
            if (!level.hasChunkAt(at)) return false;
            BlockState s = level.getBlockState(at);
            // Shut, a door of any kind keeps it out; open, it lets it in whatever stands behind.
            if (s.getBlock() instanceof DoorBlock) return !s.getValue(DoorBlock.OPEN);
            // A pane is a window too, whatever stands behind it.
            if (s.getBlock() instanceof IronBarsBlock) return false;
            // The first full block decides: glass with a wall of another house behind it is still a window.
            if (s.isCollisionShapeFullBlock(level, at)) return !s.ignitedByLava() && s.getBlock().getExplosionResistance() >= 0.5f;
        }
        return false;
    }
}
