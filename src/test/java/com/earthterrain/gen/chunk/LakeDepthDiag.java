package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.LakeBeds;

/**
 * Lake depths without and with {@link LakeBeds} (G1.9.32). Args: seed, then x0 z0 x1 z1 per area.
 * "find" as second argument: the widest points of the lakes in 4 x 4 regions, shallow ones (map bed under 8 deep) only.
 * Run: gradlew runBiomeAudit -PauditMain=com.earthterrain.gen.chunk.LakeDepthDiag --args="seed x0 z0 x1 z1"
 */
public final class LakeDepthDiag {
    /** {lake columns, mean depth x 10, deepest, most the bed steps between neighbours, columns whose water or biome the beds change}. */
    static int[] scan(RiverScan.Source src, int x0, int z0, int x1, int z1, boolean print) {
        int w = x1 - x0, h = z1 - z0;
        int[][] bed = new int[2][w * h], top = new int[2][w * h], kind = new int[2][w * h];
        int[][] out = new int[2][5];
        for (int v = 0; v < 2; v++) {
            LakeBeds.ENABLED = v == 1;
            ColumnSampler cs = new ColumnSampler(src);
            ColumnSampler.Column c = new ColumnSampler.Column();
            for (int bz = 0; bz < h; bz += 16) for (int bx = 0; bx < w; bx += 16) {
                cs.prepareRivers(x0 + bx, z0 + bz, x0 + bx + 15, z0 + bz + 15);
                for (int z = bz; z < Math.min(h, bz + 16); z++) for (int x = bx; x < Math.min(w, bx + 16); x++) {
                    cs.sample(x0 + x, z0 + z, c);
                    int i = z * w + x;
                    bed[v][i] = c.surfaceY;
                    top[v][i] = c.waterTop;
                    kind[v][i] = c.biome.ordinal() * 4 + (c.lake ? 2 : 0) + (c.river ? 1 : 0);
                }
            }
            long sum = 0;
            int sx = 0, sz = 0;
            for (int i = 0; i < w * h; i++) {
                if (v == 1 && (top[0][i] != top[1][i] || kind[0][i] != kind[1][i] || top[0][i] == Integer.MIN_VALUE && bed[0][i] != bed[1][i])) out[1][4]++;
                if ((kind[v][i] & 2) == 0 || top[v][i] <= bed[v][i]) continue;
                int d = top[v][i] - bed[v][i];
                out[v][0]++;
                sum += d;
                out[v][2] = Math.max(out[v][2], d);
                for (int s : new int[]{1, w}) {
                    if (s == 1 ? i % w == w - 1 : i + w >= w * h) continue;
                    int st = Math.abs(bed[v][i] - bed[v][i + s]);
                    if (top[v][i + s] != Integer.MIN_VALUE && st > out[v][3]) { out[v][3] = st; sx = x0 + i % w; sz = z0 + i / w; }
                }
            }
            out[v][1] = out[v][0] == 0 ? 0 : (int) (10 * sum / out[v][0]);
            if (print) System.out.printf("%d,%d %s: lake %d, mean %.1f, deepest %d, bed step %d at %d,%d%s%n", x0, z0, v == 0 ? "before" : "now", out[v][0], out[v][1] / 10.0,
                    out[v][2], out[v][3], sx, sz, v == 0 ? "" : ", water or biome changed " + out[v][4]);
        }
        if (print) for (int z = 0; z < h; z += 40) {
            StringBuilder b = new StringBuilder();
            for (int x = 0; x < w; x += 20) {
                int i = z * w + x;
                b.append(top[1][i] == Integer.MIN_VALUE ? "  ." : (kind[1][i] & 2) == 0 ? "  ~" : String.format("%3d", top[1][i] - bed[1][i]));
            }
            if (b.toString().matches(".*\\d.*")) System.out.println(b);
        }
        return out[1];
    }

    public static void main(String[] a) {
        RiverScan.Source src = new RiverScan.Source(Long.parseLong(a[0].trim()), null);
        if (a[1].equals("find")) { find(src); return; }
        for (int i = 1; i + 3 < a.length; i += 4) scan(src, Integer.parseInt(a[i]), Integer.parseInt(a[i + 1]), Integer.parseInt(a[i + 2]), Integer.parseInt(a[i + 3]), true);
    }

    private static void find(RiverScan.Source src) {
        ColumnSampler cs = new ColumnSampler(src);
        for (int rz = -2; rz < 2; rz++) for (int rx = -2; rx < 2; rx++) {
            com.earthterrain.gen.core.RegionMaps r = src.region(rx, rz);
            double widest = 0;
            int at = -1;
            for (int j = 30; j < r.inner - 30; j++) for (int i = 30; i < r.inner - 30; i++) {
                int c = (j + r.margin) * r.n + i + r.margin;
                if (!r.isLake(c) || cs.lakes(r)[c] - r.height[c] > 8) continue;
                double d = LakeBeds.shore((gi, gj) -> { int q = r.index(gi, gj); return r.isLake(q) && r.height[q] < cs.lakes(r)[q] - 0.75; }, r.globalI(c), r.globalJ(c), r.cellSize);
                if (d > widest) { widest = d; at = c; }
            }
            if (widest < 130) continue;
            int x = r.globalI(at) * 32 + 16, z = r.globalJ(at) * 32 + 16;
            System.out.printf("shallow lake %.0f from the shore%n", widest);
            scan(src, x - 150, z - 150, x + 150, z + 150, true);
        }
    }
}
