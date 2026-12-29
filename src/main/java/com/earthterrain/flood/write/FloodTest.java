package com.earthterrain.flood.write;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/** A round pool that rises and sinks a block in five seconds, to look at the block writer without a simulation ({@code /tc flood}). */
public final class FloodTest implements FloodWater {
    private static final int RADIUS = 24;
    private static final double PER_TICK = 0.01;

    private final ServerLevel level;
    private final BlockPos middle;
    private final double depth;
    private final long start;
    private long sinksFrom = Long.MAX_VALUE;

    private FloodTest(ServerLevel level, BlockPos middle, double depth) {
        this.level = level;
        this.middle = middle;
        this.depth = depth;
        start = level.getGameTime();
    }

    /** False if a real flood runs in this dimension: the pool would push it aside. */
    public static boolean rise(ServerLevel level, BlockPos middle, double depth) {
        FloodWater now = FloodWriting.shown(level);
        if (now != null && !now.over() && !(now instanceof FloodTest)) return false;
        FloodWriting.show(level, new FloodTest(level, middle, depth));
        return true;
    }

    /** Lets the pool sink. False if there is none. */
    public static boolean sink(ServerLevel level) {
        if (!(FloodWriting.shown(level) instanceof FloodTest t)) return false;
        t.sinksFrom = Math.min(t.sinksFrom, level.getGameTime());
        return true;
    }

    @Override
    public boolean over() {
        return level.getGameTime() > sinksFrom && surface() <= middle.getY();
    }

    private double surface() {
        long now = level.getGameTime();
        double top = Math.min(depth, (Math.min(now, sinksFrom) - start) * PER_TICK);
        return middle.getY() + top - Math.max(0, now - sinksFrom) * PER_TICK;
    }

    @Override
    public double depth(int x, int z) {
        return reaches(x >> 4, z >> 4) && middle.distSqr(new BlockPos(x, middle.getY(), z)) <= RADIUS * RADIUS ? surface() - middle.getY() : 0;
    }

    @Override
    public double ground(int x, int z) {
        return middle.getY();
    }

    @Override
    public boolean reaches(int chunkX, int chunkZ) {
        return depth > 0 && Math.abs((chunkX << 4) + 8 - middle.getX()) <= RADIUS + 8 && Math.abs((chunkZ << 4) + 8 - middle.getZ()) <= RADIUS + 8;
    }
}
