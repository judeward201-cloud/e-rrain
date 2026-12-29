package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** G1.7.4: low dry ground at the sea's edge is marked for a thin beach; ground far from the sea is not. */
class BeachTest {
    @Test
    void lowCoastIsMarkedForBeach() {
        ColumnSampler cs = new ColumnSampler(RiverScan.Source.shared(8675309L));
        ColumnSampler.Column c = new ColumnSampler.Column(), o = new ColumnSampler.Column();
        int x0 = 2950, z0 = -650, w = 500, h = 400;
        int[] top = new int[w * h]; boolean[] sea = new boolean[w * h], mark = new boolean[w * h];
        for (int z = 0; z < h; z++) {
            for (int x = 0; x < w; x++) {
                if ((x & 15) == 0) cs.prepareRivers(x0 + x, z0 + z, x0 + x + 15, z0 + z);
                cs.sample(x0 + x, z0 + z, c);
                int i = z * w + x;
                top[i] = c.surfaceY;
                sea[i] = c.waterTop == ColumnSampler.SEA_TOP && !c.river && !c.lake && c.surfaceY < ColumnSampler.SEA_TOP;
                mark[i] = c.nearSea;
            }
        }
        int edge = 0, edgeMarked = 0, far = 0;
        for (int z = 5; z < h - 5; z++) {
            for (int x = 5; x < w - 5; x++) {
                int i = z * w + x;
                if (sea[i] || top[i] > ColumnSampler.SEA_TOP + 1) { if (mark[i] && sea[i]) far++; continue; }
                boolean bySea = sea[i - 1] || sea[i + 1] || sea[i - w] || sea[i + w];
                if (bySea) { edge++; if (mark[i]) edgeMarked++; }
                boolean anyNear = false;
                for (int d = -5; d <= 5 && !anyNear; d++) anyNear = sea[i + d] || sea[i + d * w];
                if (mark[i] && !anyNear) far++;
            }
        }
        assertTrue(edge > 200, "too few coast columns: " + edge);
        assertTrue(edgeMarked >= edge * 0.95, edgeMarked + " of " + edge + " low coast columns marked");
        assertTrue(far == 0, far + " marked columns with no sea within 5 blocks");
    }
}
