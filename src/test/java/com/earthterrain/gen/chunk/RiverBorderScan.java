package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.RegionMaps;
import com.earthterrain.gen.core.RiverNetwork;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * How rivers cross region borders (G1.5.5.24): every river edge that flows into a cell of the next region, what it meets
 * there, and the dams (DamScan) in a window round each crossing against windows round river cells far from any border.
 * java ... RiverBorderScan --seed 42 [--dir regions] [--list] [--windows n] rx,rz ...      crossings of the region's east and south borders
 * java ... RiverBorderScan --seed 42 --areas x0,z0,x1,z1,name ...                           dams and river length near borders, per area
 */
public final class RiverBorderScan {
    static final int NEAR = 64, KP = RiverNetwork.PIECES + 1;

    /** kind: ok (river goes on), lake, sea, end (no water in the next region), start (a river of the next region that has none here). */
    record Crossing(String kind, double x, double z, double level, double nextLevel, double hw, double nextHw, boolean plan, float flow, float nextFlow) {
        double step() { return nextLevel - level; }
    }

    /** The crossings of the border between cells owned by a and cells owned by b, both ways. */
    static List<Crossing> crossings(ColumnSampler cs, RegionMaps a, RegionMaps b) {
        List<Crossing> out = new ArrayList<>();
        one(cs, a, b, out);
        one(cs, b, a, out);
        return out;
    }

    private static void one(ColumnSampler cs, RegionMaps a, RegionMaps b, List<Crossing> out) {
        RiverNetwork na = cs.network(a), nb = cs.network(b);
        int in = a.inner, i0 = a.rx * in, j0 = a.rz * in, c = a.cellSize;
        boolean alongZ = a.rx != b.rx;
        for (int k = 0; k < in; k++) {
            int gi = alongZ ? (b.rx > a.rx ? i0 + in - 1 : i0) : i0 + k, gj = alongZ ? j0 + k : (b.rz > a.rz ? j0 + in - 1 : j0);
            int q = a.index(gi, gj), e = na.edgeOfCell[q];
            if (e >= 0 && a.height[q] > 0) {
                int r = a.receiver[q], ri = a.globalI(r), rj = a.globalJ(r);
                if (Math.floorDiv(ri, in) != b.rx || Math.floorDiv(rj, in) != b.rz) { if (Math.floorDiv(ri, in) == a.rx && Math.floorDiv(rj, in) == a.rz) e = -1; else e = -1; }
                if (e >= 0) {
                    int s = b.index(ri, rj), f = nb.edgeOfCell[s];
                    double x = na.path[e * 2 * KP + 2 * KP - 2], z = na.path[e * 2 * KP + 2 * KP - 1], l = na.level[e * KP + KP - 1], w = na.drawWidth[e * KP + KP - 1];
                    String kind = f >= 0 ? "ok" : b.isLake(s) ? "lake" : b.height[s] <= 0 ? "sea" : "end";
                    out.add(new Crossing(kind, x, z, l, f >= 0 ? nb.level[f * KP] : b.isLake(s) ? b.lakeSurface[s] : b.height[s], w,
                            f >= 0 ? nb.drawWidth[f * KP] : 0, na.plan[e], a.flow[q], b.flow[s]));
                }
            }
            // The other way round: b's map has a river coming out of a's cell, but a has none there.
            int o = b.index(gi, gj), g = nb.edgeOfCell[o];
            if (g >= 0 && a.height[q] > 0 && na.edgeOfCell[q] < 0 && !a.isLake(q)) {
                int r = b.receiver[o];
                if (Math.floorDiv(b.globalI(r), in) == b.rx && Math.floorDiv(b.globalJ(r), in) == b.rz && nb.edgeOfCell[r] >= 0)
                    out.add(new Crossing("start", nb.path[g * 2 * KP + 2 * KP - 2], nb.path[g * 2 * KP + 2 * KP - 1], a.height[q], nb.level[g * KP + KP - 1], 0,
                            nb.drawWidth[g * KP + KP - 1], nb.plan[g], a.flow[q], b.flow[o]));
            }
        }
    }

