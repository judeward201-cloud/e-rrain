package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.Falls;
import com.earthterrain.gen.core.RegionMaps;
import com.earthterrain.gen.core.RiverNetwork;
import java.util.ArrayList;
import java.util.List;

/**
 * Lists the waterfalls (G1.9.15.2.1) of regions, with the profile of the first few as drawn in blocks:
 * gradlew runRiverScan --args="--seed 42 --falls rx0,rz0,rx1,rz1[,profiles]"
 */
final class FallScan {
    private FallScan() {}

    /** The drawn blocks along a fall's own direction: {distance from the lip, ground, water top, top of the falling water} per block; MIN_VALUE for none. */
    static List<int[]> profile(RiverScan.Source src, Falls.Fall f, int from, int to) {
        ColumnSampler cs = new ColumnSampler(src);
        List<int[]> out = new ArrayList<>();
        for (int d = from; d <= to; d++) {
            int x = (int) Math.floor(f.x() + f.ux() * d), z = (int) Math.floor(f.z() + f.uz() * d);
            cs.prepareRivers(x, z, x, z);
            ColumnSampler.Column c = new ColumnSampler.Column();
            cs.sample(x, z, c);
            out.add(new int[]{d, c.surfaceY, c.waterTop, c.fallTop});
        }
        return out;
    }

    static List<Falls.Fall> falls(RiverScan.Source src, int rx, int rz) {
        return new ColumnSampler(src).network(src.region(rx, rz)).falls;
    }

    private static boolean stairs(List<Falls.Fall> l, Falls.Fall f) {
        int i = l.indexOf(f) + 1;
        return i < l.size() && l.get(i).step() > 0;
    }

    static void main(RiverScan.Source src, String arg) {
        String[] q = arg.split(",");
        int show = q.length > 4 ? Integer.parseInt(q[4]) : 0, all = 0, stairs = 0, caves = 0;
        for (int rz = Integer.parseInt(q[1]); rz <= Integer.parseInt(q[3]); rz++) {
            for (int rx = Integer.parseInt(q[0]); rx <= Integer.parseInt(q[2]); rx++) {
                RegionMaps m = src.region(rx, rz);
                RiverNetwork net = new ColumnSampler(src).network(m);
                int land = 0, streams = 0;
                for (int c = 0; c < m.n * m.n; c++) {
                    int i = c % m.n - m.margin, j = c / m.n - m.margin;
                    if (i < 0 || j < 0 || i >= m.inner || j >= m.inner) continue;
                    if (m.height[c] > 0) land++;
                    if (net.edgeOfCell[c] >= 0 && !net.plan[net.edgeOfCell[c]]) streams++;
                }
                System.out.printf("region %d,%d: %d falls, land %.1f km2, %d stream cells%n", rx, rz, net.falls.size(), land * 1e-6 * m.cellSize * m.cellSize, streams);
                all += net.falls.size();
                for (int i = 0; i < net.falls.size(); i++) if (net.falls.get(i).step() == 1) stairs++;
                for (Falls.Fall f : net.falls) {
                    System.out.printf("  %s (%.0f,%.0f) y %.0f -> %.0f, drop %.1f, stream half-width %.1f, pool %.1f deep %.1f%n", f.step() == 0 ? "fall" : "  step " + f.step(), f.x(), f.z(), 62 + f.top(), 62 + f.foot(), f.top() - f.foot(), f.halfWidth(), f.pool(), f.poolDepth());
                    FallCaves.Cave cave = FallCaves.of(f, new com.earthterrain.gen.core.RockField(src.noise()));
                    if (cave != null) { caves++; System.out.printf("    cave %.1f deep, %d high, floor y %d%n", cave.depth(), cave.top() - cave.floor(), cave.floor()); }
                    if (f.step() == 0 && !stairs(net.falls, f) || show-- <= 0) continue; // profiles of staircases only
                    StringBuilder sb = new StringBuilder("    dist:ground/water");
                    for (int[] p : profile(src, f, -24, 40)) {
                        if (p[0] < -4 && p[0] % 4 != 0 || p[0] > 12 && p[0] % 4 != 0) continue;
                        sb.append(' ').append(p[0]).append(':').append(p[1]).append('/').append(p[2] == Integer.MIN_VALUE ? "-" : p[2]).append(p[3] == Integer.MIN_VALUE ? "" : "^" + p[3]);
                    }
                    System.out.println(sb);
                }
            }
        }
        System.out.println("falls in all: " + all + ", staircases: " + stairs + ", caves: " + caves);
    }
}
