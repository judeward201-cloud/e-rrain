package com.earthterrain.volcano.run;

import com.earthterrain.gen.chunk.ColumnSampler;
import com.earthterrain.gen.chunk.LostGround;
import com.earthterrain.gen.core.LostTop;
import com.earthterrain.placed.PlayerBlocks;
import com.earthterrain.placed.core.PlacedBlocks;
import com.earthterrain.volcano.core.Buried;
import com.earthterrain.weather.WeatherConfig;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

/** Brings one loaded chunk to the shape of a {@link LostTop}, column by column (G4.1.1.12). Its neighbours must be loaded. Server thread. */
final class TopBlocks {
    private static final int QUIET = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;
    /** With builds spared: blocks round one that stay as they are, and how steeply the ground falls away beyond. */
    private static final int KEEPS = 5, STEEP = 8;
    /** How far the crowns of trees that are gone may have reached. */
    private static final int CROWN = 4;
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();

    private final ServerLevel level;
    private final LevelChunk chunk;
    private final LostTop top;
    private final long seed;
    private final LavaBlocks lava;
    /** Streams of the chunk that hot rock fills, or null. */
    private final Buried buried;
    private final boolean destroys = WeatherConfig.destroyBuilds();
    /** Builds in and round the chunk: x, z and highest block of each column; empty when they go too. */
    private final List<int[]> builds = new ArrayList<>();
    private final BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
    private int changed;

    TopBlocks(ServerLevel level, LevelChunk chunk, LostTop top, long seed) {
        this.level = level;
        this.chunk = chunk;
        this.top = top;
        this.seed = seed;
        lava = new LavaBlocks(level, null);
        buried = Buryings.of(chunk);
        if (destroys) return;
        for (int j = -1; j <= 1; j++) for (int i = -1; i <= 1; i++) {
            LevelChunk c = level.getChunkSource().getChunkNow(chunk.getPos().x + i, chunk.getPos().z + j);
            if (c != null) builds(c, top, builds);
        }
    }

    /** Adds the columns of a chunk in which players' blocks stand on or over ground that would change. */
    static void builds(LevelChunk c, LostTop top, List<int[]> out) {
        PlacedBlocks p = PlayerBlocks.of(c);
        if (p == null || p.count() == 0) return;
        for (int k = 0; k < 256; k++) {
            int x = c.getPos().getMinBlockX() + (k & 15), z = c.getPos().getMinBlockZ() + (k >> 4), cap = top.cap(x, z), y = c.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
            if (cap == LostTop.NONE && top.hummock(x, z) == 0) continue;
            for (int lo = cap == LostTop.NONE ? y - 8 : cap - LostGround.DEEP; y > lo; y--) if (p.has(x, y, z)) {
                out.add(new int[]{x, z, y});
                break;
            }
        }
    }

    /** Changes a column ({@code c}: z * 16 + x). Doing it again changes nothing more, but for the rubble of a column that is not cut. Returns the blocks changed. */
    int column(int c) {
        changed = 0;
        int x = chunk.getPos().getMinBlockX() + (c & 15), z = chunk.getPos().getMinBlockZ() + (c >> 4), cap = cap(x, z);
        int high = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z), low = level.getMinBuildHeight() + 1, ground = high;
        while (ground > low && over(state(x, ground, z))) ground--;
        if (ground > cap) {
            cut(x, z, high, cap, low);
            ground = cap;
        } else {
            if (crownsGone(x, z, ground)) for (int y = high; y > ground; y--) {
                BlockState s = state(x, y, z);
                if ((s.is(BlockTags.LEAVES) || s.is(BlockTags.LOGS)) && natural(x, y, z, s)) set(x, y, z, AIR);
            }
            // A buried stream stays the stream's: new land has no rubble on water either, and it comes back.
            if (buried == null || !buried.has(c)) pile(x, z, ground);
        }
        // Water that would stand open in the new wall.
        int beside = Math.min(Math.min(cap(x + 1, z), cap(x - 1, z)), Math.min(cap(x, z + 1), cap(x, z - 1)));
        if (buried != null) buried.lost(c, cap, beside);
        for (int y = ground; y > beside && y > low; y--) if (!state(x, y, z).getFluidState().isEmpty() && natural(x, y, z, state(x, y, z))) set(x, y, z, Blocks.TUFF.defaultBlockState());
        return changed;
    }

    private void cut(int x, int z, int high, int cap, int low) {
        int y = high;
        for (; y > cap; y--) {
            BlockState s = state(x, y, z);
            if (s.isAir()) continue;
            if (!natural(x, y, z, s)) return; // what stands on it needs it
            set(x, y, z, AIR);
        }
        // A lake goes as a whole.
        for (; y > low && (state(x, y, z).isAir() || !state(x, y, z).getFluidState().isEmpty()) && y > cap - 80; y--) if (!state(x, y, z).isAir()) set(x, y, z, AIR);
        if (top.wall(x, z)) return;
        for (int d = 0; d < LostGround.DEEP; d++) {
            BlockState s = state(x, y - d, z);
            if (s.isAir() || !s.getFluidState().isEmpty() || !natural(x, y - d, z, s)) return;
            set(x, y - d, z, LostGround.rubble(seed, x, y - d, z));
        }
    }

    private void pile(int x, int z, int ground) {
        int up = top.hummock(x, z);
        if (up == 0 || ground <= ColumnSampler.SEA_TOP) return;
        for (int[] b : builds) if (Math.hypot(b[0] - x, b[1] - z) <= KEEPS) return;
        BlockState on = state(x, ground, z);
        if (!on.getFluidState().isEmpty() || !LavaBlocks.land(on) || !natural(x, ground, z, on)) return;
        for (int y = ground + 1; y <= ground + up; y++) {
            BlockState s = state(x, y, z);
            if (!s.isAir() && !over(s) || !s.isAir() && !natural(x, y, z, s)) return;
            if (!s.is(BlockTags.LOGS)) set(x, y, z, LostGround.rubble(seed, x, y, z));
        }
        for (ServerPlayer p : level.players()) if (p.getBlockX() == x && p.getBlockZ() == z && p.getY() > ground && p.getY() < ground + up + 1) p.teleportTo(p.getX(), ground + up + 1, p.getZ());
    }

    /** {@link LostTop#cap}, but with builds spared the ground stays up under them. */
    private int cap(int x, int z) {
        int cap = top.cap(x, z);
        if (cap == LostTop.NONE) return cap;
        for (int[] b : builds) cap = Math.max(cap, b[2] - (int) (STEEP * Math.max(0, Math.hypot(b[0] - x, b[1] - z) - KEEPS)));
        return cap;
    }

    private boolean crownsGone(int x, int z, int ground) {
        return Math.min(Math.min(cap(x + CROWN, z), cap(x - CROWN, z)), Math.min(cap(x, z + CROWN), cap(x, z - CROWN))) < ground;
    }

    /** What stands on the ground, not the ground itself. */
    private static boolean over(BlockState s) {
        return s.isAir() || s.is(BlockTags.LEAVES) || s.is(BlockTags.LOGS) || s.getBlock() instanceof BushBlock || s.is(Blocks.SNOW) || s.is(AshBlock.BLOCK) || s.is(Blocks.FIRE);
    }

    private boolean natural(int x, int y, int z, BlockState s) {
        return destroys || !lava.spared(at.set(x, y, z), s);
    }

    private BlockState state(int x, int y, int z) {
        return chunk.getBlockState(at.set(x, y, z));
    }

    private void set(int x, int y, int z, BlockState s) {
        level.setBlock(new BlockPos(x, y, z), s, QUIET);
        changed++;
    }
}
