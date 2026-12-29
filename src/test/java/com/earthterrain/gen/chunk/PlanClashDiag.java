package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.*;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;

/**
 * Why a plan river has a dam somewhere (G1.9.15.2.12): prints the plan rivers round each stop {@link BoatScan} listed, their levels, and how
 * they relate (crossing, junction, side by side, own bend, steep). Args: seed, then the BoatScan --list output or x,z pairs.
 */
public final class PlanClashDiag {
    static boolean cross(ContinentalPlan.Segment a, ContinentalPlan.Segment b) {
        return Math.abs((a.ax() + a.bx()) - (b.ax() + b.bx())) < 1 && Math.abs((a.az() + a.bz()) - (b.az() + b.bz())) < 1;
    }

    public static void main(String[] a) throws Exception {
        RiverScan.Source src = new RiverScan.Source(Long.parseLong(a[0]), null);
        List<int[]> at = new ArrayList<>();
        for (int i = 1; i < a.length; i++) {
            if (a[i].matches("-?\\d+,-?\\d+")) { String[] q = a[i].split(","); at.add(new int[]{Integer.parseInt(q[0]), Integer.parseInt(q[1]), 0}); continue; }
            for (String l : Files.readAllLines(Path.of(a[i]))) {
                Matcher m = Pattern.compile("up: (\\w+) (\\d+) \\((-?\\d+),(-?\\d+)\\)").matcher(l);
                if (m.find()) at.add(new int[]{Integer.parseInt(m.group(3)), Integer.parseInt(m.group(4)), Integer.parseInt(m.group(2))});
            }
        }
        Map<String, Integer> sum = new TreeMap<>();
        for (int[] p : at) {
            // Per segment near the spot: its nearest path point, and the highest and lowest level within reach.
            List<ContinentalPlan.Segment> segs = ContinentalPlan.segmentsNear(src.noise()::plan, p[0], p[1], p[0], p[1]);
            List<ContinentalPlan.Segment> near = new ArrayList<>();
            List<double[]> of = new ArrayList<>();
            for (ContinentalPlan.Segment s : segs) {
                double best = 1e9, bk = 0, hi = -1, lo = 1e9, hw = 0;
                for (int k = 0; k <= ContinentalPlan.PIECES; k++) {
                    double d = Math.hypot(s.path()[2 * k] - p[0], s.path()[2 * k + 1] - p[1]);
                    if (d > s.halfWidth()[k] * 1.45 + 20) continue;
                    if (d < best) { best = d; bk = k; hw = s.halfWidth()[k]; }
                    hi = Math.max(hi, s.waterLevelAt(k)); lo = Math.min(lo, s.waterLevelAt(k));
                }
                if (best < 1e9) { near.add(s); of.add(new double[]{best, bk, hi, lo, hw}); }
            }
            String kind = "none";
            double worst = 0;
            for (int i = 0; i < near.size(); i++) {
                for (int j = i; j < near.size(); j++) {
                    double dl = Math.max(of.get(i)[2], of.get(j)[2]) - Math.min(of.get(i)[3], of.get(j)[3]);
                    if (dl <= worst) continue;
                    worst = dl;
                    ContinentalPlan.Segment s = near.get(i), t = near.get(j);
                    kind = i == j ? "own" : s.tx() != t.tx() || s.tz() != t.tz() ? "tiles" : cross(s, t) ? "crossing"
                            : s.next() == t.id() || t.next() == s.id() ? "own-next" : s.next() == t.next() ? "junction" : "beside";
                }
            }
            sum.merge(worst < 2 ? "level" : kind, 1, Integer::sum);
            StringBuilder b = new StringBuilder(String.format("(%d,%d) size %d %s %.1f:", p[0], p[1], p[2], kind, worst));
            for (int i = 0; i < near.size(); i++) b.append(String.format(" [%d>%d k%.0f d%.0f hw%.1f lv%.1f..%.1f f%.0f]", near.get(i).id(), near.get(i).next(), of.get(i)[1], of.get(i)[0], of.get(i)[4], of.get(i)[2], of.get(i)[3], near.get(i).flow()));
            System.out.println(b);
        }
        System.out.println("total " + sum);
    }
}