    /** The drawn water within 48 blocks of a point: {water columns, steps of 2+, steps of 3+, columns 2+ above the ground beside them, walls at water}. */
    static int[] drawn(RiverScan.Source src, double x, double z) throws Exception {
        RiverScan.Stats s = RiverScan.scan(src, (int) x - 48, (int) z - 48, (int) x + 48, (int) z + 48, null, false);
        return new int[]{s.water(), s.steps2(), s.steps3(), s.above2(), s.wetWalls()};
    }

    /** Blocks from a point to the nearest river of region b in b's own cells, at most 200: where a river that stops may go on. */
    static double partner(ColumnSampler cs, RegionMaps b, double x, double z) {
        RiverNetwork nb = cs.network(b);
        double best = 200;
        for (int e = 0; e < nb.edges(); e++) {
            int c = nb.cellOfEdge[e];
            if (Math.floorDiv(b.globalI(c), b.inner) != b.rx || Math.floorDiv(b.globalJ(c), b.inner) != b.rz) continue;
            for (int k = 0; k < KP; k++) best = Math.min(best, Math.hypot(nb.path[(e * KP + k) * 2] - x, nb.path[(e * KP + k) * 2 + 1] - z));
        }
        return best;
    }

    /**
     * A lake at a border, over {@code cells} neighbouring cells of it. whole: on both sides, {@code step} apart at most; shore: both regions
     * end it there; cut: the region that has it goes on with it over the border, the next one has dry ground there, whose lowest
     * cell lies {@code step} above the water (negative: a face of water).
     */
    record LakeAt(String kind, int x, int z, int cells, double level, double step) {}

    /** The lakes along the border between a and b, from both sides. */
    static List<LakeAt> lakes(ColumnSampler cs, RegionMaps a, RegionMaps b) {
        List<LakeAt> out = new ArrayList<>();
        for (int side = 0; side < 2; side++) {
            RegionMaps p = side == 0 ? a : b, o = side == 0 ? b : a;
            float[] lp = cs.lakes(p), lo = cs.lakes(o);
            int in = p.inner;
            boolean alongZ = p.rx != o.rx;
            String run = null;
            int from = 0;
            double step = 0, level = 0;
            for (int k = 0; k <= in; k++) {
                String kind = null;
                double st = 0, lv = 0;
                if (k < in) {
                    int gi = alongZ ? (o.rx > p.rx ? p.rx * in + in - 1 : p.rx * in) : p.rx * in + k, gj = alongZ ? p.rz * in + k : (o.rz > p.rz ? p.rz * in + in - 1 : p.rz * in);
                    int ni = alongZ ? gi + o.rx - p.rx : gi, nj = alongZ ? gj : gj + o.rz - p.rz;
                    int q = p.index(gi, gj), s = o.index(ni, nj);
                    if (p.isLake(q)) {
                        lv = lp[q];
                        if (o.isLake(s)) { kind = side == 0 ? "whole" : null; st = Math.abs(lo[s] - lv); }
                        else { kind = p.isLake(p.index(ni, nj)) ? "cut" : "shore"; st = o.height[s] - lv; }
                    }
                }
                if (run != null && !run.equals(kind)) {
                    int m = (from + k) / 2 * p.cellSize + p.cellSize / 2;
                    int bx = Math.max(p.rx, o.rx) * in * p.cellSize, bz = Math.max(p.rz, o.rz) * in * p.cellSize;
                    out.add(new LakeAt(run, alongZ ? bx : p.rx * in * p.cellSize + m, alongZ ? p.rz * in * p.cellSize + m : bz, k - from, level, step));
                    run = null;
                }
                if (kind == null) continue;
                if (run == null) { run = kind; from = k; step = st; level = lv; }
                else step = kind.equals("whole") ? Math.max(step, st) : Math.min(step, st);
            }
        }
        return out;
    }

