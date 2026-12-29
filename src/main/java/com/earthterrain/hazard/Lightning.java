package com.earthterrain.hazard;

import com.earthterrain.hazard.core.Exposed;
import com.earthterrain.hazard.core.Hazard;
import com.earthterrain.hazard.core.StormPower;
import com.earthterrain.hazard.core.Strikes;
import com.earthterrain.weather.GameWeather;
import com.earthterrain.weather.core.SurfaceWeather;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Lightning in our overworld (G2.5.1). It is the game's own strike with another chance and another place, never a second one: LightningMixin asks here
 * instead of rolling 1 in 100,000 per chunk and tick, and moves the place to a high one nearby before the game looks for rods and creatures there.
 */
public final class Lightning {
    private Lightning() {}

    /** Blocks around the game's random place in which the high places are looked for. */
    private static final int REACH = 32, SIDE = 2 * REACH + 1, TRIES = 8;

    private static final Strikes STRIKES = new Strikes();
    /** Set by /tc hazard lightning: the next strike is in this chunk. */
    private static ChunkPos forced;

    /** Whether our rules decide here; else the game's own chance and place. */
    public static boolean ours(ServerLevel level) {
        return GameWeather.ours(level);
    }

    /** The bound to roll for with {@link #accept} after it; the game's is 100,000. */
    public static int bound(int vanilla) {
        return Math.max(1, (int) (vanilla / Strikes.MOST));
    }

    /** Whether the chunk's roll counts, by how strong the storm over it is. Asked for every chunk while it thunders, so the roll comes first. */
    public static boolean strikes(ServerLevel level, LevelChunk chunk, int roll, RandomSource random) {
        ChunkPos c = chunk.getPos();
        boolean now = forced != null && forced.equals(c);
        if (now) forced = null;
        if (!now && roll != 0 || !HazardConfig.on(Hazard.LIGHTNING)) return false;
        int x = c.getMiddleBlockX(), z = c.getMiddleBlockZ();
        SurfaceWeather.Storm s = GameWeather.stormAt(level, x, z);
        if (s == null || !SurfaceWeather.thunders(s.instability(), s.precip())) return false;
        if (!now && random.nextDouble() >= Strikes.rate(StormPower.lightning(s.instability(), s.precip())) / Strikes.MOST) return false;
        return STRIKES.allow(x, z, level.getGameTime());
    }

    /** A high, lone place near {@code at} on which it rains; {@code at} if none is found. */
    public static BlockPos place(ServerLevel level, BlockPos at) {
        int[] top = new int[SIDE * SIDE];
        int x0 = at.getX() - REACH, z0 = at.getZ() - REACH;
        for (int cz = z0 >> 4; cz <= z0 + SIDE - 1 >> 4; cz++) for (int cx = x0 >> 4; cx <= x0 + SIDE - 1 >> 4; cx++) {
            LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
            for (int z = Math.max(z0, cz << 4); z <= Math.min(z0 + SIDE - 1, (cz << 4) + 15); z++)
                for (int x = Math.max(x0, cx << 4); x <= Math.min(x0 + SIDE - 1, (cx << 4) + 15); x++)
                    top[(z - z0) * SIDE + x - x0] = chunk == null ? Exposed.UNKNOWN : chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, x & 15, z & 15) + 1;
        }
        for (int i = 0; i < TRIES; i++) {
            int k = Exposed.pick(top, level.random::nextDouble);
            if (k < 0) break;
            BlockPos p = new BlockPos(x0 + k % SIDE, top[k], z0 + k / SIDE);
            if (level.isRainingAt(p)) return p; // not where it snows: the game would drop the strike
        }
        return at;
    }

    /** Test tool: strikes in this chunk within a tick, if a thunderstorm with rain stands over it. */
    static boolean force(ServerLevel level, BlockPos pos) {
        if (!HazardConfig.on(Hazard.LIGHTNING) || !GameWeather.thunderAt(level, pos, false)) return false;
        forced = new ChunkPos(pos);
        STRIKES.clear();
        return true;
    }

    static long count() {
        return STRIKES.count();
    }

    static void clear() {
        forced = null;
        STRIKES.clear();
    }
}
