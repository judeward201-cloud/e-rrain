package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.earthterrain.gen.core.BiomeId;
import com.earthterrain.gen.core.Biomes;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

/** Checker's extra biome-match cases: other seeds, negative borders, snow next to broadleaf forest, determinism. */
// Slow (10-50 s): left out of plain `gradlew test`; runs in testChunk, testAll and with -Pslow.
@org.junit.jupiter.api.Tag("slow")
class BiomeMatchCheckerTest {
    /** Broadleaf (oak, birch, dark oak, jungle) biomes: snowy biomes must never touch these. */
    private static final Set<BiomeId> BROADLEAF = EnumSet.of(BiomeId.FOREST, BiomeId.BIRCH_FOREST, BiomeId.DARK_FOREST,
            BiomeId.FLOODPLAIN_FOREST, BiomeId.JUNGLE, BiomeId.SPARSE_JUNGLE, BiomeId.CLOUD_FOREST, BiomeId.SWAMP,
            BiomeId.MANGROVE_SWAMP, BiomeId.SAVANNA, BiomeId.DESERT, BiomeId.BADLANDS, BiomeId.MEDITERRANEAN_SCRUB);

    private static String scan(long seed, int x0, int z0, int size, int step) {
        ColumnSampler cs = new ColumnSampler(RiverScan.Source.shared(seed));
        int w = size / step;
        BiomeId[] b = new BiomeId[w * w];
        for (int j = 0; j < w; j++) for (int i = 0; i < w; i++) b[j * w + i] = cs.biomeAt(x0 + i * step, z0 + j * step);
        Map<String, Integer> pairs = new TreeMap<>();
        for (int j = 0; j < w; j++) {
            for (int i = 0; i < w; i++) {
                BiomeId a = b[j * w + i];
                for (int[] d : new int[][]{{1, 0}, {0, 1}}) {
                    int ni = i + d[0], nj = j + d[1];
                    if (ni >= w || nj >= w) continue;
                    BiomeId o = b[nj * w + ni];
                    boolean snowBroadleaf = (Biomes.snowy(a) && BROADLEAF.contains(o)) || (Biomes.snowy(o) && BROADLEAF.contains(a));
                    if (Biomes.incompatible(a, o) || snowBroadleaf) pairs.merge(a + "|" + o, 1, Integer::sum);
                }
            }
        }
        return pairs.isEmpty() ? "" : "seed " + seed + " (" + x0 + "," + z0 + ") " + pairs + "\n";
    }

    @Test
    void otherSeedsAndNegativeBorders() {
        StringBuilder bad = new StringBuilder();
        for (long seed : new long[]{1L, 42L, 8675309L}) {
            bad.append(scan(seed, -512, -512, 1024, 4));         // origin corner (negative regions)
            bad.append(scan(seed, -8192 - 512, 2000, 1024, 4));  // x = -8192 border
            bad.append(scan(seed, 8192 - 512, 4000, 1024, 4));   // x = 8192 border, other z
        }
        assertEquals("", bad.toString());
    }

    @Test
    void biomeAtIsDeterministic() {
        ColumnSampler a = new ColumnSampler(RiverScan.Source.shared(42L));
        ColumnSampler b = new ColumnSampler(new RiverScan.Source(42L, null));
        for (int k = 0; k < 2000; k++) {
            int x = 8192 - 300 + (k * 37) % 600, z = (k * 91) % 3000;
            assertEquals(a.biomeAt(x, z), b.biomeAt(x, z), "at " + x + "," + z);
        }
    }

    @Test
    void betweenIsNeverIncompatibleWithEitherSide() {
        StringBuilder bad = new StringBuilder();
        for (BiomeId a : BiomeId.values()) {
            for (BiomeId c : BiomeId.values()) {
                if (!Biomes.incompatible(a, c)) continue;
                BiomeId m = Biomes.between(a, c);
                assertTrue(Biomes.climateClass(m) != null, a + "|" + c + " -> " + m);
                int[] ca = Biomes.climateClass(a), cc = Biomes.climateClass(c);
                // Possible only when the sides are at most two temperature steps apart (one biome can't bridge more).
                if (Math.abs(ca[0] - cc[0]) <= 2 && (Biomes.incompatible(m, a) || Biomes.incompatible(m, c))) {
                    bad.append(a).append('|').append(c).append(" -> ").append(m).append('\n');
                }
            }
        }
        assertEquals("", bad.toString());
    }
}