    /** {river length near a region border, river length} of the pieces with their middle in the rectangle. */
    private static double[] length(ColumnSampler cs, int rb, int x0, int z0, int x1, int z1) {
        double near = 0, all = 0;
        cs.prepareRivers(x0, z0, x1, z1);
        for (double[] g : cs.debugSegments()) {
            double x = (g[0] + g[2]) / 2, z = (g[1] + g[3]) / 2, l = Math.hypot(g[2] - g[0], g[3] - g[1]);
            if (x < x0 || z < z0 || x >= x1 || z >= z1) continue;
            all += l;
            if (toBorder(x, z, rb) <= NEAR) near += l;
        }
        return new double[]{near, all};
    }

    static double toBorder(double x, double z, int rb) {
        double fx = x - Math.floor(x / rb) * rb, fz = z - Math.floor(z / rb) * rb;
        return Math.min(Math.min(fx, rb - fx), Math.min(fz, rb - fz));
    }

    private static String window(RiverScan.Source src, int rb, double x, double z, int[] sum, double[] len) throws Exception {
        int px = (int) x, pz = (int) z, pad = 40;
        int n = 0;
        StringBuilder sb = new StringBuilder();
        // Padding: DamScan needs to see round a strip before it calls it a dam.
        for (DamScan.Dam d : DamScan.scan(src, px - NEAR - pad, pz - NEAR - pad, px + NEAR + pad, pz + NEAR + pad, null)) {
            if (Math.abs(d.x() - px) > NEAR || Math.abs(d.z() - pz) > NEAR || !d.across()) continue;
            n++;
            sb.append(" [").append(d.x()).append(' ').append(d.z()).append(" w").append(d.width()).append(' ').append(d.lowTop()).append('/').append(d.highTop()).append(' ').append(d.kinds()).append(d.inChannel() > 0 ? "c" : "").append(']');
        }
        len[0] += length(new ColumnSampler(src), rb, px - NEAR, pz - NEAR, px + NEAR, pz + NEAR)[1];
        sum[0]++; sum[1] += n; if (n > 0) sum[2]++;
        return sb.toString();
    }

