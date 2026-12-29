package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.*;
import java.util.List;

/** Diagnostic (G1.5.5.2.3): plan river length vs the length drawn as trunk edges, and trunk cells that have no edge. Args: seed x z (block). */
public final class TrunkDiag {
    public static void main(String[] a) {
        RiverScan.Source src = new RiverScan.Source(Long.parseLong(a[0]), null);
        RegionMaps m0 = src.region(0, 0);
        int size = m0.inner * m0.cellSize;
        for (int q = 1; q + 1 < a.length; q += 2) {
            int rx = Math.floorDiv(Integer.parseInt(a[q]), size), rz = Math.floorDiv(Integer.parseInt(a[q + 1]), size);
            RegionMaps m = src.region(rx, rz);
            ColumnSampler cs = new ColumnSampler(src);
            RiverNetwork net = cs.network(m);
            Trunk tr = Trunk.of(m, src.noise());
            double x0 = (double) rx * size, z0 = (double) rz * size;
            List<ContinentalPlan.Segment> segs = ContinentalPlan.segmentsNear(src.noise()::plan, x0, z0, x0 + size, z0 + size);
            double planLen = 0, planHw = 0;
            for (ContinentalPlan.Segment s : segs) {
                double[] p = s.path();
                for (int k = 0; k < ContinentalPlan.PIECES; k++) {
                    if (p[2 * k] < x0 || p[2 * k] >= x0 + size || p[2 * k + 1] < z0 || p[2 * k + 1] >= z0 + size || cs.smoothGround(p[2 * k], p[2 * k + 1]) <= 0) continue;
                    { int ci = (int) Math.floor((p[2 * k] - m.originX) / m.cellSize), cj = (int) Math.floor((p[2 * k + 1] - m.originZ) / m.cellSize), cc = cj * m.n + ci; if (!(m.river[cc] != 0 && m.height[cc] > 0 && m.receiver[cc] >= 0)) continue; }
                    double l = Math.hypot(p[2 * k + 2] - p[2 * k], p[2 * k + 3] - p[2 * k + 1]);
                    planLen += l; planHw += l * s.halfWidth()[k];
                }
            }
            int kp = RiverNetwork.PIECES + 1;
            double edgeLen = 0, edgeHw = 0, chord = 0;
            int planEdges = 0, thin = 0; double trHw = 0, endHw = 0;
            for (int e = 0; e < net.edges(); e++) {
                if (!net.plan[e]) continue;
                int o = e * 2 * kp;
                double mx = 0, mz = 0, len = 0;
                for (int k = 0; k < RiverNetwork.PIECES; k++) len += Math.hypot(net.path[o + 2 * k + 2] - net.path[o + 2 * k], net.path[o + 2 * k + 3] - net.path[o + 2 * k + 1]);
                mx = net.path[o + RiverNetwork.PIECES]; mz = net.path[o + RiverNetwork.PIECES + 1];
                if (mx < x0 || mx >= x0 + size || mz < z0 || mz >= z0 + size) continue;
                if (net.halfWidth[2 * e] < 0.5 * tr.halfWidth(net.cellOfEdge[e])) { thin++; if (thin <= 5) System.out.printf("  thin edge cell %d (%.0f,%.0f) hw %.1f vs plan %.1f, trunk.next %d recv %d%n", net.cellOfEdge[e], mx, mz, net.halfWidth[2 * e], tr.halfWidth(net.cellOfEdge[e]), tr.next[net.cellOfEdge[e]], m.receiver[net.cellOfEdge[e]]); }
                planEdges++; trHw += len * tr.halfWidth(net.cellOfEdge[e]); endHw += len * net.halfWidth[2 * e + 1]; edgeLen += len; edgeHw += len * net.halfWidth[2 * e];
                chord += Math.hypot(net.path[o + 2 * RiverNetwork.PIECES] - net.path[o], net.path[o + 2 * RiverNetwork.PIECES + 1] - net.path[o + 1]);
            }
            int landGap = 0, cellSea = 0, cellLand = 0, noEdge = 0, noRiver = 0, noHeight = 0, noRecv = 0, brk = 0, inReg = 0;
            for (int c : tr.cells) {
                double x = tr.x(c), z = tr.z(c);
                if (x < x0 || x >= x0 + size || z < z0 || z >= z0 + size) continue;
                inReg++;
                if (tr.next[c] >= 0 && m.receiver[c] != tr.next[c]) brk++;
                if (m.river[c] == 0 || m.height[c] <= 0 || m.receiver[c] < 0) { noRiver++; double gr = cs.smoothGround(x, z); if (gr > 0) landGap++; if (m.height[c] <= 0) cellSea++; if (m.river[c] == 0 && m.height[c] > 0) cellLand++; if (noRiver <= 0) System.out.printf("  cell %d (%.0f,%.0f) lake %b height %.1f flow %.1f recv %d trunkNext %d trunkLevel %.1f%n", c, x, z, m.isLake(c), m.height[c], m.flow[c], m.receiver[c], tr.next[c], tr.level[c]); }
                else if (m.height[c] <= 0) noHeight++;
                else if (m.receiver[c] < 0) noRecv++;
            }
            System.out.printf("  thin edges %d%n", thin); System.out.printf("  trunk.halfWidth mean %.1f, edge end hw %.1f%n", trHw / edgeLen, endHw / edgeLen);
            System.out.printf("  gaps: ground>0 at point %d, cell height<=0 %d, river==0 on land cell %d (cell size %d)%n", landGap, cellSea, cellLand, m.cellSize);
            System.out.printf("region %d,%d: plan %.0f blocks (mean hw %.1f); trunk edges %d, path %.0f (mean hw %.1f), chord %.0f; trunk cells %d: river==0 %d, sea %d, no receiver %d, receiver off trunk %d%n",
                    rx, rz, planLen, planHw / Math.max(1, planLen), planEdges, edgeLen, edgeHw / Math.max(1, edgeLen), chord, inReg, noRiver, noHeight, noRecv, brk);
        }
    }
}
