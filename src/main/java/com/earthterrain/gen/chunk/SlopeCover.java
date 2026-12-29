package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.BiomeId;
import com.earthterrain.gen.core.Grid;
import com.earthterrain.gen.core.WorldNoise;

/**
 * Where a slope's top is bare rock instead of soil (G1.9.22). Forested biomes keep soil (and so vanilla trees, which
 * need grass or dirt) on rough and moderately steep ground, as the Distant Horizons far forest shows them
 * ({@link FarColumn}, leaves up to face slope 1.2); only really steep faces are bare, and the crags of {@link #crag}.
 * Other biomes as before.
 */
final class SlopeCover {
    private SlopeCover() {}

    /** Face slope (blocks per block) where bare rock starts and where it is certain, in forested biomes. */
    static final double FOREST_LO = 1.45, FOREST_HI = 2.3;

    /** Map slope from which forest slopes can have crags, and the steepness where they start and are certain. */
    static final double CRAG_SLOPE = 0.5, CRAG_LO = 1.45, CRAG_HI = 1.65;

    /**
     * Cliff faces that stay bare in forests (G1.9.29): where the ground itself is steep, sooner on hard beds and later on
     * soft ones, and in some places more than in others. All smooth, so a face is one connected piece of rock.
     *
     * @param face     steepness of the ground at the column, fine detail included (blocks per block)
     * @param hardness of the rock at the ground ({@code RockField.hardness})
     */
    static double crag(WorldNoise wn, double x, double z, double face, double hardness) {
        if (face < 0.8) return 0;
        double place = wn.smallRelief.noise(x / 170.0 + 4100, z / 170.0 - 1700);
        return Grid.smoothstep(CRAG_LO, CRAG_HI, face + 0.35 * (hardness - 1.2) + 0.25 * place);
    }

    static boolean forested(BiomeId b) {
        return FarColumn.treeCover(b) >= 0.45;
    }

    /** Chance the column's top is bare rock on its face slope. */
    static double rockChance(BiomeId b, double faceSlope) {
        if (forested(b)) return Grid.smoothstep(FOREST_LO, FOREST_HI, faceSlope);
        return Grid.smoothstep(1.0, 1.7, faceSlope) * (b.isAlpine() ? 0.9 : 1.0);
    }

    /** Whether a ledge riser (G1.9.7) is bare rock: always, except low risers on forested ground keep their soil. */
    static boolean ledgeBare(BiomeId b, double faceSlope) {
        return !forested(b) || faceSlope > FOREST_LO;
    }

    /** Bare rock at a column (h01: the column's own hash in 0..1). */
    static boolean bare(ColumnSampler.Column c, double h01) {
        return h01 < rockChance(c.biome, c.faceSlope) || c.crag > 0 && forested(c.biome) && h01 < c.crag || (c.ledge && ledgeBare(c.biome, c.faceSlope));
    }
}
