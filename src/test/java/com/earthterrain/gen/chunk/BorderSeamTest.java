package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import org.junit.jupiter.api.Test;

/** Region borders (multiples of 8192, warped) sampled like chunk filling: no height steps, no straight lines. */
// Slow (10-50 s): left out of plain `gradlew test`; runs in testChunk, testAll and with -Pslow.
@org.junit.jupiter.api.Tag("slow")
class BorderSeamTest {
    private static final RiverScan.Source SRC = RiverScan.Source.shared(8675309L);

    private static int[] steps(BorderScan.Result r) {
        int max = 0, big = 0;
        for (int j = 1; j < r.w(); j++) {
            for (int i = 1; i < r.w(); i++) {
                int k = j * r.w() + i;
                int d = Math.max(Math.abs(r.surf()[k] - r.surf()[k - 1]), Math.abs(r.surf()[k] - r.surf()[k - r.w()]));
                max = Math.max(max, d);
                if (d >= 4) big++;
            }
        }
        return new int[]{max, big};
    }

    @Test
    void noWallsAcrossRegionBorders() throws Exception {
        // Windows on gentle ground without rivers or lakes (picked by scanning, G1.9.13; the last one moved off a rock cliff, G1.9.9): natural steps there are 1-2 blocks, so a seam stands out.
        // 1-block columns: windows straddling a border (warped by up to 160) against windows well inside a region.
        int[][] border = {{8192 - 128, 100}, {-5720, 8192 - 128}, {8192 - 128, 8500}, {-8192 - 128, 2900}};
        int[][] inside = {{7000, 100}, {-5720, 7000}, {6900, 6900}, {-7000, 2000}};
        StringBuilder fails = new StringBuilder();
        for (int k = 0; k < border.length; k++) {
            BorderScan.Result rb = BorderScan.sample(SRC, border[k][0], border[k][1], 256, 1);
            BorderScan.Result ri = BorderScan.sample(SRC, inside[k][0], inside[k][1], 256, 1);
            BorderScan.png(rb, new File("build/maps/border/win_border_" + k + ".png"));
            BorderScan.png(ri, new File("build/maps/border/win_inside_" + k + ".png"));
            int[] b = steps(rb), in = steps(ri);
            System.out.printf("border window %d,%d: max step %d, steps>=4 %d | inside %d,%d: max %d, >=4 %d%n",
                    border[k][0], border[k][1], b[0], b[1], inside[k][0], inside[k][1], in[0], in[1]);
            // Steep mountain windows have natural 5-7 block steps at valley sides; a seam would show as a 10+ wall.
            if (b[0] > Math.max(8, in[0] + 2)) fails.append(" window ").append(k).append(" max step ").append(b[0]);
        }
        assertTrue(fails.isEmpty(), fails.toString());
    }

    @Test
    void biomePatchesDoNotFlipAtTheWarpedBorder() {
        // Where block ownership changes (the warped border), the biome on either side should change no more often
        // than between any two neighbouring blocks nearby. The old patch test inverted the pattern at the border.
        ColumnSampler cs = new ColumnSampler(SRC);
        int atBorder = 0, borderRows = 0, nearby = 0, nearbyPairs = 0;
        for (int z = 7600; z < 8800; z++) {
            int prevOwner = cs.ownerRegion(8192 - 400, z)[0];
            for (int x = 8192 - 399; x < 8192 + 400; x++) {
                int o = cs.ownerRegion(x, z)[0];
                if (o != prevOwner) {
                    borderRows++;
                    if (cs.biomeAt(x - 1, z) != cs.biomeAt(x, z)) atBorder++;
                }
                prevOwner = o;
            }
            for (int dx = -300; dx <= 300; dx += 37) {
                nearbyPairs++;
                if (cs.biomeAt(8192 + dx, z) != cs.biomeAt(8192 + dx + 1, z)) nearby++;
            }
        }
        double rb = (double) atBorder / borderRows, rn = (double) nearby / nearbyPairs;
        System.out.printf("biome change at border %.3f (%d rows), nearby %.3f%n", rb, borderRows, rn);
        assertTrue(borderRows > 1000);
        assertTrue(rb <= 3 * rn + 0.02, "biome changes at the border " + rb + " vs nearby " + rn);
    }
}
