package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.earthterrain.gen.core.BiomeId;
import com.earthterrain.gen.core.Grid;
import com.earthterrain.gen.core.Simplex;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * G1.9.22: forested slopes keep soil (so vanilla trees grow) where the far forest shows leaves. Counts the share of
 * sloping forest columns (face slope over 0.6) with a soil top, before (old rule) and now, in a region of each of two seeds.
 */
class SlopeCoverTest {
    private static final int ONE_IN = 2, SIDE = 8192;

    @Test
    void steepFacesStayBare() {
        assertTrue(SlopeCover.rockChance(BiomeId.FOREST, 1.0) == 0);
        assertTrue(SlopeCover.rockChance(BiomeId.FOREST, 2.5) == 1);
        assertTrue(SlopeCover.rockChance(BiomeId.PLAINS, 1.7) == 1);
        assertTrue(SlopeCover.ledgeBare(BiomeId.TAIGA, 1.6));
        assertTrue(!SlopeCover.ledgeBare(BiomeId.TAIGA, 1.0));
    }

    /** G1.9.29: steep faces are bare in forests, hard rock sooner than soft, ordinary slopes never. */
    @Test
    void cragsOnSteepFacesOnly() {
        var wn = new com.earthterrain.gen.core.WorldNoise(42, com.earthterrain.gen.core.GenSettings.DEFAULT);
        int hard = 0, soft = 0;
        for (int i = 0; i < 400; i++) {
            double x = i * 97, z = i * -61;
            assertTrue(SlopeCover.crag(wn, x, z, 1.0, 1.6) == 0, "ordinary slope");
            assertTrue(SlopeCover.crag(wn, x, z, 2.2, 0.5) == 1, "cliff in soft rock");
            if (SlopeCover.crag(wn, x, z, 1.5, 1.5) > 0.5) hard++;
            if (SlopeCover.crag(wn, x, z, 1.5, 0.5) > 0.5) soft++;
        }
        assertTrue(hard > 3 * soft && hard > 100 && hard < 400, "hard " + hard + ", soft " + soft);
        ColumnSampler.Column c = new ColumnSampler.Column();
        c.faceSlope = 0.9;
        c.crag = 1;
        c.biome = BiomeId.TAIGA;
        assertTrue(SlopeCover.bare(c, 0.5));
        c.biome = BiomeId.PLAINS;
        assertTrue(!SlopeCover.bare(c, 0.5));
    }

    @Tag("slow")
    @Test
    void forestSlopesKeepSoil() {
        for (long seed : new long[] {8675309L, 42L}) forestSlopesKeepSoil(seed);
    }

    /** One in {@link #ONE_IN} squares of one region (building regions is most of the time): whole squares, so the sampler still knows the coast it worked out for the row before (G5.4.21, G5.4.26). */
    private static void forestSlopesKeepSoil(long seed) {
        ColumnSampler cs = new ColumnSampler(RiverScan.Source.shared(seed));
        ColumnSampler.Column c = new ColumnSampler.Column();
        int n = 0, oldSoil = 0, newSoil = 0, lodTrees = 0, bald = 0;
        int step = 61, square = 8 * step, across = SIDE / square;
        for (int j = 0; j < across; j++) for (int i = 0; i < across; i++) {
            if ((i + j) % ONE_IN != 0) continue;
            int x0 = i * square, z0 = j * square;
            for (int z = z0; z < z0 + square; z += step) for (int x = x0; x < x0 + square; x += step) {
                // Sea caves and overhangs change neither the biome nor wet columns, and looking for them is the slow part.
                cs.sampleGround(x, z, c);
                if (!SlopeCover.forested(c.biome) || c.waterTop > c.surfaceY) continue;
                cs.sample(x, z, c);
                if (!SlopeCover.forested(c.biome) || c.waterTop > c.surfaceY || c.faceSlope < 0.6) continue;
                double h = Simplex.hash01(seed ^ 0x5EED, x, z);
                n++;
                double oldChance = Grid.smoothstep(1.0, 1.7, c.faceSlope) * (c.biome.isAlpine() ? 0.9 : 1.0);
                if (!(h < oldChance || c.ledge)) oldSoil++;
                if (!SlopeCover.bare(c, h)) newSoil++;
                if (c.faceSlope < 1.2 && c.crag < 0.5) lodTrees++;
                if (c.faceSlope < 1.2 && c.crag == 0 && SlopeCover.bare(c, h)) bald++;
            }
        }
        System.out.printf("seed %d: %d forest slope columns, LOD leaves %.1f%%, soil before %.1f%%, now %.1f%%%n",
                seed, n, 100.0 * lodTrees / n, 100.0 * oldSoil / n, 100.0 * newSoil / n);
        assertTrue(n > 200, "too few samples");
        assertEquals(0, bald, "bare rock where the far forest has leaves and there is no crag");
        assertTrue(newSoil >= lodTrees, "soil must cover at least where the far forest has leaves");
    }
}
