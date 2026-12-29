package com.earthterrain.gen.core;

import com.earthterrain.gen.chunk.RiverScan;

/** Diagnostic (G1.5.5.30): plan rivers near a point, with their ends at the plan tile's edge. Args: seed x z radius; or seed "tile" tx tz (all rivers that leave the tile, and build time). */
public final class PlanEdgeDiag {
    public static void main(String[] a) {
        RiverScan.Source src = new RiverScan.Source(Long.parseLong(a[0]), null);
        WorldNoise wn = src.noise();
        GenSettings s = wn.settings;
        if (a[1].equals("tile")) {
            int tx = Integer.parseInt(a[2]), tz = Integer.parseInt(a[3]);
            for (int t = 0; t < 3; t++) {
                long t0 = System.nanoTime(); double sum = 0;
                for (int c = 0; c < 65536; c++) sum += Terrain.heightAt(wn, s, (tx * 256.0 + c % 256 + 0.5) * 256, (tz * 256.0 + c / 256 + 0.5) * 256, 0);
                System.out.printf("height grid %.0f ms (%.0f)%n", (System.nanoTime() - t0) / 1e6, sum);
            }
            for (int t = 0; t < 4; t++) { long t0 = System.nanoTime(); ContinentalPlan.build(wn, s, tx, tz); System.out.printf("build %.0f ms%n", (System.nanoTime() - t0) / 1e6); }
            int[] n = new int[6];
            for (ContinentalPlan.Segment g : wn.plan(tx, tz).segments) {
                double gr = Terrain.heightAt(wn, s, g.bx(), g.bz(), 0), end = g.waterLevel()[ContinentalPlan.CARVE_PIECES];
                if (g.next() >= 0 || gr <= 0) continue;
                ContinentalPlan.Segment to = null;
                for (ContinentalPlan.Segment o : wn.plan(Math.floorDiv((int) g.bx(), 65536), Math.floorDiv((int) g.bz(), 65536)).segments) if (o.ax() == g.bx() && o.az() == g.bz()) to = o;
                n[0]++;
                if (to == null) n[1]++; else if (Math.abs(to.waterLevel()[0] - end) > 0.5) n[2]++;
                if (to != null && to.bx() == g.ax() && to.bz() == g.az()) n[3]++;
                System.out.printf("end (%.0f,%.0f) flow %.0f water %.1f ground %.1f -> %s%n", g.bx(), g.bz(), g.flow(), end, gr, to == null ? "NOTHING"
                        : String.format("(%.0f,%.0f) flow %.0f water %.1f..%.1f", to.bx(), to.bz(), to.flow(), to.waterLevel()[0], to.waterLevel()[ContinentalPlan.CARVE_PIECES]));
            }
            System.out.printf("leave %d, not carried on %d, level step %d, straight back %d%n", n[0], n[1], n[2], n[3]);
            return;
        }
        double x = Double.parseDouble(a[1]), z = Double.parseDouble(a[2]), r = Double.parseDouble(a[3]);
        for (ContinentalPlan.Segment g : ContinentalPlan.segmentsNear(wn::plan, x - r, z - r, x + r, z + r)) {
            System.out.printf("tile %d,%d seg %d->%d (%.0f,%.0f)->(%.0f,%.0f) flow %.0f water %.1f..%.1f ground %.1f..%.1f%n", g.tx(), g.tz(), g.id(), g.next(), g.ax(), g.az(), g.bx(), g.bz(), g.flow(),
                    g.waterLevel()[0], g.waterLevel()[ContinentalPlan.CARVE_PIECES], Terrain.heightAt(wn, s, g.ax(), g.az(), 0), Terrain.heightAt(wn, s, g.bx(), g.bz(), 0));
        }
        int step = 256;
        for (double zz = Math.floor((z - r) / step) * step + 128; zz < z + r; zz += step) {
            StringBuilder b = new StringBuilder(String.format("%7.0f ", zz));
            for (double xx = Math.floor((x - r) / step) * step + 128; xx < x + r; xx += step) b.append(String.format("%5.0f", Terrain.heightAt(wn, s, xx, zz, 0)));
            System.out.println(b);
        }
    }
}