    public static void main(String[] args) throws Exception {
        long seed = 8675309;
        String dir = "build/borders";
        boolean list = false, areas = false;
        int windows = 0, steps = 0;
        List<String> rest = new ArrayList<>();
        for (int a = 0; a < args.length; a++) switch (args[a]) {
            case "--seed" -> seed = Long.parseLong(args[++a]);
            case "--dir" -> dir = args[++a];
            case "--list" -> list = true;
            case "--steps" -> steps = Integer.parseInt(args[++a]);
            case "--areas" -> areas = true;
            case "--windows" -> windows = Integer.parseInt(args[++a]);
            default -> rest.add(args[a]);
        }
        RiverScan.Source src = new RiverScan.Source(seed, new File(dir).toPath());
        ColumnSampler cs = new ColumnSampler(src);
        for (String s : rest) {
            if (areas) {
                RiverScan.Area ar = RiverScan.Area.parse(s);
                RegionMaps r = src.region(Math.floorDiv(ar.x0(), 8192), Math.floorDiv(ar.z0(), 8192));
                int rb = r.inner * r.cellSize, near = 0, all = 0;
                for (DamScan.Dam d : DamScan.scan(src, ar.x0(), ar.z0(), ar.x1(), ar.z1(), null)) {
                    if (!d.across()) continue;
                    all++;
                    if (toBorder(d.x(), d.z(), rb) <= NEAR) { near++; if (list) System.out.println("  " + seed + " " + d); }
                }
                double[] l = length(cs, rb, ar.x0(), ar.z0(), ar.x1(), ar.z1());
                System.out.printf("AREA %s %d dams near %d all %d length near %.0f all %.0f%n", ar.name(), seed, near, all, l[0], l[1]);
                continue;
            }
            String[] p = s.split(",");
            RegionMaps r = src.region(Integer.parseInt(p[0]), Integer.parseInt(p[1]));
            int rb = r.inner * r.cellSize;
            List<Crossing> cr = crossings(cs, r, src.region(r.rx + 1, r.rz));
            cr.addAll(crossings(cs, r, src.region(r.rx, r.rz + 1)));
            int[] at = new int[3], in = new int[3];
            double[] atLen = new double[1], inLen = new double[1];
            for (Crossing c : cr) {
                String d = windows > 0 ? window(src, rb, c.x, c.z, at, atLen) : "";
                if (c.kind.equals("end") || c.kind.equals("start")) {
                    RegionMaps e = src.region(r.rx + 1, r.rz), g = src.region(r.rx, r.rz + 1);
                    boolean east = Math.abs(c.x - (r.rx + 1.0) * rb) < Math.abs(c.z - (r.rz + 1.0) * rb);
                    double pa = partner(cs, r, c.x, c.z), pb = partner(cs, east ? e : g, c.x, c.z);
                    d += String.format(" rivers at %.0f / %.0f", pa, pb);
                }
                d += String.format(" ground %.1f", cs.smoothGround(c.x, c.z));
                if (steps > 0) d += " drawn " + java.util.Arrays.toString(drawn(src, c.x, c.z));
                System.out.printf("X %d %d,%d %s at %.0f %.0f level %.1f next %.1f hw %.1f next %.1f %s flow %.0f next %.0f%s%n", seed, r.rx, r.rz, c.kind, c.x, c.z, c.level, c.nextLevel,
                        c.hw, c.nextHw, c.plan ? "plan" : "region", c.flow, c.nextFlow, d);
            }
            List<LakeAt> la = lakes(cs, r, src.region(r.rx + 1, r.rz));
            la.addAll(lakes(cs, r, src.region(r.rx, r.rz + 1)));
            for (LakeAt l : la) System.out.printf("L %d %d,%d %s at %d %d cells %d level %.1f step %.1f%n", seed, r.rx, r.rz, l.kind, l.x, l.z, l.cells, l.level, l.step);
            // Control for --steps: as many windows round river cells well inside the region.
            if (steps > 0) {
                RiverNetwork net = cs.network(r);
                Random rnd = new Random(seed);
                for (int k = 0, tries = 0; k < steps && tries < 100000 && net.edges() > 0; tries++) {
                    int e = rnd.nextInt(net.edges());
                    double x = net.path[e * 2 * KP], z = net.path[e * 2 * KP + 1];
                    if (toBorder(x, z, rb) < 700 || Math.floorDiv((int) x, rb) != r.rx || Math.floorDiv((int) z, rb) != r.rz) continue;
                    k++;
                    System.out.printf("C %d %d,%d at %.0f %.0f drawn %s%n", seed, r.rx, r.rz, x, z, java.util.Arrays.toString(drawn(src, x, z)));
                }
            }
            // Control: as many windows round random river cells well inside the region.
            if (windows > 0) {
                RiverNetwork net = cs.network(r);
                List<Integer> inside = new ArrayList<>();
                for (int e = 0; e < net.edges(); e++) if (toBorder(net.path[e * 2 * KP], net.path[e * 2 * KP + 1], rb) > 700
                        && Math.floorDiv(r.globalI(net.cellOfEdge[e]), r.inner) == r.rx && Math.floorDiv(r.globalJ(net.cellOfEdge[e]), r.inner) == r.rz) inside.add(e);
                Random rnd = new Random(seed);
                for (int k = 0; k < windows && !inside.isEmpty(); k++) {
                    int e = inside.get(rnd.nextInt(inside.size()));
                    window(src, rb, net.path[e * 2 * KP], net.path[e * 2 * KP + 1], in, inLen);
                }
                System.out.printf("W %d %d,%d border windows %d dams %d with %d length %.0f inside windows %d dams %d with %d length %.0f%n", seed, r.rx, r.rz, at[0], at[1], at[2], atLen[0], in[0], in[1], in[2], inLen[0]);
            }
        }
    }
}
