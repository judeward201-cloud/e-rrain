package com.earthterrain.placed;

import com.earthterrain.EarthTerrain;
import com.earthterrain.gen.chunk.TerrainChunkGenerator;
import com.earthterrain.placed.core.PlacedBlocks;
import com.earthterrain.placed.core.PlacedBlocks.Origin;
import com.mojang.serialization.Codec;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.BubbleColumnBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/**
 * Remembers which blocks players and their machines placed (G3.3.1), so floods, lava, slides and earthquakes can leave builds
 * alone. It only records; ask {@link #origin}. Marks live in {@link PlacedBlocks}, saved with the chunk.
 *
 * <p>Marks are set while something places blocks ({@link #begin}: any block item used by a player, a dispenser or a Create
 * deployer, and Create and Sable putting moving builds back) and kept up to date from the chunk itself, so no way of losing a
 * block is missed. Server thread and our overworld only.
 */
public final class PlayerBlocks {
    private PlayerBlocks() {}

    private static final DeferredRegister<AttachmentType<?>> TYPES =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, EarthTerrain.MODID);
    private static final Supplier<AttachmentType<PlacedBlocks>> TYPE = TYPES.register("player_blocks",
            () -> AttachmentType.builder(() -> new PlacedBlocks()).serialize(
                    Codec.BYTE_BUFFER.xmap(PlayerBlocks::read, p -> ByteBuffer.wrap(p.toBytes())), p -> !p.isBlank()).build());

    private static final String FALLING = "earth_terrain_placed";

    /** How many placings are going on, one inside another (server thread). */
    private static int placing;

    public static void register(IEventBus modBus, IEventBus gameBus) {
        TYPES.register(modBus);
        gameBus.addListener(PlayerBlocks::chunkLoaded);
        gameBus.addListener(EventPriority.LOWEST, PlayerBlocks::placedByEvent);
        gameBus.addListener((ServerTickEvent.Pre e) -> placing = 0); // if a mod's placing broke off with an error
    }

    private static PlacedBlocks read(ByteBuffer saved) {
        byte[] b = new byte[saved.remaining()];
        saved.duplicate().get(b);
        return PlacedBlocks.fromBytes(b);
    }

    /** Who put the block at {@code pos} there. A chunk that isn't loaded is {@link Origin#UNKNOWN}; loads nothing. */
    public static Origin origin(ServerLevel level, BlockPos pos) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        PlacedBlocks p = chunk == null ? null : of(chunk);
        return p == null ? Origin.UNKNOWN : p.origin(pos.getX(), pos.getY(), pos.getZ());
    }

    /** The marks of a chunk, or null if it has none and was not watched from the start. */
    public static PlacedBlocks of(LevelChunk chunk) {
        return chunk.getExistingDataOrNull(TYPE.get());
    }

    private static boolean tracked(Level l) {
        return l instanceof ServerLevel level && level.getServer().isSameThread() && level.dimension() == Level.OVERWORLD
                && level.getChunkSource().getGenerator() instanceof TerrainChunkGenerator;
    }

    /** Everything put down until {@link #end} is a player's. True if it counts (then {@code end} must follow). */
    public static boolean begin(Level level) {
        if (!tracked(level)) return false;
        placing++;
        return true;
    }

    public static void end() {
        if (placing > 0) placing--;
    }

    /** A block of a loaded chunk changed (from the chunk itself). */
    public static void blockChanged(LevelChunk chunk, BlockPos pos, BlockState old, BlockState now) {
        if (!(chunk.getLevel() instanceof ServerLevel)) return;
        PlacedBlocks p = of(chunk);
        boolean marked = p != null && p.has(pos.getX(), pos.getY(), pos.getZ());
        if (!marked && placing == 0 || !tracked(chunk.getLevel())) return;
        mark(chunk, pos, PlacedBlocks.after(marked, placing > 0, old.is(now.getBlock()), empty(now), old.canBeReplaced()));
    }

    private static boolean empty(BlockState s) {
        return s.isAir() || s.getBlock() instanceof LiquidBlock || s.getBlock() instanceof BubbleColumnBlock || s.getBlock() instanceof BaseFireBlock;
    }

    private static void mark(LevelChunk chunk, BlockPos pos, boolean placed) {
        PlacedBlocks p = of(chunk);
        if (p == null) {
            if (!placed) return;
            p = chunk.getData(TYPE.get());
        }
        if (p.set(pos.getX(), pos.getY(), pos.getZ(), placed)) chunk.setUnsaved(true);
    }

    private static void mark(Level level, BlockPos pos, boolean placed) {
        mark(level.getChunkAt(pos), pos, placed && !empty(level.getBlockState(pos)));
    }

    private static boolean marked(Level level, BlockPos pos) {
        return tracked(level) && origin((ServerLevel) level, pos) == Origin.PLAYER;
    }

    /** New chunks, and old ones no player was ever near, hold no builds: from here on their marks are complete. */
    private static void chunkLoaded(ChunkEvent.Load e) {
        if (!(e.getChunk() instanceof LevelChunk chunk) || !tracked(chunk.getLevel())) return;
        if (!e.isNewChunk() && chunk.getInhabitedTime() > 0) return;
        PlacedBlocks p = of(chunk);
        if (p != null && (p.watchedFromStart() || !p.isBlank())) return;
        PlacedBlocks fresh = new PlacedBlocks();
        fresh.watchFromStart();
        chunk.setData(TYPE.get(), fresh);
    }

    /** Mods that place blocks with their own code usually still tell others with this event. */
    private static void placedByEvent(BlockEvent.EntityPlaceEvent e) {
        if (!(e.getEntity() instanceof Player player) || !(e.getLevel() instanceof Level level) || !tracked(level)) return;
        // Bone meal comes by here too: what grows is not built.
        if (player.getMainHandItem().is(Items.BONE_MEAL) || player.getOffhandItem().is(Items.BONE_MEAL)) return;
        List<BlockSnapshot> all = e instanceof BlockEvent.EntityMultiPlaceEvent m ? m.getReplacedBlockSnapshots() : List.of(e.getBlockSnapshot());
        for (BlockSnapshot s : all) {
            // Only something put where nothing was: a hoe, an axe or a shovel also gets here, by changing a block.
            if (s.getState().canBeReplaced() && !level.getBlockState(s.getPos()).canBeReplaced()) mark(level, s.getPos(), true);
        }
    }

    // ---- blocks that move ----

    /** The blocks a piston is about to move, and which of them are marked. */
    public record Lift(List<BlockPos> from, boolean[] marked) {}

    /** Before a piston moves {@code blocks}; null where nothing is tracked. */
    public static Lift lift(Level level, List<BlockPos> blocks) {
        if (!tracked(level)) return null;
        boolean[] marked = new boolean[blocks.size()];
        for (int i = 0; i < marked.length; i++) marked[i] = marked(level, blocks.get(i));
        return new Lift(List.copyOf(blocks), marked);
    }

    /** After it: the marks went along, and the head belongs to whoever placed the piston. */
    public static void putDown(Level level, Lift lift, BlockPos piston, Direction facing, boolean extending) {
        Direction way = extending ? facing : facing.getOpposite();
        for (int i = 0; i < lift.marked.length; i++) mark(level, lift.from.get(i).relative(way), lift.marked[i]);
        if (extending) mark(level, piston.relative(facing), marked(level, piston));
    }

    /** A block starts to fall: its mark goes with the entity. */
    public static boolean startsToFall(Level level, BlockPos pos) {
        return marked(level, pos);
    }

    public static void carry(net.minecraft.world.entity.Entity falling) {
        falling.getPersistentData().putBoolean(FALLING, true);
    }

    public static void landed(net.minecraft.world.entity.Entity falling, BlockPos pos) {
        if (falling.getPersistentData().getBoolean(FALLING) && tracked(falling.level())) mark(falling.level(), pos, true);
    }
}
