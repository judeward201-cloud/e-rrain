package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.earthterrain.gen.core.BiomeId;
import com.earthterrain.gen.core.Biomes;
import org.junit.jupiter.api.Test;

/**
 * Neighbouring blocks never have incompatible biomes (e.g. grove or snowy slopes against dark forest, desert against
 * jungle), inside regions and across region borders.
 */
class BiomeMatchTest {
    private static final RiverScan.Source SRC = RiverScan.Source.shared(8675309L);

    private static String incompatiblePairs(int x0, int z0, int size, int step) {
        ColumnSampler cs = new ColumnSampler(SRC);
        int w = size / step;
        BiomeId[] b = new BiomeId[w * w];
        for (int j = 0; j < w; j++) for (int i = 0; i < w; i++) b[j * w + i] = cs.biomeAt(x0 + i * step, z0 + j * step);
        java.util.Map<String, Integer> pairs = new java.util.TreeMap<>();
        for (int j = 0; j < w; j++) {
            for (int i = 0; i < w; i++) {
                BiomeId a = b[j * w + i];
                if (i + 1 < w && Biomes.incompatible(a, b[j * w + i + 1])) pairs.merge(a + "|" + b[j * w + i + 1], 1, Integer::sum);
                if (j + 1 < w && Biomes.incompatible(a, b[(j + 1) * w + i])) pairs.merge(a + "|" + b[(j + 1) * w + i], 1, Integer::sum);
            }
        }
        return pairs.isEmpty() ? "" : "(" + x0 + "," + z0 + ") " + pairs + " ";
    }

    @Test
    void noIncompatibleNeighbours() {
        String bad = incompatiblePairs(8192 - 512, 0, 1024, 2)       // x = 8192 border
                + incompatiblePairs(0, 8192 - 512, 1024, 2)          // z = 8192 border
                + incompatiblePairs(8192 - 512, 8192 - 512, 1024, 2) // corner
                + incompatiblePairs(5000, 3000, 1024, 2)             // inside a region
                + incompatiblePairs(-3000, 2000, 1024, 2);
        assertEquals("", bad);
    }
}
