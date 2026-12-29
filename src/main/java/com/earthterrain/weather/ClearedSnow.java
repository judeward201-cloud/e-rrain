package com.earthterrain.weather;

import com.earthterrain.EarthTerrain;
import com.earthterrain.gen.chunk.TerrainChunkGenerator;
import com.earthterrain.weather.core.ClearedColumns;
import com.earthterrain.weather.core.SurfaceWeather;
import com.mojang.serialization.Codec;
import java.util.function.IntToDoubleFunction;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/**
 * Notices snow layers that go away by anything but our own melting (a shovel, the block under them broken, a block put in
 * their place, a torch, an explosion) and keeps {@link ClearedColumns} with the chunk, so the snow stays gone until new
 * snow falls (G2.2.2.11).
 */
public final class ClearedSnow {
    private ClearedSnow() {}

    private static final DeferredRegister<AttachmentType<?>> TYPES =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, EarthTerrain.MODID);
    private static final Supplier<AttachmentType<ClearedColumns>> TYPE = TYPES.register("cleared_snow",
            () -> AttachmentType.builder(() -> new ClearedColumns())
                    .serialize(Codec.INT_STREAM.xmap(ClearedColumns::new, ClearedColumns::packed)).build());

    /** The last jump in time whose snow a chunk has caught up with (G2.2.2.10); saved, so a reload doesn't lay it again. */
    private static final Supplier<AttachmentType<Long>> CAUGHT_UP = TYPES.register("snow_skip",
            () -> AttachmentType.builder(() -> 0L).serialize(Codec.LONG).build());

    static boolean caughtUp(LevelChunk chunk, long skip) {
        Long c = chunk.getExistingDataOrNull(CAUGHT_UP.get());
        return c != null && c == skip;
    }

    static void setCaughtUp(LevelChunk chunk, long skip) {
        chunk.setData(CAUGHT_UP.get(), skip);
        chunk.setUnsaved(true);
    }

    /** True while {@link SeasonalSurface} itself changes snow (server thread). */
    private static boolean ours;

    public static void register(IEventBus modBus) {
        TYPES.register(modBus);
    }

    /** Sets a block as the weather's own work: snow it takes away counts as melted, not as cleared. */
    static void setByWeather(ServerLevel level, BlockPos pos, BlockState state) {
        ours = true;
        try {
            level.setBlock(pos, state, 2);
        } finally {
            ours = false;
        }
    }

    /** Whether the weather lays and melts snow in this chunk, and this is the server thread. */
    static boolean watched(LevelChunk chunk) {
        return chunk.getLevel() instanceof ServerLevel level && level.getServer().isSameThread() && level.dimension() == Level.OVERWORLD
                && level.getChunkSource().getGenerator() instanceof TerrainChunkGenerator && WeatherConfig.seasonalSnow();
    }

    /** A block of a loaded chunk changed (from the chunk itself, so nothing is missed). */
    public static void blockChanged(LevelChunk chunk, BlockPos pos, BlockState old, BlockState now) {
        if (!old.is(Blocks.SNOW)) return;
        int left = now.is(Blocks.SNOW) ? now.getValue(SnowLayerBlock.LAYERS) : 0;
        if (left >= old.getValue(SnowLayerBlock.LAYERS)) return;
        if (ours || !watched(chunk)) return;
        if (left == 0) BuriedPlants.snowTaken(chunk, pos);
        WeatherManager m = WeatherManager.get();
        SurfaceWeather.Snapshots weather = m == null ? null : m.snapshot();
        SurfaceWeather.Column w = weather == null ? null : weather.at(pos.getX() + 0.5, 0, pos.getZ() + 0.5);
        chunk.getData(TYPE.get()).clear((pos.getZ() & 15) << 4 | pos.getX() & 15, left, w == null ? Double.NaN : w.snowCm());
        chunk.setUnsaved(true);
    }

    /** The chunk's cleared columns brought up to date with the snowpack (cm per column), or null if there are none. */
    static ClearedColumns of(LevelChunk chunk, IntToDoubleFunction packCm) {
        ClearedColumns c = chunk.getExistingDataOrNull(TYPE.get());
        if (c == null) return null;
        if (c.settle(packCm)) chunk.setUnsaved(true);
        if (!c.isEmpty()) return c;
        chunk.removeData(TYPE.get());
        return null;
    }
}
