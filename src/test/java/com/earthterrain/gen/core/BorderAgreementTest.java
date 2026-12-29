package com.earthterrain.gen.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** G1.4.12 and G1.5.5.33: neighbouring regions have the same air where they overlap, and agree which plan rivers have water. */
class BorderAgreementTest {
    static final GenSettings GS = GenSettings.DEFAULT;

    /** Only the air: cheap enough for many borders. */
    private static RegionMaps air(WorldNoise wn, GenSettings s, int rx, int rz) {
        RegionMaps m = new RegionMaps(rx, rz, s.cellsPerRegion(), s.marginCells(), s.cellSize());
        wn.air.fill(m);
        return m;
    }

    private static void sameAir(RegionMaps a, RegionMaps b, String where) {
        int cells = 0;
        for (int c = 0; c < a.n * a.n; c++) {
            int i = a.globalI(c) - b.rx * b.inner + b.margin, j = a.globalJ(c) - b.rz * b.inner + b.margin;
            if (i < 0 || j < 0 || i >= b.n || j >= b.n) continue;
            int q = j * b.n + i;
            cells++;
            // To the last bit but for rounding: each region reads between the cells from its own corner.
            assertEquals(a.tsl[c], b.tsl[q], 1e-5, () -> where + " temperature");
            assertEquals(a.airRain[c], b.airRain[q], 1e-5, () -> where + " rain");
            assertEquals(a.windU[c], b.windU[q], 1e-4, () -> where + " wind");
            assertEquals(a.windV[c], b.windV[q], 1e-4, () -> where + " wind");
        }
        assertTrue(cells >= 4 * a.margin * a.margin, where);
    }

    @Test
    void neighboursReadTheSameAir() {
        for (long seed : new long[]{42, 777, 8675309}) {
            WorldNoise wn = new WorldNoise(seed, GS);
            RegionMaps a = air(wn, GS, -1, 0);
            sameAir(a, air(wn, GS, 0, 0), seed + " east");
            sameAir(a, air(wn, GS, -1, 1), seed + " south");
            sameAir(a, air(wn, GS, 0, 1), seed + " corner");
        }
    }

    /** The order regions are made in must not change them, nor must a tile that was dropped and made again. */
    @Test
    void theSameWhicheverRegionComesFirst() {
        RegionMaps first = air(new WorldNoise(42, GS), GS, 0, 0);
        WorldNoise other = new WorldNoise(42, GS);
        air(other, GS, 1, 1);
        RegionMaps later = air(other, GS, 0, 0);
        org.junit.jupiter.api.Assertions.assertArrayEquals(first.tsl, later.tsl);
        org.junit.jupiter.api.Assertions.assertArrayEquals(first.airRain, later.airRain);
    }

    @Test
    @Tag("slow")
    void planRiversHaveWaterOnBothSidesOrNeither() {
        WorldNoise wn = new WorldNoise(8675309L, GS);
        Map<Long, RegionMaps> made = new HashMap<>();
        RiverNetwork.Regions nb = (rx, rz) -> made.computeIfAbsent((long) rx << 32 ^ rz & 0xFFFFFFFFL, k -> RegionPipeline.generate(wn, GS, rx, rz));
        RegionMaps a = nb.at(3, 6), b = nb.at(3, 7); // (29312,57184): flow 315 against 71
        Trunk ta = Trunk.of(a, wn), tb = Trunk.of(b, wn);
        float[] fa = RiverNetwork.planFlow(a, ta, nb), fb = RiverNetwork.planFlow(b, tb, nb);
        int cells = 0, differ = 0;
        for (int c : ta.cells) {
            int j = a.globalJ(c) - b.rz * b.inner + b.margin, i = c % a.n;
            if (Math.abs(j - b.margin) > 320 / a.cellSize || i < a.margin || i >= a.margin + a.inner) continue;
            cells++;
            if (fa[c] >= Trunk.DRY_FLOW != fb[j * b.n + i] >= Trunk.DRY_FLOW) differ++;
        }
        assertTrue(cells > 5, "plan river cells at the border: " + cells);
        assertEquals(0, differ, "of " + cells + " plan river cells have water in one region only");
    }
}
