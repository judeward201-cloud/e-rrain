package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.earthterrain.gen.core.BiomeId;
import org.junit.jupiter.api.Test;

/**
 * Biome edges near region borders are never long straight lines: no run of 40 or more blocks along one axis where the
 * biome changes at the same coordinate on the other axis (e.g. the edge of the in-between band ending at the blend limit).
 */
// Slow (10-50 s): left out of plain `gradlew test`; runs in testChunk, testAll and with -Pslow.
@org.junit.jupiter.api.Tag("slow")
class BiomeEdgeStraightTest {
    static final int MAX_RUN = 40;

    /** Longest straight biome edge (in blocks) in a block rectangle, with where it is. */
    static String longestStraightEdge(long seed, int x0, int z0, int w, int h, int[] outLen) {
        ColumnSampler cs = new ColumnSampler(RiverScan.Source.shared(seed));
        BiomeId[] b = new BiomeId[w * h];
        for (int j = 0; j < h; j++) for (int i = 0; i < w; i++) b[j * w + i] = cs.biomeAt(x0 + i, z0 + j);
        writePng(b, w, h, new java.io.File("build/maps/border/edges_" + seed + "_" + x0 + "_" + z0 + ".png"));
        int best = 0;
        String where = "";
        // Edges between x and x+1, running along z.
        for (int i = 0; i + 1 < w; i++) {
            int run = 0;
            for (int j = 0; j < h; j++) {
                run = b[j * w + i] != b[j * w + i + 1] ? run + 1 : 0;
                if (run > best) { best = run; where = "x=" + (x0 + i) + "|" + (x0 + i + 1) + " z to " + (z0 + j) + " " + b[j * w + i] + "|" + b[j * w + i + 1]; }
            }
        }
        // Edges between z and z+1, running along x.
        for (int j = 0; j + 1 < h; j++) {
            int run = 0;
            for (int i = 0; i < w; i++) {
                run = b[j * w + i] != b[(j + 1) * w + i] ? run + 1 : 0;
                if (run > best) { best = run; where = "z=" + (z0 + j) + "|" + (z0 + j + 1) + " x to " + (x0 + i) + " " + b[j * w + i] + "|" + b[(j + 1) * w + i]; }
            }
        }
        outLen[0] = best;
        return "seed " + seed + " (" + x0 + "," + z0 + " " + w + "x" + h + "): longest straight edge " + best + " at " + where;
    }

    private static void writePng(BiomeId[] b, int w, int h, java.io.File f) {
        try {
            f.getParentFile().mkdirs();
            java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB);
            for (int j = 0; j < h; j++) for (int i = 0; i < w; i++) img.setRGB(i, j, b[j * w + i].color);
            javax.imageio.ImageIO.write(img, "png", f);
        } catch (java.io.IOException e) {
            throw new RuntimeException(e);
        }
    }

    private static void check(long seed, int x0, int z0, int w, int h) {
        int[] len = new int[1];
        String msg = longestStraightEdge(seed, x0, z0, w, h, len);
        System.out.println(msg);
        assertTrue(len[0] < MAX_RUN, msg);
    }

    @Test
    void reportedBorderEdge() {
        // Seed 8675309: snowy slopes (region (1,0)) against temperate rainforest (region (0,0)) near x = 8192.
        check(8675309L, 8000, 200, 700, 800);
    }

    @Test
    void otherBorders() {
        check(8675309L, 8192 - 400, 2000, 800, 600);
        check(8675309L, 1000, 8192 - 400, 600, 800);
        check(42L, 8192 - 400, 0, 800, 600);
        check(1L, -8192 - 400, 2000, 800, 600);
    }
}
