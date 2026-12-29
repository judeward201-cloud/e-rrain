package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.*;
import java.util.Arrays;

/**
 * What the drawn river network loses against the plan, per region (G1.5.5.2.5): length of plan rivers cut by the few pieces
 * per edge, plan river cells without an edge (mouths) whose path lies dry, and rivers that start narrow on a region border
 * although the neighbour brings them in wide. java ... LeftoverDiag --seed 42 [--dir regions] rx,rz ...
 */
public final class LeftoverDiag {
    static final int KP = RiverNetwork.PIECES + 1;

    public static void main(String[] a) throws Exception {
        long seed = 42;
        String dir = null;
        double[] t = new double[16];
        RiverScan.Source src = null;
        for (int i = 0; i < a.length; i++) {
            if (a[i].equals("--seed")) { seed = Long.parseLong(a[++i]); continue; }
            if (a[i].equals("--dir")) { dir = a[++i]; continue; }
            if (src == null) src = new RiverScan.Source(seed, dir == null ? null : java.nio.file.Path.of(dir));
            String[] q = a[i].split(",");
            double[] r = region(src, Integer.parseInt(q[0]), Integer.parseInt(q[1]));
            print(seed + " " + a[i], r);
            for (int k = 0; k < r.length; k++) t[k] = k == 3 ? Math.max(t[k], r[k]) : t[k] + r[k];
        }
        print("ALL " + seed, t);
    }

    private static void print(String name, double[] r) {
        System.out.printf(java.util.Locale.ROOT, "LEFT %s | plan edges %.0f: path %.0f, drawn %.0f, unsmoothed %.0f, with 8 pieces %.0f, furthest off %.1f, over 4 off %.0f, area lost %.0f | "
                        + "cells without edge %.0f (land cells %.0f), path blocks there %.0f, dry %.0f | border: river cells fed from the neighbour %.0f, starting narrow %.0f (plan %.0f), over 3 narrower %.0f%n",
                name, r[0], r[1], r[2], r[15], r[14], r[3], r[4], r[5], r[6], r[7], r[8], r[9], r[10], r[11], r[12], r[13]);
    }

