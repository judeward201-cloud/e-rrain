package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.*;

/**
 * Finds lakes for LakeBankTest from the region maps (no columns): rivers well below or above a lake within 3 cells, and lakes at a region
 * border with a river leaving over it. Args: seed, then rx rz per region. Confirm with {@link LakeBankDiag}.
 */
public final class LakeSpots {
    public static void main(String[] a) {
        RiverScan.Source src = new RiverScan.Source(Long.parseLong(a[0]), null);
        for (int q = 1; q + 1 < a.length; q += 2) {
            RegionMaps m = src.region(Integer.parseInt(a[q]), Integer.parseInt(a[q + 1]));
            RiverNetwork net = new ColumnSampler(src).network(m);
            int kp = RiverNetwork.PIECES + 1, lo = m.margin, hi = m.n - m.margin;
            int[] shown = new int[3], last = {-99999, -99999, -99999};
            for (int e = 0; e < net.edges(); e++) {
                int c = net.cellOfEdge[e], i = c % m.n, j = c / m.n;
                if (i < lo || j < lo || i >= hi || j >= hi) continue;
                double lv = net.level[e * kp];
                double x = m.originX + (i + 0.5) * m.cellSize, z = m.originZ + (j + 0.5) * m.cellSize;
                int near = 0;
                double lake = 0;
                for (int dj = -3; dj <= 3; dj++) for (int di = -3; di <= 3; di++) {
                    int o = (j + dj) * m.n + i + di;
                    if (m.isLake(o)) { near++; lake = m.lakeSurface[o]; }
                }
                if (near < 5) continue;
                boolean border = Math.min(Math.min(i - lo, hi - 1 - i), Math.min(j - lo, hi - 1 - j)) < 2;
                int r = m.receiver[c], kind = !m.isLake(c) && lake - lv >= 5 ? 0 : !m.isLake(c) && net.plan[e] && lv - lake >= 2 ? 1
                        : border && m.isLake(c) && r >= 0 && !m.isLake(r) ? 2 : -1;
                if (kind < 0 || shown[kind] >= 6 || Math.abs(last[kind] - (int) (x + z)) < 150) continue;
                shown[kind]++;
                last[kind] = (int) (x + z);
                System.out.printf("%s %s (%.0f,%.0f) river %.1f lake %.1f, %d lake cells near, plan %b%n", a[0], new String[]{"BELOW", "ABOVE", "BORDER"}[kind], x, z, lv, lake, near, net.plan[e]);
            }
        }
    }
}
