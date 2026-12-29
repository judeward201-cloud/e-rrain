package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.*;
import java.nio.file.Path;
import java.util.*;

/**
 * Streams down very steep hillsides (G1.9.43): RiverScan over 160 x 160 blocks round every place where {@link Rivers#MAX_CUT} alone leaves a stream
 * falling faster than {@link Rivers#STEEPEST}, for several rules on the same regions.
 * "seed regionsDir rx0 rz0 rx1 rz1 rule ..." or "seed regionsDir at x,z;x,z rule ..."; a rule is DEEP_CUT,HOPELESS,NEAR_CUT[,LONG] (24,99,8: as in generator 52).
 */
public final class TrenchScan {
    static final int P = RiverNetwork.PIECES, KP = P + 1, HALF = 80;

    public static void main(String[] a) throws Exception {
        long seed = Long.parseLong(a[0]);
        RiverScan.Source src = new RiverScan.Source(seed, Path.of(a[1]));
        List<int[]> spots = new ArrayList<>();
        Set<RegionMaps> maps = Collections.newSetFromMap(new IdentityHashMap<>());
        int from;
        if (a[2].equals("at")) {
            from = 4;
            for (String s : a[3].split(";")) spots.add(Arrays.stream(s.split(",")).mapToInt(Integer::parseInt).toArray());
        } else {
            from = 6;
            rule("8,99,8");
            for (int rz = Integer.parseInt(a[3]); rz <= Integer.parseInt(a[5]); rz++) for (int rx = Integer.parseInt(a[2]); rx <= Integer.parseInt(a[4]); rx++) find(src, rx, rz, spots);
        }
        int size = src.settings().regionSize();
        for (int[] s : spots) for (int v = -1; v <= 1; v++) for (int u = -1; u <= 1; u++) maps.add(src.region(Math.floorDiv(s[0] + u * 700, size), Math.floorDiv(s[1] + v * 700, size)));
        RiverScan.Stats[][] all = new RiverScan.Stats[a.length - from][spots.size()];
        var out = System.out;
        for (int r = from; r < a.length; r++) {
            rule(a[r]);
            for (RegionMaps m : maps) m.rivers = null;
            RiverScan.Stats[] row = all[r - from];
            System.setOut(new java.io.PrintStream(java.io.OutputStream.nullOutputStream()));
            java.util.stream.IntStream.range(0, spots.size()).parallel().forEach(i -> {
                int[] s = spots.get(i);
                try { row[i] = RiverScan.scan(src, s[0] - HALF, s[1] - HALF, s[0] + HALF, s[1] + HALF, null, false); } catch (Exception e) { throw new RuntimeException(e); }
            });
            System.setOut(out);
            int[] t = new int[5];
            for (var s : row) { t[0] += s.water(); t[1] += s.steps2(); t[2] += s.steps3(); t[3] += s.above2(); t[4] += s.walls(); }
            System.out.printf("seed %d rule %-14s %d places: water %d, steps of 2+ %d, 3+ %d, above bank %d, walls %d%n", seed, a[r], row.length, t[0], t[1], t[2], t[3], t[4]);
        }
        for (int i = 0; i < spots.size(); i++) {
            StringBuilder sb = new StringBuilder();
            boolean same = true;
            for (var row : all) { sb.append(String.format(" | %d/%d", row[i].steps3(), row[i].walls())); same &= row[i].steps3() == all[0][i].steps3() && row[i].walls() == all[0][i].walls(); }
            if (!same || spots.size() < 12) System.out.printf("  %d,%d 3+/walls%s%n", spots.get(i)[0], spots.get(i)[1], sb);
        }
    }

    static void rule(String s) {
        double[] v = Arrays.stream(s.split(",")).mapToDouble(Double::parseDouble).toArray();
        Rivers.DEEP_CUT = v[0]; Rivers.HOPELESS = v[1]; Rivers.NEAR_CUT = v[2];
        if (v.length > 3) Rivers.LONG = v[3];
    }

    /** Places in a region where a stream falls faster than STEEPEST, steepest first, 100 blocks apart. */
    static void find(RiverScan.Source src, int rx, int rz, List<int[]> spots) {
        RegionMaps m = src.region(rx, rz);
        RiverNetwork net = new ColumnSampler(src).network(m);
        List<double[]> v = new ArrayList<>();
        int size = src.settings().regionSize();
        for (int e = 0; e < net.edges(); e++) if (!net.plan[e]) for (int k = 0; k < P; k++) {
            int o = 2 * (e * KP + k);
            double x = net.path[o], z = net.path[o + 1], fall = net.level[e * KP + k] - net.level[e * KP + k + 1] - net.drop[e * KP + k + 1], len = Math.hypot(net.path[o + 2] - x, net.path[o + 3] - z);
            if (fall < 4 || fall / Math.max(1, len) < Rivers.STEEPEST + 0.1 || Math.floorDiv((int) x, size) != rx || Math.floorDiv((int) z, size) != rz) continue;
            v.add(new double[] {x, z, fall});
        }
        v.sort((p, q) -> Double.compare(q[2], p[2]));
        for (double[] p : v) if (spots.stream().noneMatch(s -> Math.hypot(s[0] - p[0], s[1] - p[1]) < 100)) spots.add(new int[] {(int) p[0], (int) p[1]});
    }
}
