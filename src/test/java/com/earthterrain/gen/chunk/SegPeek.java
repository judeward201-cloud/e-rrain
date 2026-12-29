package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.*;
import java.io.File;
import java.util.*;

/** Prints the plan path with its levels and the drawn main river segments round a spot, then the region's cells
 * (r: river, L: lake, ~: sea, T: plan river) and its columns (w: water, r: river, ^: under a fall). Args: seed regionsDir x z reach [map half]. */
public final class SegPeek {
    public static void main(String[] a) {
        RiverScan.Source src = new RiverScan.Source(Long.parseLong(a[0]), new File(a[1]).toPath());
        int x = Integer.parseInt(a[2]), z = Integer.parseInt(a[3]), r = Integer.parseInt(a[4]);
        for (ContinentalPlan.Segment s : ContinentalPlan.segmentsNear(src.noise()::plan, x, z, x, z)) {
            StringBuilder b = new StringBuilder();
            double[] p = s.path();
            for (int k = 0; k <= ContinentalPlan.PIECES; k++) if (Math.hypot(p[2 * k] - x, p[2 * k + 1] - z) < r) {
                double l = k == 0 ? 0 : Math.hypot(p[2 * k] - p[2 * k - 2], p[2 * k + 1] - p[2 * k - 1]);
                b.append(String.format("  k%d (%.0f,%.0f) len %.1f lv %.1f hw %.1f%n", k, p[2 * k], p[2 * k + 1], l, s.waterLevelAt(k), s.halfWidth()[k]));
            }
            if (b.length() > 0) System.out.printf("plan %d>%d flow %.0f%n%s", s.id(), s.next(), s.flow(), b);
        }
        int half = a.length > 5 ? Integer.parseInt(a[5]) : 16;
        ColumnSampler cs = new ColumnSampler(src);
        cs.prepareRivers(x, z, x, z);
        int size = src.settings().regionSize();
        RegionMaps m = src.region(Math.floorDiv(x, size), Math.floorDiv(z, size));
        Trunk tr = Trunk.of(m, src.noise());
        RiverNetwork net = cs.network(m);
        int ci = Math.floorDiv(x, m.cellSize), cj = Math.floorDiv(z, m.cellSize), w = r / m.cellSize + 1;
        for (int j = cj - w; j <= cj + w; j++) for (int i = ci - w; i <= ci + w; i++) {
            int li = i - (m.rx * m.inner - m.margin), lj = j - (m.rz * m.inner - m.margin);
            if (li < 0 || lj < 0 || li >= m.n || lj >= m.n) continue;
            int c = lj * m.n + li, rc = m.receiver[c];
            if (!tr.is(c) && net.river[c] == 0 && !m.isLake(c) && m.height[c] > 0) continue;
            System.out.printf("  cell (%d,%d)%s%s%s%s h %.1f flow %.0f -> %s%s%n", (int) ((i + 0.5) * m.cellSize), (int) ((j + 0.5) * m.cellSize), net.river[c] != 0 ? " r" : "", m.isLake(c) ? " L" : "", m.height[c] <= 0 ? " ~" : "",
                    tr.is(c) ? String.format(" T%d lv %.1f next %s", tr.segments.get(tr.segment[c]).id(), tr.level[c], tr.next[c] == rc ? "same" : tr.next[c] < 0 ? "none" : "OTHER") : "", m.height[c], m.flow[c],
                    rc < 0 ? "none" : (m.globalI(rc) - i) + "," + (m.globalJ(rc) - j), net.edgeOfCell[c] < 0 ? " no edge" : "");
        }
        Set<String> seen = new LinkedHashSet<>();
        for (int bz = z - r; bz < z + r; bz += 16) for (int bx = x - r; bx < x + r; bx += 16) {
            cs.prepareRivers(bx, bz, bx + 15, bz + 15);
            for (double[] g : cs.debugSegments()) if (Math.hypot(g[0] - x, g[1] - z) < r)
                seen.add(String.format("  drawn kind %.0f (%.1f,%.1f)->(%.1f,%.1f) len %.1f lv %.1f->%.1f hw %.1f->%.1f", g[8], g[0], g[1], g[2], g[3], Math.hypot(g[2] - g[0], g[3] - g[1]), g[4], g[5], g[6], g[7]));
        }
        seen.stream().sorted(Comparator.comparingDouble(q -> -Double.parseDouble(q.replaceAll(".* lv ([-\\d.]+)->.*", "$1")))).forEach(System.out::println);
        ColumnSampler.Column c = new ColumnSampler.Column();
        for (int dz = -half; dz <= half; dz++) {
            StringBuilder b = new StringBuilder(String.format("%6d ", z + dz));
            for (int dx = -half; dx <= half; dx++) {
                cs.prepareRivers(x + dx, z + dz, x + dx, z + dz);
                cs.sample(x + dx, z + dz, c);
                b.append(c.waterTop > c.surfaceY ? String.format(" %3d%s", c.waterTop, c.fallTop != Integer.MIN_VALUE ? "^" : c.river ? "r" : "w") : String.format(" %3d ", c.surfaceY));
            }
            System.out.println(b);
        }
    }
}
