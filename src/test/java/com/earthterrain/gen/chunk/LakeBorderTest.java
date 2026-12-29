package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.earthterrain.gen.core.RegionMaps;
import org.junit.jupiter.api.Test;

/** A lake lying across a region border has one level (G1.5.5.27). Before: 416 and 409, a 7-block wall of water at (4002,8197). */
class LakeBorderTest {
    @Test
    void lakeKeepsItsLevelAcrossARegionBorder() {
        ColumnSampler cs = new ColumnSampler(RiverScan.Source.shared(8675309L));
        RegionMaps a = cs.region(0, 0), b = cs.region(0, 1);
        float[] la = cs.lakes(a), lb = cs.lakes(b);
        int pairs = 0;
        for (int gi = 0; gi < a.inner; gi++) {
            int p = a.index(gi, a.inner - 1), q = b.index(gi, a.inner);
            if (!a.isLake(p) || !b.isLake(q)) continue;
            pairs++;
            assertEquals(la[p], lb[q], 0.001, "lake levels at the border, cell " + gi);
        }
        assertTrue(pairs >= 3, "no lake on this border any more: move the test (" + pairs + " cells)");
    }
}
