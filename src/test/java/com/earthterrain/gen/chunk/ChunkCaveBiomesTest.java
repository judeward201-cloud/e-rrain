package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.*;

import com.earthterrain.gen.underground.CaveBiomes;
import com.earthterrain.gen.underground.CaveBiomes.Kind;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * G1.6.1.8: a chunk's biomes below the ground, cell by cell as the biome source hands them out (4-block cells, centre
 * at +2): cave biomes only well under the ground, the surface biome at and just under the ground, deep dark only deep.
 */
@Tag("slow")
class ChunkCaveBiomesTest {
    /** TerrainChunkGenerator.MIN_Y and HEIGHT (that class needs Minecraft, which the tests don't have). */
    private static final int MIN_Y = -512, HEIGHT = 2544;
    private static final long SEED = 8675309L;
    private static final RiverScan.Source SRC = RiverScan.Source.shared(SEED);

    @Test
    void caveBiomesSitUnderTheSurfaceBiome() {
        ColumnSampler cs = new ColumnSampler(SRC);
        CaveBiomes cb = new CaveBiomes(SEED);
        int[] count = new int[4];
        int columns = 0;
        for (int chz = -6; chz <= 6; chz += 2) for (int chx = -6; chx <= 6; chx += 2) {
            int cx = chx * 37, cz = chz * 41; // spread the chunks out over a few km
            for (int qz = cz * 4; qz < cz * 4 + 4; qz++) for (int qx = cx * 4; qx < cx * 4 + 4; qx++) {
                int bx = qx * 4 + 2, bz = qz * 4 + 2;
                int surface = cs.surfaceYAt(bx, bz);
                columns++;
                boolean caveBelow = false;
                for (int qy = (MIN_Y + HEIGHT - 1) >> 2; qy >= MIN_Y >> 2; qy--) {
                    int by = qy * 4 + 2;
                    Kind k = cs.caveKindAt(cb, bx, by, bz);
                    count[k.ordinal()]++;
                    String at = k + " at " + bx + "," + by + "," + bz + " under ground at " + surface;
                    if (by > surface - CaveBiomes.COVER || by >= ColumnSampler.SEA_TOP) {
                        assertEquals(Kind.NONE, k, "surface biome expected: " + at);
                    }
                    if (k == Kind.DEEP_DARK) assertTrue(by < CaveBiomes.DEEP_LINE, at);
                    if (k == Kind.LUSH || k == Kind.DRIPSTONE) assertTrue(by >= CaveBiomes.DEEP_LINE, at);
                    if (k != Kind.NONE) caveBelow = true;
                }
                // the cell holding the ground itself is always the surface biome
                assertEquals(Kind.NONE, cs.caveKindAt(cb, bx, (surface >> 2) * 4 + 2, bz));
                assertEquals(surface, cs.surfaceYAt(bx, bz), "ground height steady while the column is read");
                if (caveBelow) assertTrue(surface - CaveBiomes.COVER > MIN_Y, "cave under ground at " + surface);
            }
        }
        System.out.printf("%d columns: none %d, lush %d, dripstone %d, deep dark %d%n", columns, count[0], count[1], count[2], count[3]);
        for (Kind k : new Kind[] {Kind.LUSH, Kind.DRIPSTONE, Kind.DEEP_DARK}) assertTrue(count[k.ordinal()] > 0, "no " + k + " cells");
    }
}
