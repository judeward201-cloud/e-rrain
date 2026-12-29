package com.earthterrain.gen.chunk;


import com.earthterrain.gen.core.RockField;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * How common and how deep overhangs (G1.9.8) are, by rock, and what they cost.
 * gradlew runBiomeAudit -PauditMain=com.earthterrain.gen.chunk.OverhangScan --args="seed ..." or "time seed ...".
 * Depth: blocks from a roofed column, along the shortest of 8 directions, to open sky over the same ground or to the rock behind (its cave-like reach).
 */
public final class OverhangScan {
    static final String[] ROCK = {"shale", "sandstone", "limestone", "volcanic", "basement", "chalk", "river bank", "sea cliff"};

    public static void main(String[] a) {
        if (a[0].equals("time")) { for (int i = 1; i < a.length; i++) time(Long.parseLong(a[i])); return; }
        for (String s : a) scan(Long.parseLong(s));
    }

    /** 160 squares of 64 blocks spread over 24 x 24 km. */
    static void scan(long seed) {
        RiverScan.Source src = new RiverScan.Source(seed, Path.of("build/slopeview-" + seed));
        ColumnSampler cs = new ColumnSampler(src);
        RockField rf = new RockField(src.wn);
        ColumnSampler.Column c = new ColumnSampler.Column();
        long[] steep = new long[8], roofed = new long[8], raised = new long[8];
        long[][] depth = new long[8][12], gap = new long[8][12];
        long land = 0, gentle = 0, gentleRoof = 0, bankCols = 0;
        int n = 64;
        List<int[]> best = new ArrayList<>();
        for (int sq = 0; sq < 1600; sq++) {
            int x0 = (int) (com.earthterrain.gen.core.Simplex.hash01(seed, sq, 1) * 16384 - 8192) & -16, z0 = (int) (com.earthterrain.gen.core.Simplex.hash01(seed, sq, 2) * 16384 - 8192) & -16;
            cs.sample(x0 + 32, z0 + 32, c);
            if (c.waterTop == ColumnSampler.SEA_TOP && c.surfaceY < 55) continue;
            boolean[] roof = new boolean[n * n];
            int[] kind = new int[n * n], hi = new int[n * n], lo = new int[n * n], fl = new int[n * n];
            int[] count = new int[8], sx = new int[8], sz = new int[8];
            for (int z = 0; z < n; z++) for (int x = 0; x < n; x++) {
                cs.sample(x0 + x, z0 + z, c);
                int i = z * n + x;
                hi[i] = Math.max(c.surfaceY, c.waterTop); lo[i] = c.roofLo; fl[i] = c.groundY();
                if (c.waterTop > c.surfaceY) continue;
                land++;
                rf.column(x0 + x, z0 + z);
                int k = c.lip == 2 ? 6 : c.lip == 1 && c.surfaceY <= ColumnSampler.SEA_TOP + 8 ? 7 : rf.rock(c.surfaceY);
                kind[i] = k;
                if (c.lip == 0 && SlopeCover.rockChance(c.biome, c.faceSlope) >= 0.25) steep[k]++;
                if (c.slope < 0.35) { gentle++; if (c.lip == 1) gentleRoof++; }
                if (c.lip != 0) raised[k]++;
                if (c.roofLo != Integer.MIN_VALUE) { sx[k] += x; sz[k] += z; }
                if (roof[i] = c.roofLo != Integer.MIN_VALUE) { roofed[k]++; gap[k][Math.min(11, c.roofLo - c.floorY - 1)]++; count[k]++; }
            }
            for (int k = 0; k < 8; k++) if (count[k] > (k > 5 ? 5 : 12)) best.add(new int[]{count[k], k, x0 + sx[k] / count[k], z0 + sz[k] / count[k]});
            // Depth: how far in from the open a roofed column is, at the block over its floor.
            for (int z = 12; z < n - 12; z++) for (int x = 12; x < n - 12; x++) {
                int i = z * n + x;
                if (!roof[i]) continue;
                int y = lo[i] - 1, d = 12;
                for (int q = 0; q < 8; q++) {
                    int dx = new int[]{1, 1, 0, -1, -1, -1, 0, 1}[q], dz = new int[]{0, 1, 1, 1, 0, -1, -1, -1}[q];
                    for (int s = 1; s < 12; s++) {
                        int j = (z + dz * s) * n + x + dx * s;
                        if (hi[j] < y) { d = Math.min(d, s); break; }
                        if (!roof[j] || lo[j] <= y || fl[j] >= y) break;
                    }
                }
                depth[kind[i]][Math.min(11, d - 1)]++;
            }
        }
        System.out.printf("seed %d: %d land columns; gentle (slope < 0.35) with a rock lip %d of %d%n", seed, land, gentleRoof, gentle);
        for (int k = 0; k < 8; k++) System.out.printf("  %-10s bare %7d, roofed %5d (%s), lip columns %5d, depth 1.. %s, gap 1.. %s%n", ROCK[k], steep[k], roofed[k],
                share(k, roofed[k], steep[k]), raised[k], java.util.Arrays.toString(depth[k]), java.util.Arrays.toString(gap[k]));
        best.sort((p, q) -> q[0] - p[0]);
        int[] shown = new int[8];
        StringBuilder sb = new StringBuilder();
        for (int[] b : best) if (shown[b[1]]++ < 4) sb.append(String.format(" %s %d,%d(%d)", ROCK[b[1]], b[2], b[3], b[0]));
        System.out.println("  most:" + sb);
    }

