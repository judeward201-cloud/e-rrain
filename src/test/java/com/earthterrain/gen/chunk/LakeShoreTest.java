package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** G1.5.5.18 round lake shores, G1.5.5.12 a river runs on into a lake (user seed -3294494826543464997). */
@Tag("slow")
class LakeShoreTest {
    private static final long SEED = -3294494826543464997L;

    /** Lakes found by {@link SpotFinder} (G1.9.12.1; the lake near (100, 1250) moved with every terrain change) used to have straight shores along cell lines: their edges were a ruler. */
    @Test
    void lakeShoreNotStraight() {
        ColumnSampler cs = new ColumnSampler(RiverScan.Source.shared(SEED));
        ColumnSampler.Column c = new ColumnSampler.Column();
        int judged = 0;
        for (SpotFinder.Spot p : SpotFinder.atLeast(SEED, SpotFinder.LAKE_SHORE, 6, 3)) {
            int x0 = p.x() - 100, z0 = p.z() - 50;
            cs.prepareRivers(x0, z0, x0 + 199, z0 + 99);
            // Easternmost and westernmost lake column on each row: a straight shore gives one x value.
            java.util.Set<Integer> east = new java.util.HashSet<>(), west = new java.util.HashSet<>();
            int rows = 0;
            for (int z = z0; z < z0 + 100; z += 4) {
                int first = Integer.MIN_VALUE, last = Integer.MIN_VALUE;
                for (int x = x0; x < x0 + 200; x++) {
                    cs.sample(x, z, c);
                    if (c.lake && c.waterTop > c.surfaceY) { if (first == Integer.MIN_VALUE) first = x; last = x; }
                }
                if (last != Integer.MIN_VALUE) { rows++; if (last < x0 + 199) east.add(last); if (first > x0) west.add(first); } // the window edge is no shore
            }
            if (rows < 10) continue; // too little of the lake in the window to judge
            judged++;
            assertTrue(east.size() >= 5 || west.size() >= 5, "shore x values near " + p + ": east " + east + ", west " + west);
        }
        assertTrue(judged >= 2, "only " + judged + " lakes big enough to judge");
    }

    /** Small bumps (G1.9.7) used to move the edge of lakes: up to 1,300 columns of 320x320 turned from land to water or back (G1.9.17). */
    @Test
    void bumpsLeaveLakeEdgesAlone() {
        long seed = 8675309L;
        java.util.List<SpotFinder.Spot> spots = new java.util.ArrayList<>(SpotFinder.atLeast(seed, SpotFinder.LAKE_SHORE, 5, 3));
        spots.add(new SpotFinder.Spot(3380, 5400)); // the lake it was found at
        ColumnSampler with = new ColumnSampler(RiverScan.Source.shared(seed)), without = new ColumnSampler(RiverScan.Source.shared(seed));
        without.smallRelief = false;
        ColumnSampler.Column a = new ColumnSampler.Column(), b = new ColumnSampler.Column();
        int lake = 0, moved = 0, bumps = 0;
        String at = "";
        for (SpotFinder.Spot p : spots) {
            for (int z0 = p.z() - 80; z0 < p.z() + 80; z0 += 16) for (int x0 = p.x() - 80; x0 < p.x() + 80; x0 += 16) {
                with.prepareRivers(x0, z0, x0 + 15, z0 + 15);
                without.prepareRivers(x0, z0, x0 + 15, z0 + 15);
                for (int z = z0; z < z0 + 16; z++) for (int x = x0; x < x0 + 16; x++) {
                    with.sample(x, z, a);
                    without.sample(x, z, b);
                    if (a.pond || b.pond) continue; // pools of a swamp follow its bumps
                    boolean wa = a.waterTop > a.surfaceY, wb = b.waterTop > b.surfaceY;
                    if (wa && a.lake) lake++;
                    if (wa != wb) { moved++; at = x + "," + z; }
                    else if (!wa && a.surfaceY != b.surfaceY) bumps++;
                }
            }
        }
        String m = "lake " + lake + ", bumps " + bumps + ", turned " + moved + ", last at " + at;
        System.out.println(m);
        assertTrue(lake > 5000 && bumps > 500, m);
        assertTrue(moved <= 20, m);
    }

    /** Rivers running into lakes (found by {@link SpotFinder}) used to stop at a dry strip one block under the lake's top. */
    @Test
    void riverReachesLake() {
        ColumnSampler cs = new ColumnSampler(RiverScan.Source.shared(8675309L));
        ColumnSampler.Column c = new ColumnSampler.Column();
        java.util.List<SpotFinder.Spot> spots = SpotFinder.atLeast(8675309L, SpotFinder.RIVER_INTO_LAKE, 6, 3);
        java.util.List<String> gaps = new java.util.ArrayList<>();
        for (SpotFinder.Spot p : spots) {
            cs.prepareRivers(p.x() - 16, p.z() - 16, p.x() + 16, p.z() + 16);
            // Along each direction where lake water lies within 6 blocks: every column between is wet.
            for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                for (int k = 1; k <= 6; k++) {
                    cs.sample(p.x() + k * d[0], p.z() + k * d[1], c);
                    if (c.waterTop <= c.surfaceY) {
                        // dry: a gap only if lake water lies further on
                        for (int k2 = k + 1; k2 <= 6; k2++) {
                            cs.sample(p.x() + k2 * d[0], p.z() + k2 * d[1], c);
                            if (c.lake && c.waterTop > c.surfaceY) { gaps.add(p + " dir " + d[0] + "," + d[1]); break; }
                        }
                        break;
                    }
                    if (c.lake) break;
                }
            }
        }
        assertTrue(gaps.size() <= 1, "dry strip between river and lake at " + gaps + " of " + spots.size() + " spots");
    }

}
