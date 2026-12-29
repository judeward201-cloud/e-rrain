package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.RegionMaps;
import com.earthterrain.gen.core.RiverNetwork;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;

/**
 * Checks and picks the areas of tools/riverscan-areas.txt from the region maps (no columns), G1.9.12. Args: areas file, regions
 * folder, optional group (default low). Prints the ground of every area of the group, and from all regions the scan uses
 * anyway (so a new area costs no new region) the lowland squares of 500 with the most plan river, that no listed area overlaps.
 */
public final class AreaPick {
    /** An area counts as lowland up to this height range (blocks) and mean slope. */
    static final double FLAT_RANGE = 40, FLAT_SLOPE = 0.06;

    /** Side of a square in blocks, and the plan river cells it needs to be worth a scan. */
    static final int SIDE = 500, RIVER_CELLS = 12;

    /** The lowland squares of a region with a plan river and no sea, on a grid of 256, the most river first. */
    static List<Ground> low(RiverScan.Source src, int rx, int rz) {
        RegionMaps m = src.region(rx, rz);
        boolean[] plan = planCells(src, m);
        List<Ground> out = new ArrayList<>();
        int size = m.inner * m.cellSize;
        for (int sz = 0; sz + SIDE <= size; sz += 256) for (int sx = 0; sx + SIDE <= size; sx += 256) {
            Ground g = ground(m, plan, rx * size + sx, rz * size + sz);
            if (g.low() && g.plan >= RIVER_CELLS && g.sea == 0) out.add(g);
        }
        out.sort(Comparator.comparingInt((Ground g) -> -g.plan));
        return out;
    }

    record Ground(int x, int z, double min, double mean, double max, double slope, int plan, int lake, int sea, int cells) {
        boolean low() { return max - min <= FLAT_RANGE && slope <= FLAT_SLOPE; }

        @Override public String toString() {
            return String.format(Locale.ROOT, "%d %d %d %d height %.0f/%.0f/%.0f range %.0f slope %.3f, plan river cells %d, lake %d, sea %d of %d%s",
                    x, z, x + 500, z + 500, min, mean, max, max - min, slope, plan, lake, sea, cells, low() ? "  LOW" : "");
        }
    }

    static boolean[] planCells(RiverScan.Source src, RegionMaps m) {
        RiverNetwork net = new ColumnSampler(src).network(m);
        boolean[] plan = new boolean[m.n * m.n];
        for (int e = 0; e < net.edges(); e++) if (net.plan[e]) plan[net.cellOfEdge[e]] = true;
        return plan;
    }

    /** The square of 500 at x, z; it may reach into the region's margin. */
    static Ground ground(RegionMaps m, boolean[] plan, int x, int z) {
        double min = 1e9, max = -1e9, sum = 0, slope = 0;
        int p = 0, lake = 0, sea = 0, k = 0;
        for (int gj = Math.floorDiv(z, m.cellSize); gj <= Math.floorDiv(z + 499, m.cellSize); gj++) for (int gi = Math.floorDiv(x, m.cellSize); gi <= Math.floorDiv(x + 499, m.cellSize); gi++) {
            int c = m.index(gi, gj);
            double h = m.height[c];
            k++;
            if (h <= 0) sea++;
            if (m.isLake(c)) lake++;
            if (plan[c]) p++;
            min = Math.min(min, h); max = Math.max(max, h); sum += h;
            slope += Math.hypot(m.height[c + 1] - m.height[c - 1], m.height[c + m.n] - m.height[c - m.n]) / (2 * m.cellSize);
        }
        return new Ground(x, z, min, sum / k, max, slope / k, p, lake, sea, k);
    }

    public static void main(String[] a) throws Exception {
        String group = a.length > 2 ? a[2] : "low";
        TreeSet<Long> seeds = new TreeSet<>();
        List<String[]> rows = new ArrayList<>();
        for (String l : Files.readAllLines(Path.of(a[0]))) if (!l.isBlank() && !l.startsWith("#")) rows.add(l.trim().split("\\s+"));
        for (String[] r : rows) if (r[0].equals(group)) seeds.add(Long.parseLong(r[1]));
        for (long seed : seeds) {
            RiverScan.Source src = new RiverScan.Source(seed, Path.of(a[1], Long.toString(seed)));
            TreeSet<String> done = new TreeSet<>();
            List<Ground> found = new ArrayList<>();
            System.out.println("AREAS " + group + " seed " + seed);
            for (String[] r : rows) {
                if (Long.parseLong(r[1]) != seed) continue;
                int x = Integer.parseInt(r[2]), z = Integer.parseInt(r[3]), rx = Math.floorDiv(x + 250, 8192), rz = Math.floorDiv(z + 250, 8192);
                RegionMaps m = src.region(rx, rz);
                boolean[] plan = planCells(src, m);
                if (r[0].equals(group)) System.out.println("  now  " + ground(m, plan, x, z));
                if (!done.add(rx + "," + rz)) continue;
                found.addAll(low(src, rx, rz));
            }
            found.sort(Comparator.comparingInt((Ground g) -> -g.plan));
            List<Ground> kept = new ArrayList<>();
            for (Ground g : found) {
                boolean clash = kept.stream().anyMatch(o -> Math.abs(o.x - g.x) < 1000 && Math.abs(o.z - g.z) < 1000);
                for (String[] r : rows) if (Long.parseLong(r[1]) == seed && Math.abs(Integer.parseInt(r[2]) - g.x) < 500 && Math.abs(Integer.parseInt(r[3]) - g.z) < 500) clash = true;
                if (!clash && kept.size() < 24) kept.add(g);
            }
            for (Ground g : kept) System.out.println("  pick " + g);
        }
    }
}
