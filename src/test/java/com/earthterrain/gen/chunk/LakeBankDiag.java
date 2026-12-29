package com.earthterrain.gen.chunk;

/**
 * Diagnostic for lake banks (G1.9.31, G1.5.5.19). Args: seed, then x0 z0 x1 z1 per area. Counts, with small relief off:
 * face = dry ground steps of 5+ blocks within 12 blocks of lake water; side = river columns with lake water 2+ blocks
 * higher within 8 blocks; step = river water right beside lake water 2+ higher. With -Dmap=1 a map of every column
 * (height above the lowest, base 36; L lake, r river).
 * Run: gradlew runBiomeAudit -PauditMain=com.earthterrain.gen.chunk.LakeBankDiag --args="seed x0 z0 x1 z1"
 */
public class LakeBankDiag {
    static int[] scan(RiverScan.Source src, int x0, int z0, int x1, int z1, boolean map, int show) {
        return scan(src, x0, z0, x1, z1, map, show, true);
    }

    /** As above; {@code rule} false: the rim outside a lake stays at its level beside a lower river, as before G1.9.31. */
    static int[] scan(RiverScan.Source src, int x0, int z0, int x1, int z1, boolean map, int show, boolean rule) {
        ColumnSampler cs = new ColumnSampler(src);
        cs.rimBank = rule;
        cs.smallRelief = false;
        ColumnSampler.Column c = new ColumnSampler.Column();
        int w = x1 - x0, h = z1 - z0;
        int[] top = new int[w * h], kind = new int[w * h];
        int min = Integer.MAX_VALUE;
        for (int bz = 0; bz < h; bz += 16) for (int bx = 0; bx < w; bx += 16) {
          cs.prepareRivers(x0 + bx, z0 + bz, x0 + bx + 15, z0 + bz + 15);
          for (int z = bz; z < Math.min(h, bz + 16); z++) for (int x = bx; x < Math.min(w, bx + 16); x++) {
            cs.sample(x0 + x, z0 + z, c);
            boolean wet = c.waterTop != Integer.MIN_VALUE && c.waterTop > c.surfaceY;
            int i = z * w + x;
            top[i] = wet ? c.waterTop : c.surfaceY;
            kind[i] = wet ? c.lake ? 2 : c.river ? 1 : 3 : 0;
            min = Math.min(min, top[i]);
          }
        }
        int lakes = 0; for (int k : kind) if (k == 2) lakes++;
        int[] n = new int[3], shown = new int[3];
        int[][] last = new int[3][2];
        for (int z = 0; z < h; z++) for (int x = 0; x < w; x++) {
            int i = z * w + x;
            int face = 0, side = 0, step = 0;
            if (kind[i] == 0) {
                for (int s : new int[] {1, w}) {
                    if (s == 1 && x + 1 >= w || s == w && z + 1 >= h) continue;
                    if (kind[i + s] == 0 && Math.abs(top[i] - top[i + s]) >= 5 && near(kind, w, h, x, z, 12, top, Integer.MIN_VALUE)) face = Math.abs(top[i] - top[i + s]);
                }
            } else if (kind[i] == 1) {
                if (near(kind, w, h, x, z, 8, top, top[i] + 2)) side = 1;
                if (near(kind, w, h, x, z, 1, top, top[i] + 2)) step = 1;
            }
            int[] v = {face, side, step};
            for (int k = 0; k < 3; k++) if (v[k] > 0) {
                n[k]++;
                if (shown[k] < show && Math.abs(last[k][0] - x) + Math.abs(last[k][1] - z) > 40) {
                    shown[k]++; last[k] = new int[] {x, z};
                    System.out.println("  " + new String[] {"face", "side", "step"}[k] + " " + (x0 + x) + "," + (z0 + z) + " y " + top[i] + (k == 0 ? " by " + face : ""));
                }
            }
        }
        if (map) for (int z = 0; z < h; z++) {
            StringBuilder b = new StringBuilder();
            for (int x = 0; x < w; x++) { int i = z * w + x; b.append(kind[i] == 2 ? 'L' : kind[i] == 1 ? 'r' : kind[i] == 3 ? 's' : Character.forDigit(Math.min(35, top[i] - min), 36)); }
            System.out.println(String.format("%6d ", z0 + z) + b);
        }
        System.out.println(x0 + "," + z0 + " min " + min + " face " + n[0] + " side " + n[1] + " step " + n[2] + " lake " + lakes + " of " + w * h);
        return new int[] {n[0], n[1], n[2], lakes};
    }

    /** Lake water at least {@code from} high within d blocks. */
    private static boolean near(int[] kind, int w, int h, int x, int z, int d, int[] top, int from) {
        for (int b = Math.max(0, z - d); b <= Math.min(h - 1, z + d); b++) for (int a = Math.max(0, x - d); a <= Math.min(w - 1, x + d); a++)
            if (kind[b * w + a] == 2 && top[b * w + a] >= from) return true;
        return false;
    }

    public static void main(String[] a) {
        long seed = Long.parseLong(a[0].trim());
        RiverScan.Source src = new RiverScan.Source(seed, null);
        for (int i = 1; i + 3 < a.length; i += 4)
            scan(src, Integer.parseInt(a[i]), Integer.parseInt(a[i + 1]), Integer.parseInt(a[i + 2]), Integer.parseInt(a[i + 3]), System.getProperty("map") != null, 4);
    }
}
