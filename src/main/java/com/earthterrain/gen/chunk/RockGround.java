package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.BiomeId;
import com.earthterrain.gen.core.RegionSource;
import com.earthterrain.gen.core.Rocks;
import net.minecraft.world.level.block.state.BlockState;

/** The ground of one chunk and its surroundings as {@link Rocks} and the rocks feature need it. Not thread-safe. */
public final class RockGround implements Rocks.Ground {
    private final ColumnSampler cs;
    private final ColumnSampler.Column c = new ColumnSampler.Column();
    private Surface surface;

    public RockGround(RegionSource rm, int cx, int cz) {
        cs = new ColumnSampler(rm);
        int x = cx * 16, z = cz * 16, m = Rocks.MAX_LOOK;
        cs.prepareRivers(x - m, z - m, x + 15 + m, z + 15 + m);
    }

    /** Null on overhangs and sea caves too: no rock stands on one. */
    @Override
    public BiomeId biome(int x, int z) {
        cs.sample(x, z, c);
        return c.waterTop > c.surfaceY || c.river || c.lake || c.lip != 0 || c.seaCave || c.fallCave ? null : c.biome;
    }

    @Override
    public double slope() {
        return c.slope;
    }

    @Override
    public double temp() {
        return c.temp;
    }

    /** Places on an 8-block lattice are asked again and again: kept. */
    private final java.util.Map<Long, Integer> lattice = new java.util.HashMap<>();
    private final ColumnSampler.Column h = new ColumnSampler.Column();

    @Override
    public int height(int x, int z) {
        boolean keep = (x & 7) == 0 && (z & 7) == 0;
        long key = (long) x << 32 ^ z & 0xFFFFFFFFL;
        Integer known = keep ? lattice.get(key) : null;
        if (known != null) return known;
        cs.sample(x, z, h);
        int y = Math.max(h.seaCave ? h.surfaceY : h.groundY(), h.waterTop);
        if (keep) lattice.put(key, y);
        return y;
    }

    /** Material of a rock standing here: {@link Rocks#material} with the rock type of the ground. */
    public Rocks.Stone material(Rocks.Rock r) {
        cs.sample(r.x(), r.z(), c);
        cs.rocks().column(r.x(), r.z());
        return Rocks.material(r, c.biome, cs.rocks().rock(c.surfaceY));
    }

    /** Ground block height as generated, before caves. */
    public int surfaceY(int x, int z) {
        cs.sample(x, z, c);
        return c.surfaceY;
    }

    /** The rock layer the ground has at a block, the same as in the cliffs around it. */
    public BlockState rock(int x, int y, int z) {
        if (surface == null) surface = new Surface(cs.rm.noise());
        cs.sample(x, z, c);
        surface.begin(x, z, c);
        return surface.strata(y);
    }
}
