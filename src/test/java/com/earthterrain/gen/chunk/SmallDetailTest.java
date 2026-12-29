package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** G1.9.7 on real ground: water stays as it was, dry land away from it gets bumps, ledges and rocks. */
class SmallDetailTest {
    @Test
    void landChangesWaterDoesNot() {
        ColumnSampler cs = new ColumnSampler(RiverScan.Source.shared(8675309L));
        int n = 256, x0 = 1300, z0 = 5300; // river and hills (moved with the plate map, G1.9.10)
        DetailMap.Area old = new DetailMap.Area(cs, x0, z0, n, false), neu = new DetailMap.Area(cs, x0, z0, n, true);
        int water = 0, changed = 0, max = 0;
        for (int i = 0; i < n * n; i++) {
            if (old.kind[i] == 1) {
                water++;
                assertEquals(old.ground[i], neu.ground[i], "water level at " + (x0 + i % n) + "," + (z0 + i / n));
                assertEquals(1, neu.kind[i], "water gone or under a rock at " + (x0 + i % n) + "," + (z0 + i / n));
            } else {
                int d = Math.abs(neu.ground[i] - old.ground[i]);
                if (d > 0) changed++;
                max = Math.max(max, d);
                assertTrue(neu.kind[i] != 1, "new water at " + (x0 + i % n) + "," + (z0 + i / n));
            }
        }
        double share = (double) changed / (n * n - water);
        String m = String.format("water %d, land changed %.2f, max %d, boulders %d, outcrops %d", water, share, max, neu.boulders, neu.outcrops);
        System.out.println(m);
        assertTrue(water > 2000, m);
        assertTrue(share > 0.1 && share < 0.7, m);
        assertTrue(max >= 1 && max <= 8, m);
        assertTrue(neu.boulders > 5 && neu.outcrops > 0, m);
    }
}
