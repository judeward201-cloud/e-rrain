package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.RegionMaps;
import com.earthterrain.gen.core.RiverNetwork;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

/**
 * Rivers in slots far below the ground around them (G1.5.5.17), over many windows: the share of river columns (every 2nd block)
 * whose water lies more than 20 blocks below the smooth ground.
 * java ... IncisionScan --seed 42 [--coast|--high] rx,rz ...     all windows of SIDE blocks on steep coasts (or in high mountains) with a river
 * java ... IncisionScan --seed 42 x0,z0,x1,z1 ...                these windows
 */
public final class IncisionScan {
    static final int SIDE = 192;

    record Window(int x0, int z0, int x1, int z1) {}

    /** river: river columns seen, deep: those over 20 below the ground, lowest: lowest water (sea is 0), dx, dz: a deep column. */
    record Count(int river, int deep, int lowest, int dx, int dz) {
        double share() { return river == 0 ? 0 : (double) deep / river; }
        Count plus(Count o) { return new Count(river + o.river, deep + o.deep, Math.min(lowest, o.lowest), deep > 0 ? dx : o.dx, deep > 0 ? dz : o.dz); }
    }

    static final Count NONE = new Count(0, 0, Integer.MAX_VALUE, 0, 0);

    static Count count(RiverScan.Source src, Window w) {
        ColumnSampler cs = new ColumnSampler(src);
        ColumnSampler.Column col = new ColumnSampler.Column();
        int river = 0, deep = 0, lowest = Integer.MAX_VALUE, dx = 0, dz = 0;
        for (int bz = w.z0; bz < w.z1; bz += 64) for (int bx = w.x0; bx < w.x1; bx += 64) {
            cs.prepareRivers(bx, bz, bx + 63, bz + 63);
            for (int z = bz; z < bz + 64; z += 2) for (int x = bx; x < bx + 64; x += 2) {
                cs.sample(x, z, col);
                if (!col.river) continue;
                river++;
                lowest = Math.min(lowest, col.waterTop - 62);
                if (cs.smoothGround(x + 0.5, z + 0.5) - (col.waterTop - 62) > 20) { deep++; dx = x; dz = z; }
            }
        }
        return new Count(river, deep, lowest, dx, dz);
    }

    /** COAST: a river, the sea, and ground 40 or more up. HIGH: a river on ground 400 up. LOW: a river on land with less than 40 of relief. LAKE: a lake. */
    enum Where { COAST, HIGH, LOW, LAKE }

    /** All windows of a region of that kind. */
    static List<Window> windows(RiverScan.Source src, int rx, int rz, Where where) {
        RegionMaps r = src.region(rx, rz);
        RiverNetwork net = new ColumnSampler(src).network(r);
        TreeMap<Integer, float[]> at = new TreeMap<>();
        int per = SIDE / r.cellSize, across = r.inner / per;
        for (int j = 0; j < across * per; j++) for (int i = 0; i < across * per; i++) {
            int c = r.index(rx * r.inner + i, rz * r.inner + j);
            float[] f = at.computeIfAbsent(j / per * across + i / per, k -> new float[]{Float.MAX_VALUE, -Float.MAX_VALUE, 0, 0});
            f[0] = Math.min(f[0], r.height[c]);
            f[1] = Math.max(f[1], r.height[c]);
            if (net.edgeOfCell[c] >= 0) f[2]++;
            if (r.isLake(c)) f[3]++;
        }
        List<Window> out = new ArrayList<>();
        at.forEach((k, f) -> {
            boolean river = f[2] > 0;
            if (!switch (where) {
                case COAST -> river && f[0] <= 0 && f[1] >= 40;
                case HIGH -> river && f[0] >= 400;
                case LOW -> river && f[0] > 2 && f[1] - f[0] < 40;
                case LAKE -> f[3] >= 4;
            }) return;
            int x = rx * r.inner * r.cellSize + k % across * SIDE, z = rz * r.inner * r.cellSize + k / across * SIDE;
            out.add(new Window(x, z, x + SIDE, z + SIDE));
        });
        return out;
    }

    /** At most {@code n} of the windows, spread evenly: a river test sums over these, so one stream that moves doesn't decide it. */
    static List<Window> some(RiverScan.Source src, int rx, int rz, Where where, int n) {
        List<Window> all = windows(src, rx, rz, where), out = new ArrayList<>();
        for (int i = 0; i < Math.min(n, all.size()); i++) out.add(all.get(i * all.size() / Math.min(n, all.size())));
        return out;
    }

    public static void main(String[] args) {
        long seed = 8675309;
        Where where = Where.COAST;
        List<String> rest = new ArrayList<>();
        for (int a = 0; a < args.length; a++) switch (args[a]) {
            case "--seed" -> seed = Long.parseLong(args[++a]);
            case "--coast" -> where = Where.COAST;
            case "--high" -> where = Where.HIGH;
            default -> rest.add(args[a]);
        }
        RiverScan.Source src = new RiverScan.Source(seed, null);
        for (String s : rest) {
            String[] p = s.split(",");
            int[] v = new int[p.length];
            for (int i = 0; i < v.length; i++) v[i] = Integer.parseInt(p[i]);
            List<Window> ws = v.length == 4 ? List.of(new Window(v[0], v[1], v[2], v[3])) : windows(src, v[0], v[1], where);
            Count all = NONE;
            int over = 0;
            for (Window w : ws) {
                Count c = count(src, w);
                all = all.plus(c);
                if (c.share() > 0.2) over++;
                if (v.length == 4 || c.deep > 0) System.out.printf("  %d %s river %d deep %d (%.0f%%) lowest %d e.g. %d,%d%n", seed, w, c.river, c.deep, 100 * c.share(), c.lowest, c.dx, c.dz);
            }
            System.out.printf("SUM %d %s %s windows %d over20%% %d river %d deep %d (%.1f%%) lowest %d%n", seed, s, where, ws.size(), over, all.river, all.deep, 100 * all.share(), all.lowest);
        }
    }
}
