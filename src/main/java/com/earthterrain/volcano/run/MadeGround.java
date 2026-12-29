package com.earthterrain.volcano.run;

import com.earthterrain.gen.chunk.ColumnSampler;
import com.earthterrain.volcano.core.Ground;
import com.earthterrain.volcano.core.PyroFlow;
import com.earthterrain.volcano.core.StreamPlan;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import java.util.function.LongPredicate;

/** The land as it was made, column by column as asked for, without builds. One thread only; never waits for a region. */
public final class MadeGround implements Ground {
    static final int WATER = Integer.MIN_VALUE, NONE = Integer.MIN_VALUE + 1;

    private final ColumnSampler sampler;
    /** Whether the land of a chunk ({@link PyroFlow#key}) is ready; asks for it if not. */
    private final LongPredicate ready;
    private final ColumnSampler.Column column = new ColumnSampler.Column();
    private final Long2IntOpenHashMap known = new Long2IntOpenHashMap();
    private long prepared = Long.MIN_VALUE;
    /** Says which water lava may fill; null: none. */
    private final Beds beds;
    private final Long2IntOpenHashMap depths = new Long2IntOpenHashMap();

    public MadeGround(ColumnSampler sampler, LongPredicate ready) {
        this(sampler, ready, null);
    }

    public MadeGround(ColumnSampler sampler, LongPredicate ready, Beds beds) {
        this.beds = beds;
        this.sampler = sampler;
        this.ready = ready;
        known.defaultReturnValue(NONE);
    }

    /** Y of the ground, {@link #WATER}, or {@link #NONE} if it is not ready. */
    int at(int x, int z) {
        long place = PyroFlow.key(x, z);
        int y = known.get(place);
        if (y != NONE) return y;
        long chunk = PyroFlow.key(x >> 4, z >> 4);
        if (chunk != prepared) {
            if (!ready.test(chunk)) return NONE;
            int x0 = x >> 4 << 4, z0 = z >> 4 << 4;
            sampler.prepareRivers(x0, z0, x0 + 15, z0 + 15);
            prepared = chunk;
        }
        sampler.sample(x, z, column);
        y = column.waterTop > column.surfaceY ? WATER : column.surfaceY;
        if (y == WATER && beds != null) {
            StreamPlan plan = beds.plan(x >> 4, z >> 4);
            if (plan == null) return NONE;
            int c = (z & 15) << 4 | x & 15;
            if (plan.lavaFills(c)) {
                y = plan.top[c];
                depths.put(place, plan.top[c] - plan.bed[c]);
            }
        }
        known.put(place, y);
        return y;
    }

    @Override
    public Kind kind(int x, int z) {
        int y = at(x, z);
        return y == NONE ? Kind.UNKNOWN : y == WATER ? Kind.WATER : Kind.OPEN;
    }

    @Override
    public int height(int x, int z) {
        return at(x, z);
    }

    @Override
    public int water(int x, int z) {
        return depths.get(PyroFlow.key(x, z));
    }

    public int columns() {
        return known.size();
    }
}
