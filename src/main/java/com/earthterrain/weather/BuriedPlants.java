package com.earthterrain.weather;

import com.earthterrain.EarthTerrain;
import com.earthterrain.weather.core.BuriedColumns;
import com.mojang.serialization.Codec;
import java.util.List;
import java.util.function.IntPredicate;
import java.util.function.Supplier;
import java.util.stream.IntStream;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/**
 * The plants that lie under the snow of a chunk (G2.2.2.8), so exactly the same plant comes back when it melts,
 * also one a player placed. One number per buried plant, saved with the chunk and gone when the snow is. Only the plants
 * in {@link #KINDS} are ever buried; crops, saplings and other mods' plants stay as they are.
 * Tall plants (two blocks) go only under deep snow ({@link BuriedColumns#TALL_FROM}, G2.2.2.9).
 * Snow kept here also melts under a roof (G2.2.2.13); that includes bare spots a roof was built over ({@link #roofBuilt}).
 */
public final class BuriedPlants {
    /** Saved by index: only add at the end. */
    private static final List<Block> KINDS = List.of(Blocks.SHORT_GRASS, Blocks.FERN, Blocks.DANDELION, Blocks.POPPY,
            Blocks.BLUE_ORCHID, Blocks.ALLIUM, Blocks.AZURE_BLUET, Blocks.RED_TULIP, Blocks.ORANGE_TULIP, Blocks.WHITE_TULIP,
            Blocks.PINK_TULIP, Blocks.OXEYE_DAISY, Blocks.CORNFLOWER, Blocks.LILY_OF_THE_VALLEY, Blocks.DEAD_BUSH,
            Blocks.TALL_GRASS, Blocks.LARGE_FERN, Blocks.SUNFLOWER, Blocks.LILAC, Blocks.ROSE_BUSH, Blocks.PEONY);

    /** From this index on the plants are two blocks tall: {@code y} is their lower half. */
    private static final int FIRST_TALL = KINDS.indexOf(Blocks.TALL_GRASS);

