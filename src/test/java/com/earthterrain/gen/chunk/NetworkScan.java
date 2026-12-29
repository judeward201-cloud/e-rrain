package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.ContinentalPlan;
import com.earthterrain.gen.core.RegionMaps;
import com.earthterrain.gen.core.RiverNetwork;
import java.util.List;

/**
 * Counts region rivers drawn beside a plan river instead of joining it (G1.5.5.2): blocks of river running the same way
 * (within 35 degrees) within {@link #NEAR} blocks of a plan river's path. Args: seed rx,rz ...
 */
public final class NetworkScan {
    static final double NEAR = 90;

    static boolean LIST = Boolean.getBoolean("list");

    /** {blocks of region river beside a plan river, blocks of plan river over land, blocks of region river drawn}. */
    static double[] beside(RiverScan.Source src, int rx, int rz) {
        RegionMaps m = src.region(rx, rz);
        ColumnSampler cs = new ColumnSampler(src);
        RiverNetwork net = cs.network(m);
        double x0 = (double) rx * m.inner * m.cellSize, z0 = (double) rz * m.inner * m.cellSize, size = m.inner * m.cellSize;
        List<ContinentalPlan.Segment> segs = ContinentalPlan.segmentsNear(src.noise()::plan, x0, z0, x0 + size, z0 + size);
        double[] out = new double[3];
        for (ContinentalPlan.Segment s : segs) {
            double[] p = s.path();
            for (int k = 0; k < ContinentalPlan.PIECES; k++) {
                if (p[2 * k] < x0 || p[2 * k] >= x0 + size || p[2 * k + 1] < z0 || p[2 * k + 1] >= z0 + size || cs.smoothGround(p[2 * k], p[2 * k + 1]) <= 0) continue;
                out[1] += Math.hypot(p[2 * k + 2] - p[2 * k], p[2 * k + 3] - p[2 * k + 1]);
            }
        }
        int kp = RiverNetwork.PIECES + 1;
        for (int e = 0; e < net.edges(); e++) {
            if (net.plan[e]) continue;
            int o = e * 2 * kp, q = o + 2 * RiverNetwork.PIECES;
            double ax = net.path[o], az = net.path[o + 1], dx = net.path[q] - ax, dz = net.path[q + 1] - az, l = Math.hypot(dx, dz);
            double mx = ax + dx / 2, mz = az + dz / 2;
            if (mx < x0 || mx >= x0 + size || mz < z0 || mz >= z0 + size || l < 1) continue;
            out[2] += l;
            boolean near = false;
            for (ContinentalPlan.Segment s : segs) {
                double[] p = s.path();
                for (int k = 0; k < ContinentalPlan.PIECES && !near; k += 4) {
                    double sx = p[2 * k + 8] - p[2 * k], sz = p[2 * k + 9] - p[2 * k + 1], sl = Math.hypot(sx, sz);
                    double t = Math.max(0, Math.min(1, ((mx - p[2 * k]) * sx + (mz - p[2 * k + 1]) * sz) / (sl * sl)));
                    near = Math.hypot(p[2 * k] + sx * t - mx, p[2 * k + 1] + sz * t - mz) < NEAR && (sx * dx + sz * dz) / (sl * l) > Math.cos(Math.toRadians(35));
                }
                if (near) break;
            }
            if (near) { out[0] += l; if (LIST) System.out.printf("  beside (%.0f,%.0f) level %.0f flow %.0f%n", mx, mz, net.level[e * kp], m.flow[net.cellOfEdge[e]]); }
        }
        return out;
    }

    public static void main(String[] args) {
        RiverScan.Source src = new RiverScan.Source(Long.parseLong(args[0]), null);
        for (int a = 1; a < args.length; a++) {
            String[] q = args[a].split(",");
            double[] b = beside(src, Integer.parseInt(q[0]), Integer.parseInt(q[1]));
            System.out.printf("region %s: region river beside a plan river %.0f blocks (%.0f%% of %.0f blocks of plan river); %.0f blocks of region river drawn%n",
                    args[a], b[0], 100 * b[0] / Math.max(1, b[1]), b[1], b[2]);
        }
    }
}