    static double[] region(RiverScan.Source src, int rx, int rz) {
        double[] o = new double[16];
        RegionMaps m = src.region(rx, rz);
        ColumnSampler cs = new ColumnSampler(src);
        RiverNetwork net = cs.network(m);
        Trunk tr = Trunk.of(m, src.noise());
        ColumnSampler.Column col = new ColumnSampler.Column();
        for (int c : tr.cells) {
            int r = tr.next[c];
            if (!own(m, c) || r < 0) continue;
            int e = net.edgeOfCell[c];
            boolean same = tr.segment[c] == tr.segment[r] && tr.at[r] > tr.at[c];
            double[] sp = tr.segments.get(tr.segment[c]).path();
            double end = same ? tr.at[r] : ContinentalPlan.PIECES;
            if (e >= 0) {
                if (!same || m.receiver[c] != r) continue;
                double plan = 0, drawn = 0, eight = 0, four = 0, off = 0;
                double[] was = at(sp, tr.at[c]), was8 = was, was4 = was;
                for (int k = 1; k <= 64; k++) {
                    double[] p = at(sp, tr.at[c] + (end - tr.at[c]) * k / 64);
                    plan += Math.hypot(p[0] - was[0], p[1] - was[1]);
                    if (k % 8 == 0) { eight += Math.hypot(p[0] - was8[0], p[1] - was8[1]); was8 = p; }
                    if (k % 16 == 0) { four += Math.hypot(p[0] - was4[0], p[1] - was4[1]); was4 = p; }
                    was = p;
                    double best = 1e9;
                    for (int j = 0; j < RiverNetwork.PIECES; j++) best = Math.min(best, dist(net.path, e * 2 * KP + 2 * j, p));
                    off = Math.max(off, best);
                }
                for (int j = 0; j < RiverNetwork.PIECES; j++) {
                    int b = e * 2 * KP + 2 * j;
                    drawn += Math.hypot(net.path[b + 2] - net.path[b], net.path[b + 3] - net.path[b + 1]);
                }
                o[0]++; o[1] += plan; o[2] += drawn; o[14] += eight; o[15] += four; o[3] = Math.max(o[3], off);
                if (off > 4) o[4]++;
                o[5] += (plan - drawn) * 2 * tr.halfWidth(c);
            } else {
                if (m.isLake(c)) continue;
                o[6]++;
                if (m.height[c] > 0) o[7]++;
                double[] was = at(sp, tr.at[c]);
                for (int k = 1; k <= 16; k++) {
                    double[] p = at(sp, tr.at[c] + (end - tr.at[c]) * k / 16);
                    double l = Math.hypot(p[0] - was[0], p[1] - was[1]);
                    was = p;
                    int x = (int) Math.floor(p[0]), z = (int) Math.floor(p[1]);
                    cs.prepareRivers(x, z, x, z);
                    cs.sample(x, z, col);
                    o[8] += l;
                    if (col.waterTop <= col.surfaceY) {
                        o[9] += l;
                        if (k % 8 == 0 && (m.height[c] <= 0 || m.flow[c] >= Trunk.DRY_FLOW)) System.out.printf(java.util.Locale.ROOT, "  dry %d,%d ground %d cell height %.1f flow %.0f level %.1f%n", x, z, col.surfaceY, m.height[c], m.flow[c], tr.level[c]);
                    }
                }
            }
        }
        // Rivers that come in over a border: is the first cell's width the one it should have?
        for (int d = 0; d < 4; d++) {
            RegionMaps n = src.region(rx + (d == 0 ? 1 : d == 1 ? -1 : 0), rz + (d == 2 ? 1 : d == 3 ? -1 : 0));
            RiverNetwork nn = cs.network(n);
            for (int e = 0; e < nn.edges(); e++) {
                int c = nn.cellOfEdge[e], r = n.receiver[c];
                if (!own(n, c) || Math.floorDiv(n.globalI(r), m.inner) != rx || Math.floorDiv(n.globalJ(r), m.inner) != rz) continue;
                int f = net.edgeOfCell[m.index(n.globalI(r), n.globalJ(r))];
                if (f < 0) continue;
                o[10]++;
                boolean narrow = net.halfWidth[2 * f] <= 1.5 && net.halfWidth[2 * f + 1] > 2;
                if (narrow) { o[11]++; if (net.plan[f]) o[12]++; }
                double w = nn.drawWidth[e * KP + KP - 1], v = net.drawWidth[f * KP];
                if (v < w - 3) { o[13]++; System.out.printf(java.util.Locale.ROOT, "  narrower %.0f,%.0f: comes in %.1f, goes on %.1f (start %.1f end %.1f) plan %b%n", net.path[f * 2 * KP], net.path[f * 2 * KP + 1], w, v, net.halfWidth[2 * f], net.halfWidth[2 * f + 1], net.plan[f]); }
            }
        }
        return o;
    }

    private static boolean own(RegionMaps m, int c) {
        return Math.floorDiv(m.globalI(c), m.inner) == m.rx && Math.floorDiv(m.globalJ(c), m.inner) == m.rz;
    }

    private static double[] at(double[] sp, double pos) {
        int i = Math.min(ContinentalPlan.PIECES - 1, (int) pos);
        double f = pos - i;
        return new double[]{sp[2 * i] + (sp[2 * i + 2] - sp[2 * i]) * f, sp[2 * i + 1] + (sp[2 * i + 3] - sp[2 * i + 1]) * f};
    }

    private static double dist(double[] p, int b, double[] q) {
        double dx = p[b + 2] - p[b], dz = p[b + 3] - p[b + 1], l2 = dx * dx + dz * dz;
        double t = l2 > 0 ? Math.max(0, Math.min(1, ((q[0] - p[b]) * dx + (q[1] - p[b + 1]) * dz) / l2)) : 0;
        return Math.hypot(p[b] + dx * t - q[0], p[b + 1] + dz * t - q[1]);
    }
}
