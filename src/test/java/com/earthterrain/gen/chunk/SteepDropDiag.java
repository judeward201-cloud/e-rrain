package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.*;
import java.nio.file.Path;
import java.util.*;

/**
 * Why a stream falls steeply somewhere (G1.9.41). "at seed regionsDir x z reach": the river points round a spot with their cap (highest level allowed),
 * level, fall and width, steep pieces marked. "stubs seed regionsDir rx0 rz0 rx1 rz1": per region the stream edges that begin and end within one cell
 * of its border, and how far their water lies from the neighbour's streams there. -Dold=true: without the rules of G1.9.41.
 */
public final class SteepDropDiag {
    static final int P = RiverNetwork.PIECES, KP = P + 1;

    public static void main(String[] a) {
        if (Boolean.getBoolean("old")) RiverNetwork.LAKE_LETS_GO = RiverNetwork.OWN_BORDERS = false;
        RiverScan.Source src = new RiverScan.Source(Long.parseLong(a[1]), Path.of(a[2]));
        if (a[0].equals("at")) {
            for (int i = 3; i + 2 < a.length; i += 3) at(src, Integer.parseInt(a[i]), Integer.parseInt(a[i + 1]), Integer.parseInt(a[i + 2]));
        } else stubs(src, Integer.parseInt(a[3]), Integer.parseInt(a[4]), Integer.parseInt(a[5]), Integer.parseInt(a[6]));
    }

    static void at(RiverScan.Source src, int x, int z, int reach) {
        ColumnSampler cs = new ColumnSampler(src);
        cs.prepareRivers(x, z, x, z);
        int size = src.settings().regionSize();
        RegionMaps m = src.region(Math.floorDiv(x, size), Math.floorDiv(z, size));
        RiverNetwork net = cs.network(m);
        System.out.printf("== (%d,%d) region %d,%d, its blocks x %d.. z %d..%n", x, z, m.rx, m.rz, m.rx * size, m.rz * size);
        for (int e = 0; e < net.edges(); e++) {
            int o = 2 * e * KP;
            boolean near = false;
            for (int k = 0; k < KP; k++) near |= Math.hypot(net.path[o + 2 * k] - x, net.path[o + 2 * k + 1] - z) < reach;
            if (!near) continue;
            int c = net.cellOfEdge[e];
            System.out.printf("edge %d -> %d cell (%d,%d)%s%s flow %.0f h %.1f%n", e, net.next[e], m.globalI(c), m.globalJ(c), net.plan[e] ? " PLAN" : "", m.isLake(c) ? " LAKE" : "", m.flow[c], m.height[c]);
            for (int k = 0; k < KP; k++) {
                double px = net.path[o + 2 * k], pz = net.path[o + 2 * k + 1];
                double len = k == P ? 0 : Math.hypot(net.path[o + 2 * k + 2] - px, net.path[o + 2 * k + 3] - pz);
                double fall = k == P ? 0 : net.level[e * KP + k] - net.level[e * KP + k + 1] - net.drop[e * KP + k + 1], s = k == P ? 0 : fall / Math.max(1e-6, len);
                System.out.printf("   k%d (%.1f,%.1f) len %.1f ground %.1f cap %.1f level %.1f drop %.1f hw %.1f%s%n", k, px, pz, len, cs.smoothGround((int) px, (int) pz), net.cap[e * KP + k],
                        net.level[e * KP + k], net.drop[e * KP + k], net.drawWidth[e * KP + k], s > 1.7 ? String.format("  <<< %.1f per block", s) : "");
            }
        }
    }

    static void stubs(RiverScan.Source src, int rx0, int rz0, int rx1, int rz1) {
        int all = 0, far = 0, edges = 0;
        ColumnSampler cs = new ColumnSampler(src);
        for (int rz = rz0; rz <= rz1; rz++) for (int rx = rx0; rx <= rx1; rx++) {
            RegionMaps m = src.region(rx, rz);
            RiverNetwork net = cs.network(m);
            boolean[] fed = new boolean[net.edges()];
            for (int e = 0; e < net.edges(); e++) if (net.next[e] >= 0) fed[net.next[e]] = true;
            for (int e = 0; e < net.edges(); e++) {
                int c = net.cellOfEdge[e], i = c % m.n - m.margin, j = c / m.n - m.margin;
                if (i < 0 || j < 0 || i >= m.inner || j >= m.inner) continue;
                edges++;
                int r = net.down[c], ri = r % m.n - m.margin, rj = r / m.n - m.margin;
                boolean out = ri < 0 || rj < 0 || ri >= m.inner || rj >= m.inner;
                if (fed[e] || !out || net.plan[e]) continue;
                all++;
                // The neighbour that owns the receiver: does it carry the stream on, and at what level?
                RegionMaps o = src.region(Math.floorDiv(m.globalI(r), m.inner), Math.floorDiv(m.globalJ(r), m.inner));
                RiverNetwork on = cs.network(o);
                int q = (m.globalJ(r) - (o.rz * o.inner - o.margin)) * o.n + m.globalI(r) - (o.rx * o.inner - o.margin);
                int oe = on.edgeOfCell[q];
                double end = net.level[e * KP + P], theirs = oe < 0 ? Double.NaN : on.level[oe * KP];
                boolean bad = oe < 0 && !o.isLake(q) && o.height[q] > 0 || Math.abs(end - theirs) > 3;
                if (!bad) continue;
                far++;
                System.out.printf("  stub (%.0f,%.0f)->(%.0f,%.0f) level %.1f->%.1f, neighbour %s%.1f, own mark %d, flow %.0f here, %.0f there%n", net.path[2 * e * KP], net.path[2 * e * KP + 1],
                        net.path[2 * e * KP + 2 * P], net.path[2 * e * KP + 2 * P + 1], net.level[e * KP], end, oe < 0 ? "no stream, ground " : "", oe < 0 ? o.height[q] : theirs, m.river[c], m.flow[c], o.flow[q]);
                int oc = o.index(m.globalI(c), m.globalJ(c)), or = oc < 0 || oc >= o.n * o.n ? -1 : o.receiver[oc];
                System.out.printf("     %scell (%d,%d), river mark behind it %d, goes to (%d,%d) here, in the neighbour's map to %s, river there %s%n", m.isLake(c) ? "LAKE " : "", m.globalI(c), m.globalJ(c), m.river[r], m.globalI(r), m.globalJ(r),
                        or < 0 ? "-" : "(" + o.globalI(or) + "," + o.globalJ(or) + ") with" + (on.edgeOfCell[or] >= 0 ? "" : "out") + " a stream", o.river[oc]);
            }
        }
        System.out.printf("seed %d: %d stream cells, %d stubs of one cell into a neighbour, %d of them 3+ blocks off or going nowhere%n", src.seed(), edges, all, far);
    }
}