    private static final DeferredRegister<AttachmentType<?>> TYPES =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, EarthTerrain.MODID);
    private static final Supplier<AttachmentType<BuriedColumns>> TYPE = TYPES.register("buried_plants",
            () -> AttachmentType.builder(() -> new BuriedColumns(IntStream.empty()))
                    .serialize(Codec.INT_STREAM.xmap(BuriedColumns::new, BuriedColumns::packed)).build());

    private BuriedPlants() {}

    public static void register(IEventBus modBus) {
        TYPES.register(modBus);
    }

    /** A small plant that any snow buries. */
    public static boolean canBury(BlockState s) {
        int kind = s.isAir() ? -1 : KINDS.indexOf(s.getBlock());
        return kind >= 0 && kind < FIRST_TALL;
    }

    /** Whether snow that is to be {@code layers} deep buries the plant {@code s} at {@code pos}: tall ones, whole, in deep snow. */
    static boolean canBury(LevelChunk chunk, BlockPos pos, BlockState s, int layers) {
        if (canBury(s)) return true;
        if (KINDS.indexOf(s.getBlock()) < FIRST_TALL || !BuriedColumns.covers(true, layers) || s.getValue(DoublePlantBlock.HALF) != DoubleBlockHalf.LOWER) return false;
        BlockState above = chunk.getBlockState(pos.above());
        return above.is(s.getBlock()) && above.getValue(DoublePlantBlock.HALF) == DoubleBlockHalf.UPPER;
    }

    /** Remembers what snow is about to cover at {@code pos}: a plant, or bare ground (air). */
    public static void bury(ChunkAccess chunk, BlockPos pos, BlockState covered) {
        int kind = KINDS.indexOf(covered.getBlock()), column = column(pos);
        if (kind >= 0) {
            chunk.getData(TYPE.get()).bury(column, pos.getY(), kind);
            chunk.setUnsaved(true);
        } else {
            BuriedColumns b = chunk.getExistingDataOrNull(TYPE.get());
            if (b != null && b.kindAt(column, pos.getY()) >= 0) forget(chunk, b, column);
        }
    }

    /** What is kept of a chunk, or null. */
    static BuriedColumns of(LevelChunk chunk) {
        return chunk.getExistingDataOrNull(TYPE.get());
    }

    /**
     * A block was put into a loaded chunk. If it is the first roof over snow that lay in the open, that snow is remembered, so
     * it still melts; snow laid under a roof later is a player's and stays.
     */
    public static void roofBuilt(LevelChunk chunk, BlockPos pos, BlockState old, BlockState now) {
        if (!now.blocksMotion() || old.blocksMotion() || now.is(BlockTags.LEAVES)) return;
        if (chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, pos.getX() & 15, pos.getZ() & 15) != pos.getY()) return; // under another roof
        if (!ClearedSnow.watched(chunk)) return;
        BlockPos.MutableBlockPos at = pos.mutable();
        IntPredicate snow = y -> chunk.getBlockState(at.setY(y)).is(Blocks.SNOW);
        IntPredicate closed = y -> {
            BlockState s = chunk.getBlockState(at.setY(y));
            return !s.is(BlockTags.LEAVES) && (s.blocksMotion() || !s.getFluidState().isEmpty());
        };
        int y = BuriedColumns.snowUnder(pos.getY(), chunk.getMinBuildHeight(), snow, closed);
        BuriedColumns b = of(chunk);
        if (y == BuriedColumns.NONE || b != null && b.has(column(pos)) && b.y(column(pos)) == y) return;
        chunk.getData(TYPE.get()).bury(column(pos), y, BuriedColumns.BARE);
        chunk.setUnsaved(true);
    }

    /** Snow was taken away, not melted: what a player lays there next under the roof is not the weather's. */
    static void snowTaken(LevelChunk chunk, BlockPos pos) {
        BuriedColumns b = of(chunk);
        if (b != null && b.kindAt(column(pos), pos.getY()) == BuriedColumns.BARE) forget(chunk, b, column(pos));
    }

    /** Takes away the upper half of a tall plant about to be buried, without the drops and particles of a broken one. */
    static void removeTop(ServerLevel level, BlockPos pos, BlockState covered) {
        if (covered.getBlock() instanceof DoublePlantBlock) {
            level.setBlock(pos.above(), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS);
        }
    }

    /**
     * The plant that comes up where the last snow at {@code pos} melts, or air. Forgets it. Of a tall plant this is the
     * lower half: call {@link #growTop} once it stands. With something built right above, where vanilla would have broken
     * the plant, it drops as an item instead.
     */
    static BlockState comeBack(ServerLevel level, LevelChunk chunk, BlockPos pos) {
        BuriedColumns b = chunk.getExistingDataOrNull(TYPE.get());
        int kind = b == null ? -1 : b.kindAt(column(pos), pos.getY());
        if (kind < 0) return Blocks.AIR.defaultBlockState();
        forget(chunk, b, column(pos));
        if (kind == BuriedColumns.BARE) return Blocks.AIR.defaultBlockState();
        BlockState s = KINDS.get(Math.min(kind, KINDS.size() - 1)).defaultBlockState();
        BuriedColumns.Return back = BuriedColumns.comesBack(s.getBlock() instanceof DoublePlantBlock, s.canSurvive(level, pos),
                level.getBlockState(pos.above()).isAir());
        if (back == BuriedColumns.Return.DROPS) Block.dropResources(s, level, pos);
        return back == BuriedColumns.Return.STANDS ? s : Blocks.AIR.defaultBlockState();
    }

    /** Puts the upper half on a tall plant that came back at {@code pos}. */
    static void growTop(ServerLevel level, BlockPos pos, BlockState plant) {
        if (plant.getBlock() instanceof DoublePlantBlock) {
            level.setBlock(pos.above(), plant.setValue(DoublePlantBlock.HALF, DoubleBlockHalf.UPPER), Block.UPDATE_CLIENTS);
        }
    }

    /** Plants whose snow is gone without melting (shovelled, or melted by a torch) come up too, unless something is there now. */
    static void comeUpWhereCleared(ServerLevel level, LevelChunk chunk) {
        BuriedColumns b = chunk.getExistingDataOrNull(TYPE.get());
        if (b == null) return;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int column : b.columns()) {
            pos.set(chunk.getPos().getMinBlockX() + (column & 15), b.y(column), chunk.getPos().getMinBlockZ() + (column >> 4));
            BlockState at = chunk.getBlockState(pos);
            if (at.is(Blocks.SNOW)) continue;
            if (!at.isAir()) { // something else stands there now
                forget(chunk, b, column);
                continue;
            }
            BlockState plant = comeBack(level, chunk, pos);
            boolean natural = level.getBlockState(pos.below()).is(BlockTags.DIRT) || plant.is(Blocks.DEAD_BUSH); // not on farmland
            if (!natural || plant.isAir()) continue;
            level.setBlock(pos.immutable(), plant, 2);
            growTop(level, pos.immutable(), plant);
        }
    }

    private static void forget(ChunkAccess chunk, BuriedColumns b, int column) {
        b.forget(column);
        if (b.isEmpty()) chunk.removeData(TYPE.get());
        chunk.setUnsaved(true);
    }

    private static int column(BlockPos pos) {
        return (pos.getZ() & 15) << 4 | pos.getX() & 15;
    }
}
