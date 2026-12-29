package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.earthterrain.gen.core.RegionMaps;
import com.earthterrain.gen.core.RiverNetwork;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Rivers end at sea level (G1.9.25), and the bank between two bends of a steep plan river has no holes (G1.9.28). */
@Tag("slow")
class RiverStepsTest {
    /** Where waves had cut the coast back, the last level came from the cliff top: a river stood 4-5 blocks over the sea at (7061,9100). */
    @Test
    void everyRiverReachesTheSeaAtSeaLevel() {
        RiverScan.Source src = RiverScan.Source.shared(8675309L);
        ColumnSampler cs = new ColumnSampler(src);
        RegionMaps r = src.region(0, 1);
        RiverNetwork net = cs.network(r);
        int kp = RiverNetwork.PIECES + 1, mouths = 0, high = 0;
        for (int e = 0; e < net.edges(); e++) {
            if (net.plan[e] || r.height[r.receiver[net.cellOfEdge[e]]] > 0) continue;
            mouths++;
            if (net.level[e * kp + kp - 1] > 0) high++;
        }
        assertTrue(mouths >= 5, "mouths " + mouths);
        assertEquals(0, high, "of " + mouths + " river mouths end above the sea");
    }

    /** Loose water columns 3 or more blocks deep in the bank: the bank jumped from one river piece to the next. */
    @Test
    void noHolesInTheBankBetweenTwoBends() {
        ColumnSampler cs = new ColumnSampler(RiverScan.Source.shared(42L));
        cs.smallRelief = false;
        ColumnSampler.Column c = new ColumnSampler.Column();
        int x0 = 53560, z0 = 42815, w = 64, h = 56, holes = 0, water = 0;
        int[] surf = new int[w * h];
        boolean[] wet = new boolean[w * h];
        cs.prepareRivers(x0, z0, x0 + w - 1, z0 + h - 1);
        for (int i = 0; i < w * h; i++) {
            cs.sample(x0 + i % w, z0 + i / w, c);
            wet[i] = c.waterTop > c.surfaceY;
            surf[i] = wet[i] ? c.waterTop : c.surfaceY;
            if (wet[i]) water++;
        }
        StringBuilder at = new StringBuilder();
        for (int z = 2; z < h - 2; z++) for (int x = 2; x < w - 2; x++) {
            int i = z * w + x, n = 0;
            if (!wet[i]) continue;
            for (int dz = -2; dz <= 2; dz++) for (int dx = -2; dx <= 2; dx++) if (wet[i + dz * w + dx]) n++;
            int above = Math.max(Math.max(surf[i - 1], surf[i + 1]), Math.max(surf[i - w], surf[i + w])) - surf[i];
            // A flush tip of the river's ragged edge is no hole.
            if (n <= 6 && above >= 3) { holes++; at.append(" (").append(x0 + x).append(',').append(z0 + z).append(')'); }
        }
        assertTrue(water > 400, "river water " + water);
        assertEquals(0, holes, "loose water columns in the bank:" + at);
    }
}
