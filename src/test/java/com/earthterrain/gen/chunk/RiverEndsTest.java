package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayDeque;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Where rivers cross a lake, begin, and reach the sea on seed 8675309 (G1.5.5.23); spots found by {@link SpotFinder} (G1.9.12.1), the user's spots became sea. */
@Tag("slow")
class RiverEndsTest {
    private static final RiverScan.Source SRC = RiverScan.Source.shared(8675309L);

    /** Ground and water top ({@link Integer#MIN_VALUE}: dry) of a block area, x1 and z1 excluded. */
    private record Map(int x0, int z0, int w, int h, int[] surf, int[] top, boolean[] fresh, boolean[] river) {
        static Map of(int x0, int z0, int x1, int z1) {
            int w = x1 - x0, h = z1 - z0;
            Map m = new Map(x0, z0, w, h, new int[w * h], new int[w * h], new boolean[w * h], new boolean[w * h]);
            ColumnSampler cs = new ColumnSampler(SRC);
            ColumnSampler.Column c = new ColumnSampler.Column();
            for (int cz = 0; cz < h; cz += 16) for (int cx = 0; cx < w; cx += 16) {
                cs.prepareRivers(x0 + cx, z0 + cz, x0 + cx + 15, z0 + cz + 15);
                for (int z = cz; z < Math.min(h, cz + 16); z++) for (int x = cx; x < Math.min(w, cx + 16); x++) {
                    cs.sample(x0 + x, z0 + z, c);
                    m.surf[z * w + x] = c.surfaceY;
                    m.top[z * w + x] = c.waterTop > c.surfaceY ? c.waterTop : Integer.MIN_VALUE;
                    m.fresh[z * w + x] = c.river || c.lake;
                    m.river[z * w + x] = c.river;
                }
            }
            return m;
        }

        int at(int x, int z) { return (z - z0) * w + x - x0; }
        int depth(int i) { return top[i] == Integer.MIN_VALUE ? 0 : top[i] - surf[i]; }

        /**
         * River columns 1-2 deep with nothing dry and nothing deeper within 4 blocks: a wide shelf. The sloping
         * edge of a river (2-5 blocks on each side) and a narrow stream are none, however much river the window holds; a
         * plain count of shallow columns failed on those (G1.5.5.27). Lake columns don't count: a
         * shallow lake is no river shelf (136 near (4288,7648) once its river no longer cut through it, G1.5.5.19; G1.9.32).
         */
        int shelf() {
            int n = 0;
            for (int z = 4; z < h - 4; z++) for (int x = 4; x < w - 4; x++) {
                boolean all = river[z * w + x];
                for (int dz = -4; dz <= 4 && all; dz++) for (int dx = -4; dx <= 4 && all; dx++) {
                    int i = (z + dz) * w + x + dx;
                    all = fresh[i] && (depth(i) == 1 || depth(i) == 2);
                }
                if (all) n++;
            }
            return n;
        }
    }

    private static final long SEED = 8675309L;

    /** A lake of one map cell, mostly dry ground, lay across the river: ten blocks of land cut it in two. Now: from each river-into-lake spot ({@link SpotFinder}, G1.9.12.1) the lake is reached through water. */
    @Test
    void riverRunsThroughAOneCellLake() {
        int reached = 0;
        java.util.List<SpotFinder.Spot> spots = SpotFinder.atLeast(SEED, SpotFinder.RIVER_INTO_LAKE, 4, 3);
        for (SpotFinder.Spot p : spots) {
            Map m = Map.of(p.x() - 24, p.z() - 24, p.x() + 24, p.z() + 24);
            ColumnSampler cs = new ColumnSampler(SRC);
            ColumnSampler.Column c = new ColumnSampler.Column();
            cs.prepareRivers(m.x0, m.z0, m.x0 + m.w - 1, m.z0 + m.h - 1);
            int from = m.at(p.x(), p.z());
            boolean[] seen = new boolean[m.w * m.h];
            ArrayDeque<Integer> q = new ArrayDeque<>();
            q.add(from);
            seen[from] = true;
            boolean lake = false;
            while (!q.isEmpty() && !lake) {
                int i = q.poll(), x = i % m.w, z = i / m.w;
                cs.sample(m.x0 + x, m.z0 + z, c);
                if (c.lake && m.depth(i) > 0) { lake = true; break; }
                if (x == 0 || z == 0 || x == m.w - 1 || z == m.h - 1) continue;
                for (int d : new int[]{1, -1, m.w, -m.w}) if (!seen[i + d] && m.depth(i + d) > 0) { seen[i + d] = true; q.add(i + d); }
            }
            if (lake) reached++;
        }
        assertTrue(reached >= spots.size() - 1, "lake reached through water from " + reached + " of " + spots.size() + " river spots");
    }

    /**
     * Plan river cells without water of their own: shelves 1-2 blocks deep beside the real river and by the coast.
     * Before: 3725, 771 and 5487 columns in 80x70, 32x48 and 80x70 areas; ordinary sloping shores leave 206, 75 and 314.
     * Now 80x70 windows around rivers, river mouths and lake inflows (G1.9.12.1), counting wide shelves only ({@link Map#shelf}:
     * 0-19 here; 2150, 246 and 4351 on the three shelves of the defect, with the code before 6f7cf19; 4402 with lakes counted
     * on the silted lake at seed 42 (2192,10416), which is no river, G1.9.27).
     */
    @Test
    void noWideShallowPlanRiverWithoutWater() {
        for (SpotFinder.Kind k : new SpotFinder.Kind[] {SpotFinder.RIVER, SpotFinder.RIVER_MOUTH, SpotFinder.RIVER_INTO_LAKE}) {
            for (SpotFinder.Spot p : SpotFinder.atLeast(SEED, k, 3, 2)) {
                Map m = Map.of(p.x() - 40, p.z() - 35, p.x() + 40, p.z() + 35);
                assertTrue(m.shelf() < 100, "shelf near " + p + " (" + k.name() + "): " + m.shelf());
            }
        }
    }

    /** The bank built up beside a plan river went on over the sea floor, as a ridge round a pit. Windows around river mouths (G1.9.12.1). */
    @Test
    void riverMouthMeetsTheSeaFloorWithoutARidge() {
        int deepAll = 0;
        for (SpotFinder.Spot p : SpotFinder.atLeast(SEED, SpotFinder.RIVER_MOUTH, 3, 2)) {
            Map m = Map.of(p.x() - 42, p.z() - 55, p.x() + 42, p.z() + 55);
            int deep = 0, steep = 0;
            for (int z = 1; z < m.h; z++) for (int x = 1; x < m.w; x++) {
                int i = z * m.w + x;
                if (m.depth(i) == 0) continue;
                if (m.depth(i) > 6) deep++;
                for (int j : new int[]{i - 1, i - m.w}) if (m.depth(j) > 0 && Math.abs(m.surf[i] - m.surf[j]) >= 4) steep++;
            }
            deepAll += deep;
            assertTrue(steep <= 10, steep + " steps of 4 or more under water near " + p);
        }
        assertTrue(deepAll > 500, "river mouths too shallow to judge: " + deepAll + " deep columns");
    }
}