    /** Roofed share of the bare rock of a kind. River banks and sea cliffs are only told apart where they have a lip, so there is no whole to compare with. */
    static String share(int kind, long roofed, long bare) {
        return kind >= 6 || bare == 0 ? "no share" : String.format("%.2f%%", 100.0 * roofed / bare);
    }

    /** Sampling a chunk's 256 columns as the fill does, without and with overhangs. Each chunk's best of 5 rounds: other work on the PC shows little. */
    static void time(long seed) {
        RiverScan.Source src = new RiverScan.Source(seed, Path.of("build/slopeview-" + seed));
        int chunks = 800;
        long[][] best = new long[2][chunks];
        for (long[] b : best) java.util.Arrays.fill(b, Long.MAX_VALUE);
        boolean[] steep = new boolean[chunks];
        for (int round = 0; round < 5; round++) for (int k = 0; k < chunks; k++) {
            int x0 = (int) (com.earthterrain.gen.core.Simplex.hash01(seed, k, 5) * 16384 - 8192) & -16, z0 = (int) (com.earthterrain.gen.core.Simplex.hash01(seed, k, 6) * 16384 - 8192) & -16;
            for (int o = 0; o < 2; o++) {
                int on = (o + k + round) & 1;
                Overhangs.ENABLED = on == 1;
                long t0 = System.nanoTime();
                ColumnSampler cs = new ColumnSampler(src);
                cs.prepareRivers(x0, z0, x0 + 15, z0 + 15);
                for (int i = 0; i < 256; i++) {
                    ColumnSampler.Column c = new ColumnSampler.Column();
                    cs.sample(x0 + (i & 15), z0 + (i >> 4), c);
                    if (i == 136) steep[k] = c.slope > 0.6;
                }
                best[on][k] = Math.min(best[on][k], System.nanoTime() - t0);
            }
        }
        Overhangs.ENABLED = true;
        for (int s = 0; s < 2; s++) {
            double[] t = new double[2];
            int n = 0;
            for (int k = 0; k < chunks; k++) if (s == 0 || steep[k]) { n++; t[0] += best[0][k] / 1e3; t[1] += best[1][k] / 1e3; }
            System.out.printf("seed %d, %d %schunks: us per chunk without overhangs %.0f, with %.0f (%+.1f%%)%n", seed, n, s == 0 ? "" : "steep ", t[0] / n, t[1] / n, 100 * (t[1] - t[0]) / t[0]);
        }
    }
}
