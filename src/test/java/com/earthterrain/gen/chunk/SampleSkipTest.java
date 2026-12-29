package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** G1.5.5.14: skipping the neighbour checks for columns clearly above the water changes no column, and saves work. */
@Tag("slow")
class SampleSkipTest {
    @Test
    void skipChangesNothing() {
        // 400-block squares around river spots found by SpotFinder (G1.9.12.1), aligned to chunks.
        java.util.List<Object[]> l = new java.util.ArrayList<>();
        for (long seed : new long[] {8675309L, 6686600550379519916L}) {
            for (SpotFinder.Spot p : SpotFinder.atLeast(seed, SpotFinder.RIVER, seed == 8675309L ? 2 : 1, 1)) {
                int x0 = Math.floorDiv(p.x() - 200, 16) * 16, z0 = Math.floorDiv(p.z() - 200, 16) * 16;
                l.add(new Object[] {RiverScan.Source.shared(seed), new int[] {x0, z0, x0 + 400, z0 + 400}});
            }
        }
        Object[][] areas = l.toArray(new Object[0][]);
        long nFast = 0, nSlow = 0;
        for (Object[] a : areas) {
            RiverScan.Source src = (RiverScan.Source) a[0];
            int[] r = (int[]) a[1];
            ColumnSampler fast = new ColumnSampler(src), slow = new ColumnSampler(src);
            slow.skipClearlyDry = false;
            ColumnSampler.Column cf = new ColumnSampler.Column(), cl = new ColumnSampler.Column();
            for (int bz = r[1]; bz < r[3]; bz += 16) {
                for (int bx = r[0]; bx < r[2]; bx += 16) {
                    fast.prepareRivers(bx, bz, bx + 15, bz + 15);
                    slow.prepareRivers(bx, bz, bx + 15, bz + 15);
                    for (int z = bz; z < bz + 16; z++) {
                        for (int x = bx; x < bx + 16; x++) {
                            fast.sample(x, z, cf);
                            slow.sample(x, z, cl);
                            assertEquals(cl.surfaceY, cf.surfaceY, "surface at (" + x + "," + z + ")");
                            assertEquals(cl.waterTop, cf.waterTop, "water at (" + x + "," + z + ")");
                        }
                    }
                }
            }
            nFast += fast.coreSamples;
            nSlow += slow.coreSamples;
        }
        System.err.println("SKIP " + nFast + " columns worked out, " + nSlow + " without the skip");
        // Counted, not timed: the same on every machine and under any load. It saved 7,059 (1%) when this was written.
        assertTrue(nSlow - nFast > 2000, "skip saves too little: " + nFast + " columns worked out, " + nSlow + " without it");
    }
}
