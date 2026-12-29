package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.BiomeId;
import com.earthterrain.gen.core.RockField;
import com.earthterrain.gen.core.Simplex;
import java.nio.file.Path;

/**
 * Bare rock on steep forest slopes (G1.9.29: how much, and in faces or as single columns) and ledges by rock in and
 * outside deserts (G1.9.30), over 128-block squares with a steep middle. gradlew runBiomeAudit
 * -PauditMain=com.earthterrain.gen.chunk.RockLooksScan --args="seed ..."; uses nothing a branch may lack.
 */
public final class RockLooksScan {
    static final int N = 128, STEP = 512, REACH = 9216;

    public static void main(String[] a) {
        for (String s : a) scan(Long.parseLong(s));
    }

    static void scan(long seed) {
        RiverScan.Source src = new RiverScan.Source(seed, Path.of("build/slopeview-" + seed));
        ColumnSampler cs = new ColumnSampler(src);
        cs.smallRelief = true;
        RockField rf = new RockField(src.wn);
        ColumnSampler.Column c = new ColumnSampler.Column();
        int forest = 0, bare = 0, inFaces = 0, squares = 0, some = 0, faces = 0;
        long[] biggest = new long[3];
        java.util.Map<String, Integer> where = new java.util.TreeMap<>();
        int[][] cols = new int[2][3], ledge = new int[2][3], walls = new int[2][3];
        for (int z0 = -REACH; z0 < REACH; z0 += STEP) for (int x0 = -REACH; x0 < REACH; x0 += STEP) {
            cs.sample(x0 + N / 2, z0 + N / 2, c);
            boolean dry = desert(c.biome);
            if (c.waterTop > c.surfaceY || c.slope < (dry ? 0.35 : 0.5)) continue;
            boolean[] b = new boolean[N * N];
            int[] y = new int[N * N];
            int f = 0, k = 0;
            for (int bz = 0; bz < N; bz += 16) for (int bx = 0; bx < N; bx += 16) {
                cs.prepareRivers(x0 + bx, z0 + bz, x0 + bx + 15, z0 + bz + 15);
                for (int j = bz; j < bz + 16; j++) for (int i = bx; i < bx + 16; i++) {
                    int x = x0 + i, z = z0 + j, q = j * N + i;
                    cs.sample(x, z, c);
                    y[q] = c.surfaceY;
                    if (c.waterTop > c.surfaceY || c.slope < 0.35) continue;
                    rf.column(x, z);
                    int r = rf.rock(c.surfaceY), g = r == RockField.CHALK ? 1 : r == RockField.BASEMENT || r == RockField.VOLCANIC ? 2 : 0;
                    int d = desert(c.biome) ? 0 : 1;
                    cols[d][g]++;
                    if (c.ledge) ledge[d][g]++;
                    if (c.ledge && d == 1 && g == 2) where.merge(c.biome + (RockField.desert(c.temp, c.rain) >= 1 ? " full" : " fading"), 1, Integer::sum);
                    if (i % 16 > 0 && Math.abs(y[q] - y[q - 1]) >= 5 || j % 16 > 0 && Math.abs(y[q] - y[q - N]) >= 5) walls[d][g]++;
                    if (c.slope < 0.5 || !SlopeCover.forested(c.biome)) continue;
                    f++;
                    if (SlopeCover.bare(c, Simplex.hash01(seed ^ 0x5EED, x, z))) { b[q] = true; k++; }
                }
            }
            if (f < N * N / 4) continue;
            squares++;
            forest += f;
            bare += k;
            if (k > f / 50) some++;
            int[] stack = new int[N * N];
            for (int q = 0; q < b.length; q++) if (b[q]) {
                int n = 0, top = 0;
                stack[top++] = q;
                b[q] = false;
                while (top > 0) {
                    int p = stack[--top], i = p % N, j = p / N;
                    n++;
                    if (i > 0 && b[p - 1]) { b[p - 1] = false; stack[top++] = p - 1; }
                    if (i < N - 1 && b[p + 1]) { b[p + 1] = false; stack[top++] = p + 1; }
                    if (j > 0 && b[p - N]) { b[p - N] = false; stack[top++] = p - N; }
                    if (j < N - 1 && b[p + N]) { b[p + N] = false; stack[top++] = p + N; }
                }
                if (n >= 25) { inFaces += n; faces++; }
                if (n > biggest[0]) biggest = new long[]{n, x0, z0};
            }
        }
        System.out.printf("seed %d forest: %d squares, %d slope columns, bare %.1f%%, %.0f%% of it in %d faces of 25+, squares over 2%% bare %d, biggest %d at %d,%d%n",
                seed, squares, forest, 100.0 * bare / Math.max(1, forest), 100.0 * inFaces / Math.max(1, bare), faces, some, biggest[0], biggest[1], biggest[2]);
        String[] names = {"layered", "chalk", "hard"};
        for (int d = 0; d < 2; d++) {
            StringBuilder sb = new StringBuilder();
            for (int g = 0; g < 3; g++) sb.append(String.format("  %s %.1f%% of %d (walls5 %d)", names[g], 100.0 * ledge[d][g] / Math.max(1, cols[d][g]), cols[d][g], walls[d][g]));
            System.out.printf("seed %d ledge risers %s:%s%n", seed, d == 0 ? "desert" : "elsewhere", sb);
        }
        System.out.printf("seed %d ledges on hard rock elsewhere, by biome and desert climate: %s%n", seed, where);
    }

    static boolean desert(BiomeId b) {
        return b == BiomeId.DESERT || b == BiomeId.BADLANDS;
    }
}
