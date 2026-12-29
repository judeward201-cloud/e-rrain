package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.*;
import java.util.*;

/** Counts tiny land patches left in the region maps themselves (inner area), by biome. */
public final class MapPatchPeek {
    public static void main(String[] a) {
        ColumnSampler cs = new ColumnSampler(new RiverScan.Source(Long.parseLong(a[0]), null));
        Map<String, Integer> cnt = new TreeMap<>();
        for (int rz = -1; rz <= 0; rz++) for (int rx = -1; rx <= 0; rx++) {
            RegionMaps m = cs.region(rx, rz);
            int n = m.n, mg = m.margin;
            int[] comp = new int[n * n]; Arrays.fill(comp, -1); int[] q = new int[n * n];
            for (int s = 0; s < n * n; s++) {
                if (comp[s] >= 0) continue;
                byte b = m.biome[s]; int head = 0, tail = 0; q[tail++] = s; comp[s] = 1; boolean inner = true, edge = false;
                while (head < tail) {
                    int c = q[head++], i = c % n, j = c / n;
                    if (i == 0 || j == 0 || i == n - 1 || j == n - 1) edge = true;
                    int[] nb = {i > 0 ? c - 1 : -1, i < n - 1 ? c + 1 : -1, j > 0 ? c - n : -1, j < n - 1 ? c + n : -1};
                    for (int o : nb) if (o >= 0 && comp[o] < 0 && m.biome[o] == b) { comp[o] = 1; q[tail++] = o; }
                }
                int i0 = s % n, j0 = s / n;
                if (i0 < mg || j0 < mg || i0 >= n - mg || j0 >= n - mg) inner = false;
                BiomeId id = BiomeId.byId(b);
                if (!inner || edge || !Biomes.isLand(id) || tail >= 49) continue;
                boolean water = true;
                for (int t = 0; t < tail; t++) { int c = q[t]; for (int o : new int[]{c - 1, c + 1, c - n, c + n}) { BiomeId ob = BiomeId.byId(m.biome[o]); if (ob != id && Biomes.isLand(ob)) water = false; } }
                if (water) continue;
                if (tail < 8 && cnt.getOrDefault("ex" + id, 0) == 0) { cnt.put("ex" + id, 1); System.out.println(id + " at " + m.globalI(s) * m.cellSize + "," + m.globalJ(s) * m.cellSize); }
                cnt.merge(id + (tail < 8 ? "<8" : "<49"), 1, Integer::sum);
            }
            System.out.println("region " + rx + "," + rz + " n " + n + " margin " + mg + " cell " + m.cellSize);
        }
        System.out.println(cnt);
    }
}
