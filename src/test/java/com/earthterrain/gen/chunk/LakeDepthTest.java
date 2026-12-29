package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.*;

import com.earthterrain.gen.core.LakeBeds;
import com.earthterrain.gen.core.RegionMaps;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Wide lakes are deep in the middle; their water, shores and biomes stay (G1.9.32). */
@Tag("slow")
class LakeDepthTest {
    @Test
    void wideLakeIsDeepAndItsShoreStays() {
        // Was at most 7 deep. The lake is found by scanning: a fixed one drained when plan rivers no longer stood level at a tile edge (G1.5.5.29).
        RiverScan.Source src = new RiverScan.Source(42, null);
        SpotFinder.Spot s = SpotFinder.wideLake(src, 150, new int[][]{{-2, -1}, {-2, 0}, {0, 1}, {-1, 0}});
        System.out.println("wide lake at " + s);
        int[] r = LakeDepthDiag.scan(src, s.x() - 150, s.z() - 150, s.x() + 150, s.z() + 150, false);
        LakeBeds.ENABLED = true;
        assertTrue(r[0] > 50_000, "lake columns " + r[0]);
        assertTrue(r[2] >= 12 && r[2] <= 25, "deepest " + r[2]);
        assertTrue(r[3] <= 2, "bed step " + r[3]);
        assertEquals(0, r[4], "water, shore or biome moved");
    }

    /** A flat islet in deep water, 130 blocks from the shore of the map's lake: its side was a wall of 16 under water. */
    @Test
    void isletsHaveNoWallsUnderWater() {
        int[] r = LakeDepthDiag.scan(new RiverScan.Source(42, null), -12750, 2300, -12550, 2500, false);
        LakeBeds.ENABLED = true;
        assertTrue(r[3] <= 4, "bed step " + r[3]);
        assertEquals(0, r[4], "water, shore or biome moved");
    }

    @Test
    void bedIsTheSameWhicheverRegionWasReadFirst() {
        // Lake across the border z = 8192 (LakeBorderTest): the distances come from the cells' owners.
        RiverScan.Source src = new RiverScan.Source(8675309L, null);
        int[][] bed = new int[2][];
        for (int v = 0; v < 2; v++) {
            for (int rz = 0; rz < 2; rz++) src.region(0, rz).lakeShore = null;
            ColumnSampler cs = new ColumnSampler(src);
            ColumnSampler.Column c = new ColumnSampler.Column();
            bed[v] = new int[100 * 40];
            for (int k = 0; k < bed[v].length; k++) {
                int i = v == 0 ? k : bed[v].length - 1 - k, x = 3800 + i % 100 * 4, z = 8172 + i / 100;
                cs.sample(x, z, c);
                bed[v][i] = c.surfaceY;
            }
        }
        assertArrayEquals(bed[0], bed[1]);
        RegionMaps a = src.region(0, 0);
        int across = 0;
        for (int gi = 0; gi < a.inner; gi++) {
            int c = a.index(gi, a.inner - 1);
            if (a.lakeShore != null && a.lakeShore[c] > 64) across++;
        }
        assertTrue(across > 0, "the lake's distances reach over the border");
    }
}
