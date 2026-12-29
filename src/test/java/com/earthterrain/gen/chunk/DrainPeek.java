package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.RegionMaps;

/** Where the water of a cell goes in the maps of two regions that both have it: ground, water level, flow (G1.5.5.3). Args: seed rx,rz rx,rz x,z ... */
public final class DrainPeek {
    public static void main(String[] a) {
        RiverScan.Source src = new RiverScan.Source(Long.parseLong(a[0]), null);
        for (int k = 3; k < a.length; k++) for (int m = 1; m < 3; m++) {
            String[] q = a[m].split(","), p = a[k].split(",");
            RegionMaps r = src.region(Integer.parseInt(q[0]), Integer.parseInt(q[1]));
            int cs = r.cellSize, gi = Math.floorDiv(Integer.parseInt(p[0]), cs), gj = Math.floorDiv(Integer.parseInt(p[1]), cs);
            int i = gi - r.rx * r.inner + r.margin, j = gj - r.rz * r.inner + r.margin;
            StringBuilder b = new StringBuilder("from " + a[k] + " in region " + a[m] + ":");
            if (i < 0 || j < 0 || i >= r.n || j >= r.n) { System.out.println(b + " not in its grid"); continue; }
            for (int c = j * r.n + i, n = 0; c >= 0 && n < 90; n++) {
                b.append(String.format("%n  %d,%d h %.0f%s flow %.0f%s own %d,%d", r.globalI(c) * cs, r.globalJ(c) * cs, r.height[c], r.isLake(c) ? String.format(" lake %.1f", r.lakeSurface[c]) : "",
                        r.flow[c], r.river[c] != 0 ? " river" : "", Math.floorDiv(r.globalI(c), r.inner), Math.floorDiv(r.globalJ(c), r.inner)));
                if (r.height[c] <= 0 || r.receiver[c] == c) break;
                c = r.receiver[c];
            }
            System.out.println(b);
        }
    }
}
