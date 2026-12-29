package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.earthterrain.gen.core.GenSettings;
import com.earthterrain.gen.core.RegionMaps;
import com.earthterrain.gen.core.RegionSource;
import com.earthterrain.gen.core.RiverNetwork;
import com.earthterrain.gen.core.WorldNoise;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Two rules for lakes in {@link ColumnSampler} that no known place in a real world needs any more, but another seed may
 * (G1.5.5.35): {@code addOutletBeyond} (G1.5.5.29) and {@code highBank} (G1.5.5.28). On small worlds made by hand.
 */
class LakeRulesTest {
    private static final int CELL = 32, KP = RiverNetwork.PIECES + 1;
    private static final WorldNoise NOISE = new WorldNoise(42, GenSettings.DEFAULT);

    /** Ground, lakes, drainage and rivers of a made world, by global cell. */
    private abstract static class Made implements RegionSource {
        private final Map<Long, RegionMaps> regions = new HashMap<>();

        abstract float ground(int i, int j);
        /** Lake surface, or NaN. */
        abstract float lake(int i, int j);
        /** The step along z (0: along x) by which a cell drains in the map of region row rz. */
        abstract int downZ(int rz, int i, int j);
        abstract boolean river(int rz, int i, int j);
        void finish(RegionMaps m, RiverNetwork net) {}

        @Override public long seed() { return NOISE.seed; }
        @Override public GenSettings settings() { return GenSettings.DEFAULT; }
        @Override public WorldNoise noise() { return NOISE; }

        @Override public RegionMaps region(int rx, int rz) {
            return regions.computeIfAbsent((long) rx << 32 ^ rz & 0xFFFFFFFFL, k -> {
                GenSettings s = settings();
                RegionMaps m = new RegionMaps(rx, rz, s.cellsPerRegion(), s.marginCells(), s.cellSize());
                assertEquals(CELL, m.cellSize);
                Arrays.fill(m.temp, 0.5f);
                Arrays.fill(m.rain, 0.4f);
                Arrays.fill(m.flow, 40);
                for (int c = 0; c < m.height.length; c++) {
                    int i = m.globalI(c), j = m.globalJ(c), li = c % m.n, lj = c / m.n, dz = downZ(rz, i, j);
                    m.height[c] = m.preHeight[c] = ground(i, j);
                    m.lakeSurface[c] = lake(i, j);
                    boolean edge = li == 0 || lj == 0 || li == m.n - 1 || lj == m.n - 1;
                    m.receiver[c] = edge ? -1 : dz != 0 ? c + dz * m.n : c + 1;
                    m.river[c] = (byte) (!edge && river(rz, i, j) ? 1 : 0);
                }
                m.sharedLakes = m.lakeSurface;
                m.rivers = RiverNetwork.build(m, NOISE, (x, z) -> ground(Math.floorDiv((int) Math.floor(x), CELL), Math.floorDiv((int) Math.floor(z), CELL)), null);
                finish(m, m.rivers);
                return m;
            });
        }
    }

    private static ColumnSampler sampler(RegionSource w, int x0, int z0, int x1, int z1) {
        ColumnSampler cs = new ColumnSampler(w);
        cs.smallRelief = false;
        cs.prepareRivers(x0, z0, x1, z1);
        return cs;
    }

    /**
     * A lake that ends at a region border (z 8192). The region with the lake drains it north, away from the border; only the region
     * beyond has the river that leaves it south, three cells back in the lake.
     */
    private static Made borderLake(boolean outletBeyond) {
        return new Made() {
            @Override float ground(int i, int j) {
                if (j < 253) return Math.abs(i - 100) <= 5 && j >= 240 ? 40 : 54;
                float bed = j < 256 ? 50.45f : 50.2f - 0.5f * (j - 256); // flush with the lake: no water of its own
                return i == 100 ? bed : bed + 4;
            }
            @Override float lake(int i, int j) { return Math.abs(i - 100) <= 5 && j >= 240 && j < 253 || i == 100 && j >= 253 && j < 256 ? 50.5f : Float.NaN; }
            @Override int downZ(int rz, int i, int j) { return rz == 0 ? -1 : 1; }
            @Override boolean river(int rz, int i, int j) { return outletBeyond && rz == 1 && i == 100 && j >= 253; }
        };
    }

    /** Rows of blocks along z in the outlet's last three cells before the border that have river water. */
    private static int outletRows(Made w) {
        int x0 = 100 * CELL - 24, x1 = 101 * CELL + 24, z0 = 253 * CELL, z1 = 256 * CELL, rows = 0;
        ColumnSampler cs = sampler(w, x0, z0, x1, z1);
        ColumnSampler.Column c = new ColumnSampler.Column();
        for (int z = z0; z < z1; z++) {
            boolean wet = false;
            for (int x = x0; x <= x1 && !wet; x++) {
                cs.sample(x, z, c);
                wet = c.river && c.waterTop > c.surfaceY;
            }
            if (wet) rows++;
        }
        return rows;
    }

    @Test
    void outletOnlyTheRegionBeyondKnowsBeginsAtTheLake() {
        assertEquals(0, outletRows(borderLake(false)), "the lake's own region has no river there");
        assertTrue(outletRows(borderLake(true)) >= 80, "the river begins at the border, not at the lake: rows with water " + outletRows(borderLake(true)) + " of 96");
    }

    /** A plan river along x, 24 blocks above a lake on low ground beside it: its built-up bank is still 6 above the water where the lake begins. */
    private static final Made HIGH_RIVER = new Made() {
        @Override float ground(int i, int j) { return j < 128 ? 78 : 44; }
        @Override float lake(int i, int j) { return j > 128 && j < 140 ? 50.5f : Float.NaN; }
        @Override int downZ(int rz, int i, int j) { return 0; }
        @Override boolean river(int rz, int i, int j) { return j == 128 && i > 60 && i < 160; }
        @Override void finish(RegionMaps m, RiverNetwork net) {
            Arrays.fill(net.plan, true);
            Arrays.fill(net.level, 74.5);
            Arrays.fill(net.drop, 0);
            Arrays.fill(net.drawWidth, 6);
        }
    };

    @Test
    void bankOfAHigherPlanRiverRunsDownIntoTheLake() {
        int x0 = 100 * CELL, x1 = x0 + 3 * CELL, z0 = 128 * CELL, z1 = 132 * CELL;
        ColumnSampler cs = sampler(HIGH_RIVER, x0, z0, x1, z1);
        ColumnSampler.Column c = new ColumnSampler.Column();
        int river = 0, lake = 0;
        for (int x = x0; x < x1; x++) {
            int last = Integer.MIN_VALUE;
            for (int z = z0; z < z1; z++) {
                cs.sample(x, z, c);
                boolean wet = c.waterTop > c.surfaceY;
                int top = wet ? c.waterTop : c.surfaceY;
                if (wet && c.river) river++;
                if (wet && c.lake) lake++;
                // Beside the river, down to the lake: a slope, not a wall.
                if (last != Integer.MIN_VALUE) assertTrue(last - top <= 3, "wall of " + (last - top) + " at " + x + "," + z);
                last = top;
            }
        }
        assertTrue(river > 500 && lake > 3000, "river " + river + ", lake " + lake);
    }
}
