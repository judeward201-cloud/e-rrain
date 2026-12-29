package com.earthterrain.gen.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/** G1.9.15: plan rivers cut steep-sided valleys where the rock is hard, and keep their gentle valleys in soft rock. */
class CanyonTest {
    private static final GenSettings GS = GenSettings.DEFAULT;
    private static final WorldNoise WN = new WorldNoise(99L, GS);
    /** A plan river with a canyon (seed 99, -22928,-16240) and its eastern neighbour region. */
    private static final int RX = -3, RZ = -2;

    /** A tableland at height 300 with the region's plan rivers carved into it; their water held where it is below that. */
    private static float[] carved(RegionMaps m, RockField rf, double[] rocks) {
        Arrays.fill(m.height, 300);
        double ext = (double) m.n * m.cellSize;
        List<ContinentalPlan.Segment> segs = ContinentalPlan.segmentsNear(WN::plan, m.originX, m.originZ, m.originX + ext, m.originZ + ext);
        ContinentalPlan.carve(segs, m.height, m.n, m.originX, m.originZ, m.cellSize, rf, rocks);
        Trunk.of(m, WN, rf, rocks).hold(m.height);
        return m.height.clone();
    }

    private static RegionMaps grid(int rx) {
        return new RegionMaps(rx, RZ, GS.cellsPerRegion(), GS.marginCells(), GS.cellSize());
    }

    @Test
    void hardRockStandsAsWalls() {
        RegionMaps m = grid(RX);
        RockField rf = new RockField(WN);
        double[] rocks = RockField.columns(m, rf);
        float[] soft = carved(m, null, null), real = carved(m, rf, rocks);
        int walls = 0;
        for (int c = 0; c < soft.length; c++) {
            // Under a wall the flat floor is CANYON_PAD - VALLEY_PAD wider: up to 12 blocks lower right beside the river.
            assertTrue(real[c] >= soft[c] - 12.5, "hard rock is never worn lower than soft beyond the floor: " + real[c] + " < " + soft[c]);
            if (real[c] - soft[c] > 60) walls++;
        }
        assertTrue(walls > 500, "cells standing over 60 blocks higher as canyon walls: " + walls);
    }

    @Test
    void theRockDecides() {
        RegionMaps m = grid(RX);
        RockField rf = new RockField(WN);
        double[] rocks = RockField.columns(m, rf);
        int soft = 0, hard = 0;
        for (int c = 0; c < m.height.length; c += 7) {
            rf.load(rocks, c);
            for (int level = 0; level <= 300; level += 20) {
                double lo = 9, hi = 0;
                for (int h = 0; h <= 80; h++) {
                    lo = Math.min(lo, rf.hardness(level + h));
                    hi = Math.max(hi, rf.hardness(level + h));
                }
                if (hi < 1) { soft++; assertEquals(0, rf.stands(level), "soft rock lies back"); }
                if (lo > 1.34) { hard++; assertTrue(rf.stands(level) > 0.9, "hard rock stands"); }
            }
        }
        assertTrue(soft > 100 && hard > 100, "soft " + soft + ", hard " + hard);
    }

    @Test
    void neighbouringRegionsCutTheSameCanyon() {
        RegionMaps a = grid(RX), b = grid(RX + 1);
        RockField rf = new RockField(WN);
        float[] ha = carved(a, rf, RockField.columns(a, rf)), hb = carved(b, rf, RockField.columns(b, rf));
        int border = b.rx * b.inner;
        for (int gj = RZ * a.inner; gj < (RZ + 1) * a.inner; gj++) for (int gi = border - 8; gi < border + 8; gi++)
            assertEquals(ha[a.index(gi, gj)], hb[b.index(gi, gj)], 0.01, "cell " + gi + "," + gj);
    }
}
