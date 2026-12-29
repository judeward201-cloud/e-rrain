package com.earthterrain.volcano.run;

import com.earthterrain.gen.chunk.ColumnSampler;
import com.earthterrain.gen.core.BiomeGaps;
import com.earthterrain.gen.region.RegionManager;
import com.earthterrain.volcano.core.MudFlow;
import com.earthterrain.volcano.core.PyroFlow;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.Arrays;

/** The ground under a flow as the land was made, one column per cell, chunk by chunk as it is asked for. One thread only; never waits for a region. */
final class FlowLand implements MudFlow.Land {
    private static final float[] UNKNOWN = new float[16];

    static {
        Arrays.fill(UNKNOWN, Float.NaN);
    }

    private final RegionManager rm;
    private final ColumnSampler sampler;
    private final ColumnSampler.Column column = new ColumnSampler.Column();
    private final Long2ObjectOpenHashMap<float[]> chunks = new Long2ObjectOpenHashMap<>();
    /** Cells of water, as bits. */
    private final it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap wet = new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap();
    private long lastKey;
    private float[] last;

    FlowLand(RegionManager rm) {
        this.rm = rm;
        sampler = new ColumnSampler(rm);
    }

    @Override
    public float height(int cellX, int cellZ) {
        long k = PyroFlow.key(cellX >> 2, cellZ >> 2);
        if (last == null || k != lastKey) {
            lastKey = k;
            last = chunks.get(k);
            if (last == null) {
                last = make(cellX >> 2 << 4, cellZ >> 2 << 4);
                if (last == UNKNOWN) {
                    last = null;
                    return Float.NaN;
                }
                chunks.put(k, last);
            }
        }
        return last[(cellZ & 3) * 4 + (cellX & 3)];
    }

    @Override
    public boolean wet(int cellX, int cellZ) {
        return (wet.get(PyroFlow.key(cellX >> 2, cellZ >> 2)) >> (cellZ & 3) * 4 + (cellX & 3) & 1) != 0;
    }

    private float[] make(int x0, int z0) {
        int margin = (BiomeGaps.ASK + 3) * rm.settings.cellSize();
        if (!rm.requestArea(x0, z0, x0 + 15, z0 + 15, margin).isDone()) return UNKNOWN;
        float[] y = new float[16];
        int water = 0;
        sampler.prepareRivers(x0, z0, x0 + 15, z0 + 15);
        for (int k = 0; k < 16; k++) {
            sampler.sample(x0 + k % 4 * 4 + 2, z0 + k / 4 * 4 + 2, column);
            y[k] = Math.max(column.surfaceY, column.waterTop);
            if (column.waterTop > column.surfaceY) water |= 1 << k;
        }
        if (water != 0) wet.put(PyroFlow.key(x0 >> 4, z0 >> 4), water);
        return y;
    }
}
