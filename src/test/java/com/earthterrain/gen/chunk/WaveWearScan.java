package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.RegionSource;
import java.awt.image.BufferedImage;
import java.io.File;
import com.earthterrain.gen.core.Grid;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;

/**
 * Where waves would open caves, arches and stacks ({@link WaveWear}, G1.7.2.1.1), and what the coast offers for them.
 * gradlew runBiomeAudit -PauditMain=com.earthterrain.gen.chunk.WaveWearScan --args="seed ..." counts them on the 16 x 16 km
 * round the origin; --args="caves seed ..." lists the sea caves, arches and stacks that are cut ({@link SeaCaves}); --args="amount 3 seed ..." only counts them on 3 x 3 such
 * squares (and names arches held on one side only; "rests seed x,z ..." prints such places, "arches seed x,z ..." runs the test's checks on them), with the coves by length and the km of hard open coast; --args="map seed out.png x,z ..." draws 256-block squares (north up) side by side: sea blue, land grey by
 * height, cracks brown, shore the waves reach yellow, wear red, caves white, arches green, stacks magenta.
 */
public final class WaveWearScan {
    static final String[] KIND = {"none", "cave", "arch", "stack"};

    public static void main(String[] a) throws Exception {
        // "off" first: the ground without coves, to compare.
        if (a[0].equals("noshelf")) { com.earthterrain.gen.core.Shelf.ENABLED = false; a = java.util.Arrays.copyOfRange(a, 1, a.length); } // the sea floor before G1.9.38
        if (a[0].equals("flat")) { SeaCliffs.ENABLED = false; a = java.util.Arrays.copyOfRange(a, 1, a.length); } // without the raised cliffs
        if (a[0].equals("plain")) { ChalkCoast.ENABLED = false; a = java.util.Arrays.copyOfRange(a, 1, a.length); } // without the chalk cliffs
        if (a[0].equals("off")) { Coves.ENABLED = false; a = java.util.Arrays.copyOfRange(a, 1, a.length); }
        if (a[0].equals("view")) { SlopeView.main(java.util.Arrays.copyOfRange(a, 1, a.length)); return; }
        if (a[0].equals("coves")) { for (int i = 1; i < a.length; i++) coves(Long.parseLong(a[i])); return; }
        if (a[0].equals("caves")) { for (int i = 1; i < a.length; i++) caves(Long.parseLong(a[i])); return; }
        if (a[0].equals("map")) { map(a); return; }
        if (a[0].equals("border")) { // "border seed x,z ...": which of these places lie on a region border
            ColumnSampler cs = sampler(Long.parseLong(a[1]));
            for (int i = 2; i < a.length; i++) { String[] p = a[i].split(","); if (border(cs, Integer.parseInt(p[0]), Integer.parseInt(p[1]), 30)) System.out.println("on a border: " + a[i]); }
            return;
        }
        if (a[0].equals("rests")) { // "rests seed x,z ...": what the roofs of these arches rest on, and a print of the ground
            ColumnSampler cs = sampler(Long.parseLong(a[1]));
            for (int i = 2; i < a.length; i++) { String[] p = a[i].split(","); rests(cs, new SeaCaves(cs.rm).cave(Math.floorDiv(Integer.parseInt(p[0]), SeaCaves.CELL), Math.floorDiv(Integer.parseInt(p[1]), SeaCaves.CELL)), true); }
            return;
        }
        if (a[0].equals("arches")) { // "arches seed x,z ...": the checks of SeaArchesTest on each of these arches
            RegionSource src = sampler(Long.parseLong(a[1])).rm;
            for (int i = 2; i < a.length; i++) {
                String[] p = a[i].split(",");
                try { SeaArchesTest.arch(src, new int[] {Integer.parseInt(p[0]), Integer.parseInt(p[1])}); System.out.println("good " + a[i]); }
                catch (AssertionError e) { System.out.println("BAD " + a[i] + " " + e.getMessage()); }
            }
            return;
        }
        if (a[0].equals("biome")) { biome(a); return; }
        if (a[0].equals("old")) { for (int i = 2; i < a.length; i++) old(Long.parseLong(a[i]), Integer.parseInt(a[1])); return; }
        if (a[0].equals("water")) { for (int i = 1; i < a.length; i++) water(Long.parseLong(a[i])); return; }
        if (a[0].equals("cliffs")) { for (int i = 2; i < a.length; i++) cliffs(Long.parseLong(a[i]), Integer.parseInt(a[1])); return; }
        if (a[0].equals("chalk")) { for (int i = 2; i < a.length; i++) chalk(Long.parseLong(a[i]), Integer.parseInt(a[1])); return; }
        if (a[0].equals("amount")) { for (int i = 2; i < a.length; i++) amount(Long.parseLong(a[i]), Integer.parseInt(a[1])); return; }
        for (String s : a) scan(Long.parseLong(s));
    }

    /** Coves of the 16 x 16 km square, and what they cost: chunks at coves, on the coast, and spread over everything, off and on. */
    static void coves(long seed) {
        RiverScan.Source src = new RiverScan.Source(seed, Path.of("build/slopeview-" + seed));
        run(4, 25, k -> src.region(k % 5 - 2, k / 5 - 2));
        Coves cv = new Coves(src);
        List<Coves.Cove> all = new ArrayList<>();
        long t0 = System.nanoTime();
        for (int j = -256; j < 256; j++) for (int i = -256; i < 256; i++) { Coves.Cove c = cv.cove(i, j); if (c != null) all.add(c); }
        double ms = (System.nanoTime() - t0) / 1e6;
        long pairs = all.stream().filter(c -> all.stream().anyMatch(o -> o != c && Math.hypot(o.x() - c.x(), o.z() - c.z()) < 60)).count();
        System.out.printf("seed %d: %d coves, %d with another within 60 blocks; finding them %.0f ms, %.3f ms per chunk%n", seed, all.size(), pairs, ms, ms / (1024 * 1024));
        all.sort((p, q) -> Double.compare(q.wear(), p.wear()));
        for (int k = 0; k < all.size(); k += Math.max(1, all.size() / 10)) System.out.printf("  %d,%d wear %.0f half %.1f%n", all.get(k).x(), all.get(k).z(), all.get(k).wear(), all.get(k).half());
        List<int[]> at = new ArrayList<>(), spread = new ArrayList<>();
        for (int k = 0; k < all.size() && k < 40; k++) at.add(new int[]{all.get(k).x() >> 4, all.get(k).z() >> 4});
        for (int k = 0; k < 400; k++) spread.add(new int[]{(k % 20 - 10) * 51, (k / 20 - 10) * 51});
        for (int round = 0; round < 3; round++) for (List<int[]> l : List.of(at, spread)) {
            double[] t = new double[2];
            for (int on = 0; on < 2; on++) { Coves.ENABLED = on == 1; t[on] = time(src, l); }
            System.out.printf("  %s chunks: %.2f ms off, %.2f ms on%n", l == at ? "cove" : "spread", t[0], t[1]);
        }
    }

    /** Sea caves of the 16 x 16 km square: how many, where, how long, and what finding them costs. */
    static void caves(long seed) {
        RiverScan.Source src = new RiverScan.Source(seed, Path.of("build/slopeview-" + seed));
        run(4, 25, k -> src.region(k % 5 - 2, k / 5 - 2));
        List<SeaCaves.Cave> all = java.util.Collections.synchronizedList(new ArrayList<>());
        long t0 = System.nanoTime();
        run(8, 32, k -> {
            SeaCaves sc = new SeaCaves(src);
            for (int j = 16 * k - 256; j < 16 * k - 240; j++) for (int i = -256; i < 256; i++) { SeaCaves.Cave c = sc.cave(i, j); if (c != null) all.add(c); }
        });
        double ms = (System.nanoTime() - t0) / 1e6;
        all.sort((p, q) -> Double.compare(q.wear(), p.wear()));
        long arches = all.stream().filter(v -> v.kind() == WaveWear.ARCH).count(), stacks = all.stream().filter(v -> v.kind() == WaveWear.STACK).count();
        all.sort((p, q) -> q.kind() - p.kind());
        System.out.printf("seed %d: %d caves, %d arches, %d stacks; finding them %.0f ms on 8 threads%n", seed, all.size() - arches - stacks, arches, stacks, ms);
        ColumnSampler cs = new ColumnSampler(src);
        ColumnSampler.Column c = new ColumnSampler.Column();
        for (SeaCaves.Cave v : all) {
            int roofed = 0, open = 0, high = 0, crest = 0, stands = 0;
            for (int k = 0; k < v.roof().length; k++) {
                if (v.roof()[k] == SeaCaves.NONE) continue;
                if (v.roof()[k] == SeaCaves.OPEN) {
                    if (v.floor()[k] < ColumnSampler.SEA_TOP) open++;
                    else { stands++; cs.sample(v.x0() + k % v.n(), v.z0() + k / v.n(), c); crest = Math.max(crest, c.surfaceY - ColumnSampler.SEA_TOP); }
                    continue;
                }
                roofed++;
                high = Math.max(high, v.roof()[k] - 1 - ColumnSampler.SEA_TOP);
                cs.sample(v.x0() + k % v.n(), v.z0() + k / v.n(), c);
                crest = Math.max(crest, c.surfaceY - ColumnSampler.SEA_TOP);
            }
            System.out.printf("  %s %d,%d wear %.0f length %d, %d columns roofed, %d open, %d dry, %d high, cliff %d%s%n", KIND[v.kind()], v.x(), v.z(), v.wear(), v.length(), roofed, open, stands, high, crest, border(cs, v.x(), v.z(), 30) ? ", on a region border" : "");
        }
    }

    /** "old side seed ...": the large stacks and arches left of the old coast ({@link OldCoast}) on {@code side} x {@code side} squares of 16 km, with their sizes. */
    static void old(long seed, int side) {
        List<String> lines = new ArrayList<>();
        int[] n = new int[5];
        long t0 = System.nanoTime();
        for (int q = 0; q < side * side; q++) {
            int qi = q % side - side / 2, qj = q / side - side / 2, lo = 16384 / OldCoast.CELL;
            RiverScan.Source src = new RiverScan.Source(seed, Path.of("build/slopeview-" + seed));
            run(4, 25, k -> src.region(4 * qi + k % 5 - 2, 4 * qj + k / 5 - 2));
            int i0 = Math.floorDiv(16384 * qi - 8192, OldCoast.CELL), j0 = Math.floorDiv(16384 * qj - 8192, OldCoast.CELL);
            run(8, lo + 1, k -> {
                OldCoast oc = new OldCoast(src);
                ColumnSampler cs = new ColumnSampler(src);
                for (int i = i0; i <= i0 + lo; i++) {
                    OldCoast.Rib r = oc.rib(i, j0 + k);
                    if (r == null || Math.floorDiv(r.x() + 8192, 16384) != qi || Math.floorDiv(r.z() + 8192, 16384) != qj) continue;
                    StringBuilder sb = new StringBuilder(String.format("  %d,%d way %.0f cliff %d%s:", r.x(), r.z(), Math.toDegrees(r.way()), r.cliff(), border(cs, r.x(), r.z(), 60) ? " (on a region border)" : ""));
                    for (OldCoast.Piece p : r.pieces()) {
                        sb.append(String.format(" %s %.0f..%.0f wide %.0f high %d%s", p.a() < 0 ? "headland" : "stack", p.a(), p.b(), 2 * p.half(), r.high(p), p.cone() > 0.5 ? " cone" : ""));
                        for (OldCoast.Opening o : p.open()) sb.append(String.format(" [arch %.0f x %.0f at %.0f]", 2 * o.half(), o.high(), o.at()));
                    }
                    synchronized (lines) {
                        lines.add(sb.toString());
                        n[0]++; n[1] += r.stacks(); n[2] += r.arches();
                        if (r.stacks() > 1) n[3]++;
                        if (r.pieces().stream().anyMatch(p -> p.open().size() > 1)) n[4]++;
                    }
                }
            });
        }
        System.out.printf("seed %d, %d x %d km: old coast at %d places: %d stacks (%d places with more than one), %d arches (%d with two side by side); %.0f s%n", seed, 16 * side, 16 * side, n[0], n[1], n[3], n[2], n[4], (System.nanoTime() - t0) / 1e9);
        java.util.Collections.sort(lines);
        lines.forEach(System.out::println);
    }

    /** "water seed ...": every 12th block of 16 x 16 km with and without the raised cliffs (-Dchalk=true: the chalk cliffs): rivers, lakes and the sea must be the same, and so the high ground. */
    static void water(long seed) {
        RiverScan.Source src = new RiverScan.Source(seed, Path.of("build/slopeview-" + seed));
        run(4, 25, k -> src.region(k % 5 - 2, k / 5 - 2));
        int n = 1365;
        int[][] top = new int[2][n * n], wet = new int[2][n * n];
        float[] lift = new float[n * n];
        for (int on = 0; on < 2; on++) {
            int q = on;
            if (Boolean.getBoolean("chalk")) ChalkCoast.ENABLED = on == 1; else SeaCliffs.ENABLED = on == 1;
            RegionSource again = new SeaCavesTest.Again(src);
            run(8, n, j -> {
                ColumnSampler cs = new ColumnSampler(again);
                ColumnSampler.Column c = new ColumnSampler.Column();
                for (int i = 0; i < n; i++) {
                    cs.sampleGround(i * 12 - 8192, j * 12 - 8192, c);
                    top[q][j * n + i] = c.surfaceY;
                    wet[q][j * n + i] = c.waterTop > c.surfaceY ? c.waterTop * 4 + (c.river ? 1 : c.lake ? 2 : 0) : 0;
                    if (q == 1) lift[j * n + i] = (float) c.seaCliff;
                }
            });
        }
        int rivers = 0, lakes = 0, sea = 0, dried = 0, lifted = 0, much = 0, peak0 = 0, peak1 = 0, land = 0, high = 0, near = 0;
        for (int k = 0; k < n * n; k++) {
            if (wet[0][k] == 0) land++;
            if (lift[k] > 5) lifted++;
            if (lift[k] > 30) much++;
            peak0 = Math.max(peak0, top[0][k]); peak1 = Math.max(peak1, top[1][k]);
            if (top[0][k] > 220 && top[0][k] != top[1][k]) high++;
            if (wet[0][k] == wet[1][k]) continue;
            int t = Math.max(wet[0][k], wet[1][k]) & 3;
            if (t == 1) rivers++; else if (t == 2) lakes++; else if (wet[1][k] == 0) dried++; else sea++;
        }
        System.out.printf("seed %d: %d land columns, %d raised by 5+ (%.2f%%), %d by 30+; columns whose water changed: river %d, lake %d, sea now land %d, land now sea %d; highest %d -> %d, columns over 220 changed %d%n",
                seed, land, lifted, 100.0 * lifted / land, much, rivers, lakes, dried, sea, peak0, peak1, high);
    }

    private static final int[] INLAND = {8, 16, 24, 32, 48, 64}, HIGH = {14, 20, 25, 30, 40, 50, 60, 80};

    /**
     * "cliffs side seed ...": how high the hard shore stands that open sea strikes, on {@code side} x {@code side} squares of 16 km: km of shore by the
     * highest ground within some blocks inland, how deep the sea is before it, and the highest places.
     */
    static void cliffs(long seed, int side) {
        long[][] km = new long[INLAND.length][HIGH.length];
        long[] all = new long[3], deepN = new long[1];
        double[] deep = new double[4];
        List<int[]> best = new ArrayList<>();
        for (int q = 0; q < side * side; q++) {
            int qi = q % side - side / 2, qj = q / side - side / 2, i0 = 512 * qi - 256, j0 = 512 * qj - 256;
            RiverScan.Source src = new RiverScan.Source(seed, Path.of("build/slopeview-" + seed));
            run(4, 25, k -> src.region(4 * qi + k % 5 - 2, 4 * qj + k / 5 - 2));
            run(8, 32, k -> {
                ColumnSampler cs = new ColumnSampler(src);
                WaveWear ww = new WaveWear(cs);
                for (int j = j0 + 16 * k; j < j0 + 16 * k + 16; j++) for (int i = i0; i < i0 + 512; i++) {
                    int x0 = i * 32, z0 = j * 32;
                    double g = cs.bareGround(x0 + 16, z0 + 16);
                    if (g < -45 || g > 120 || cs.exposure(x0 + 16, z0 + 16) < WaveWear.SHELTERED) continue;
                    int[] top = null;
                    for (int z = z0; z < z0 + 32; z += 4) for (int x = x0; x < x0 + 32; x += 4) {
                        if (ww.ground(x, z) == 0 || ww.ground(x + 2, z) != 0 && ww.ground(x - 2, z) != 0 && ww.ground(x, z + 2) != 0 && ww.ground(x, z - 2) != 0) continue;
                        // All shore, and what of it stands raised 20 blocks inland.
                        double[] sea = new double[2];
                        ColumnSampler.Column c = new ColumnSampler.Column();
                        boolean raised = false;
                        if (ww.seaward(x, z, sea)) { cs.sampleCore(x - (int) (20 * sea[0]), z - (int) (20 * sea[1]), c); raised = c.seaCliff > 5; }
                        synchronized (all) { all[1]++; if (raised) all[2]++; }
                        WaveWear.Wear w = ww.cut(x, z);
                        if (w == null || ww.open(x, z) < 0.4) continue;
                        int[] h = new int[INLAND.length];
                        for (int s = 2, d = 0, high = 0; d < INLAND.length; s += 2) {
                            high = Math.max(high, ww.ground(x - (int) Math.round(s * w.seaX), z - (int) Math.round(s * w.seaZ)) - ColumnSampler.SEA_TOP);
                            if (s == INLAND[d]) h[d++] = high;
                        }
                        synchronized (all) {
                            all[0]++;
                            for (int d = 0; d < h.length; d++) for (int t = 0; t < HIGH.length; t++) if (h[d] >= HIGH[t]) km[d][t]++;
                            if (h[2] >= 25) {
                                deepN[0]++;
                                for (int d = 0; d < 4; d++) deep[d] += cs.smoothGround(x + 20 * (d + 1) * w.seaX, z + 20 * (d + 1) * w.seaZ);
                            }
                        }
                        if (top == null || h[2] > top[2]) top = new int[] {x, z, h[2], h[1], h[4]};
                    }
                    if (top != null && top[2] >= 25) synchronized (best) { best.add(top); }
                }
            });
        }
        System.out.printf("seed %d: shore looked at %.0f km, raised %.1f km (%.1f%%)%n", seed, all[1] / 125.0, all[2] / 125.0, 100.0 * all[2] / all[1]);
        System.out.printf("seed %d, %d km: hard open shore %.1f km; km with ground of at least", seed, 16 * side, all[0] / 125.0);
        for (int t : HIGH) System.out.print(" " + t);
        System.out.println();
        for (int d = 0; d < INLAND.length; d++) {
            System.out.printf("  within %d:", INLAND[d]);
            for (long v : km[d]) System.out.printf(" %.1f", v / 125.0);
            System.out.println();
        }
        System.out.printf("  sea floor 20/40/60/80 out from 25+: %.1f %.1f %.1f %.1f%n", deep[0] / deepN[0], deep[1] / deepN[0], deep[2] / deepN[0], deep[3] / deepN[0]);
        best.sort((v, w) -> w[2] - v[2]);
        List<int[]> kept = new ArrayList<>();
        for (int[] b : best) if (kept.stream().noneMatch(k -> Math.hypot(k[0] - b[0], k[1] - b[1]) < 200)) kept.add(b);
        System.out.printf("  places of 25+ within 24, 200 apart: %d;", kept.size());
        for (int[] b : kept.subList(0, Math.min(30, kept.size()))) System.out.printf(" (%d,%d) %d/%d/%d", b[0], b[1], b[3], b[2], b[4]);
        System.out.println();
    }

    /**
     * "chalk side seed ...": the shore of chalk on {@code side} x {@code side} squares of 16 km: km of all, open to the waves, and by the highest ground within 24 blocks;
     * then the headlands and pillars ({@link ChalkHeads}) and the stretches of open chalk shore with a cliff of 20+ (all of it with "plain" as first word; cells of 96 blocks that touch) with their km, km of cliff and mean toughness of the rock.
     */
    static void chalk(long seed, int side) {
        long[] n = new long[4], high = new long[HIGH.length], whole = new long[HIGH.length];
        java.util.Map<Long, double[]> cells = new java.util.concurrent.ConcurrentHashMap<>();
        List<String> places = new ArrayList<>();
        int[] count = new int[3];
        for (int q = 0; q < side * side; q++) {
            int qi = q % side - side / 2, qj = q / side - side / 2, i0 = 512 * qi - 256, j0 = 512 * qj - 256;
            RiverScan.Source src = new RiverScan.Source(seed, Path.of("build/slopeview-" + seed));
            run(4, 25, k -> src.region(4 * qi + k % 5 - 2, 4 * qj + k / 5 - 2));
            run(8, 32, k -> {
                ColumnSampler cs = new ColumnSampler(src);
                WaveWear ww = new WaveWear(cs);
                if (ChalkCoast.ENABLED) {
                    ChalkHeads heads = new OldCoast(src).chalk;
                    int c0 = Math.floorDiv(16384 * qi - 8192, OldCoast.CELL), d0 = Math.floorDiv(16384 * qj - 8192, OldCoast.CELL), lo = 16384 / OldCoast.CELL;
                    for (int d = d0 + k; d <= d0 + lo; d += 32) for (int c = c0; c <= c0 + lo; c++) {
                        OldCoast.Rib r = heads.rib(c, d);
                        if (r == null || Math.floorDiv(r.x() + 8192, 16384) != qi || Math.floorDiv(r.z() + 8192, 16384) != qj) continue;
                        boolean pillar = r.pieces().size() == 1 && r.pieces().get(0).a() > 0;
                        StringBuilder sb = new StringBuilder(String.format("  %s %d,%d way %.0f cliff %d%s:", pillar ? "pillar" : "HEAD", r.x(), r.z(), Math.toDegrees(r.way()), r.cliff(), border(cs, r.x(), r.z(), 60) ? " (on a region border)" : ""));
                        for (OldCoast.Piece p : r.pieces()) {
                            sb.append(String.format(" %.0f..%.0f wide %.0f high %d", p.a(), p.b(), 2 * p.half(), r.high(p)));
                            for (OldCoast.Opening o : p.open()) sb.append(String.format(" [arch %.0f x %.0f at %.0f]", 2 * o.half(), o.high(), o.at()));
                        }
                        synchronized (places) { places.add(sb.toString()); count[pillar ? 1 : 0]++; count[2] += pillar ? 0 : r.stacks(); }
                    }
                }
                com.earthterrain.gen.core.RockField rf = new com.earthterrain.gen.core.RockField(src.noise());
                double[] sea = new double[2];
                for (int j = j0 + 16 * k; j < j0 + 16 * k + 16; j++) for (int i = i0; i < i0 + 512; i++) {
                    int x0 = i * 32, z0 = j * 32;
                    double g = cs.smoothGround(x0 + 16, z0 + 16);
                    if (g < -45 || g > 120) continue;
                    for (int z = z0; z < z0 + 32; z += 4) for (int x = x0; x < x0 + 32; x += 4) {
                        if (ww.ground(x, z) == 0 || ww.ground(x + 2, z) != 0 && ww.ground(x - 2, z) != 0 && ww.ground(x, z + 2) != 0 && ww.ground(x, z - 2) != 0) continue;
                        rf.column(x, z);
                        boolean chalk = rf.rock(ColumnSampler.SEA_TOP + 1) == com.earthterrain.gen.core.RockField.CHALK;
                        synchronized (n) { n[0]++; if (chalk) n[1]++; }
                        if (!chalk || cs.exposure(x, z) < WaveWear.SHELTERED || ww.open(x, z) < 0.4 || !ww.seaward(x, z, sea)) continue;
                        int top = 0;
                        for (int s = 2; s <= 24; s += 2) top = Math.max(top, ww.ground(x - (int) Math.round(s * sea[0]), z - (int) Math.round(s * sea[1])) - ColumnSampler.SEA_TOP);
                        boolean thick = rf.rock(ColumnSampler.SEA_TOP + 30) == com.earthterrain.gen.core.RockField.CHALK;
                        double tough = SeaCliffs.tough(src.noise().rock, x, z);
                        synchronized (n) {
                            n[2]++;
                            if (thick) n[3]++;
                            for (int t = 0; t < HIGH.length; t++) if (top >= HIGH[t]) { high[t]++; if (thick) whole[t]++; }
                            if (ChalkCoast.ENABLED && top < 20) continue;
                            double[] v = cells.computeIfAbsent(((long) Math.floorDiv(x, 96) << 32) ^ (Math.floorDiv(z, 96) & 0xffffffffL), o -> new double[7]);
                            v[0]++; v[1] += x; v[2] += z; v[3] += tough; v[4] = Math.max(v[4], top); if (top >= 20) v[5]++; if (thick) v[6]++;
                        }
                    }
                }
            });
        }
        System.out.printf("seed %d, %d km: shore %.0f km, chalk at the water %.1f, of that open %.1f, chalk also 30 up %.1f%n  open chalk shore by height within 24 (km, and with chalk 30 up):", seed, 16 * side, n[0] / 125.0, n[1] / 125.0, n[2] / 125.0, n[3] / 125.0);
        for (int t = 0; t < HIGH.length; t++) System.out.printf(" %d+ %.1f/%.1f", HIGH[t], high[t] / 125.0, whole[t] / 125.0);
        System.out.printf("%n  %d headlands with %d blocks and stacks before them, %d pillars", count[0], count[2], count[1]);
        java.util.Collections.sort(places);
        for (String s : places) System.out.printf("%n%s", s);
        List<double[]> runs = new ArrayList<>();
        java.util.Set<Long> done = new java.util.HashSet<>();
        for (long key : new java.util.TreeSet<>(cells.keySet())) {
            if (!done.add(key)) continue;
            double[] sum = new double[7];
            java.util.ArrayDeque<Long> todo = new java.util.ArrayDeque<>(List.of(key));
            while (!todo.isEmpty()) {
                long k = todo.poll();
                double[] v = cells.get(k);
                for (int o = 0; o < 7; o++) sum[o] = o == 4 ? Math.max(sum[4], v[4]) : sum[o] + v[o];
                for (int b = -1; b <= 1; b++) for (int a = -1; a <= 1; a++) {
                    long m = ((long) ((int) (k >> 32) + a) << 32) ^ (((int) k + b) & 0xffffffffL);
                    if (cells.containsKey(m) && done.add(m)) todo.add(m);
                }
            }
            runs.add(sum);
        }
        runs.sort((p, q) -> Double.compare(q[0], p[0]));
        System.out.printf("%n  %d stretches, %d of 400+ blocks:%n", runs.size(), runs.stream().filter(v -> v[0] >= 50).count());
        for (double[] v : runs.subList(0, Math.min(24, runs.size()))) System.out.printf("    %.0f,%.0f: %.2f km, cliff 20+ %.2f, chalk 30 up %.2f, highest %.0f, tough %.2f%n", v[1] / v[0], v[2] / v[0], v[0] / 125, v[5] / 125, v[6] / 125, v[4], v[3] / v[0]);
    }

    /** Counts over {@code side} x {@code side} squares of 16 km round the origin, one after another to spare memory. */
    static void amount(long seed, int side) {
        long[] kinds = new long[4], places = new long[4], shore = new long[3], lengths = new long[8];
        StringBuilder arches = new StringBuilder(), stacks = new StringBuilder(), oneSided = new StringBuilder(), pairs = new StringBuilder();
        long t0 = System.nanoTime();
        for (int q = 0; q < side * side; q++) {
            int qi = q % side - side / 2, qj = q / side - side / 2, i0 = 512 * qi - 256, j0 = 512 * qj - 256;
            RiverScan.Source src = new RiverScan.Source(seed, Path.of("build/slopeview-" + seed));
            run(4, 25, k -> src.region(4 * qi + k % 5 - 2, 4 * qj + k / 5 - 2));
            List<SeaCaves.Cave> all = java.util.Collections.synchronizedList(new ArrayList<>());
            run(8, 32, k -> {
                SeaCaves sc = new SeaCaves(src);
                Coves cv = new Coves(src);
                ColumnSampler cs = new ColumnSampler(src);
                WaveWear ww = new WaveWear(cs);
                long[] n = new long[3], l = new long[8], p = new long[4];
                for (int j = j0 + 16 * k; j < j0 + 16 * k + 16; j++) for (int i = i0; i < i0 + 512; i++) {
                    SeaCaves.Cave c = sc.cave(i, j);
                    if (c != null) all.add(c);
                    Coves.Cove v = cv.cove(i, j);
                    if (v != null) l[(int) Math.min(7, Math.max(0, (Math.hypot(v.px()[6] - v.px()[0], v.pz()[6] - v.pz()[0]) - 10 + 0.6 * v.half() - 8) / 4))]++;
                    int x0 = i * 32, z0 = j * 32;
                    double g = cs.bareGround(x0 + 16, z0 + 16);
                    if (g < -45 || g > 90 || cs.exposure(x0 + 16, z0 + 16) < WaveWear.SHELTERED) continue;
                    for (WaveWear.Wear w : ww.through(x0, z0, 32)) p[w.kind]++;
                    // Shore points, two blocks apart: all, hard and open, and those with a cliff.
                    for (int z = z0; z < z0 + 32; z += 2) for (int x = x0; x < x0 + 32; x += 2) {
                        if (ww.ground(x, z) == 0 || ww.ground(x + 2, z) != 0 && ww.ground(x - 2, z) != 0 && ww.ground(x, z + 2) != 0 && ww.ground(x, z - 2) != 0) continue;
                        n[0]++;
                        WaveWear.Wear w = ww.cut(x, z);
                        if (w == null || ww.open(x, z) < 0.4) continue;
                        n[1]++;
                        if (w.cliff >= WaveWear.CLIFF_HI) n[2]++;
                    }
                }
                synchronized (all) {
                    for (int b = 0; b < 3; b++) shore[b] += n[b];
                    for (int b = 0; b < 8; b++) lengths[b] += l[b];
                    for (int b = 0; b < 4; b++) places[b] += p[b];
                }
            });
            all.sort((v, w) -> v.x() != w.x() ? v.x() - w.x() : v.z() - w.z());
            for (SeaCaves.Cave v : all) for (SeaCaves.Cave w : all) {
                if (v == w) break;
                if (v.kind() != WaveWear.CAVE || w.kind() != WaveWear.CAVE || Math.hypot(v.x() - w.x(), v.z() - w.z()) > 80) continue;
                double gap = SeaCavesTest.gap(v, w);
                if (gap <= 8) pairs.append(String.format(" (%d,%d)-(%d,%d) %.1f", v.x(), v.z(), w.x(), w.z(), gap));
            }
            ColumnSampler ground = new ColumnSampler(src);
            for (SeaCaves.Cave v : all) {
                kinds[v.kind()]++;
                if (v.kind() == WaveWear.ARCH) {
                    List<Integer> l = rests(ground, v, false);
                    if (l.stream().filter(t -> t >= 3).count() < 2) oneSided.append(" (").append(v.x()).append(',').append(v.z()).append(") ").append(l);
                }
                if (v.kind() != WaveWear.CAVE) (v.kind() == WaveWear.ARCH ? arches : stacks).append(" (").append(v.x()).append(',').append(v.z()).append(')');
            }
        }
        System.out.printf("seed %d, %d x %d km: %d caves, %d arches, %d stacks (places worn through: %d arches, %d stacks); open shore %.0f km, hard %.1f, with a cliff %.1f; %.0f s%n"
                + "  per km of hard cliff: %.2f caves, %.3f arches, %.3f stacks%n  coves by length (8-12, then every 4, 36+): %s%n  arches:%s%n  stacks:%s%n  arches held on one side only:%s%n  caves side by side, and the blocks between:%s%n",
                seed, 16 * side, 16 * side, kinds[1], kinds[2], kinds[3], places[2], places[3], shore[0] / 500.0, shore[1] / 500.0, shore[2] / 500.0, (System.nanoTime() - t0) / 1e9,
                kinds[1] * 500.0 / shore[2], kinds[2] * 500.0 / shore[2], kinds[3] * 500.0 / shore[2], java.util.Arrays.toString(lengths), arches, stacks, oneSided, pairs);
    }

    /**
     * How often each piece of dry ground touches the roof of an arch (two pieces with 3 or more: held on both sides). The print: height over the sea
     * of the ground, ~ water, [ ] round it under a roof (height of its underside).
     */
    static List<Integer> rests(ColumnSampler cs, SeaCaves.Cave v, boolean print) {
        int m = 6, n = v.n() + 2 * m;
        ColumnSampler.Column[] c = SeaCavesTest.square(cs, v, m);
        List<Integer> l = SeaArchesTest.rests(c, n);
        if (!print) return l;
        System.out.printf("%s %d,%d from %d,%d: roof touches %s%n", KIND[v.kind()], v.x(), v.z(), v.x0() - m, v.z0() - m, l);
        for (int z = 0; z < n; z++) {
            StringBuilder sb = new StringBuilder();
            for (int x = 0; x < n; x++) {
                ColumnSampler.Column k = c[z * n + x];
                sb.append(k.seaCave ? String.format("[%2d]", k.roofLo - ColumnSampler.SEA_TOP) : k.waterTop > k.surfaceY ? "  ~ " : String.format(" %2d ", k.surfaceY - ColumnSampler.SEA_TOP));
            }
            System.out.println(sb);
        }
        return l;
    }

    /** Whether the ground within {@code r} blocks belongs to more than one region. */
    static boolean border(ColumnSampler cs, int x, int z, int r) {
        int[] own = cs.ownerRegion(x, z);
        for (int dz = -r; dz <= r; dz += r) for (int dx = -r; dx <= r; dx += r) if (!java.util.Arrays.equals(own, cs.ownerRegion(x + dx, z + dz))) return true;
        return false;
    }

    private static double time(RegionSource src, List<int[]> chunks) {
        ColumnSampler.Column c = new ColumnSampler.Column();
        long t0 = System.nanoTime();
        for (int[] q : chunks) {
            ColumnSampler cs = new ColumnSampler(src);
            cs.prepareRivers(q[0] * 16, q[1] * 16, q[0] * 16 + 15, q[1] * 16 + 15);
            for (int k = 0; k < 256; k++) cs.sample(q[0] * 16 + k % 16, q[1] * 16 + k / 16, c);
        }
        return (System.nanoTime() - t0) / 1e6 / chunks.size();
    }

    private static ColumnSampler sampler(long seed) {
        return new ColumnSampler(new RiverScan.Source(seed, Path.of("build/slopeview-" + seed)));
    }

    record Spot(int x, int z, WaveWear.Wear w) {}

    /** Counts of one strip of the square, in points of the 2-block grid. */
    private static final class Part {
        final List<Spot> spots = new ArrayList<>(), near = new ArrayList<>();
        long shore, hard, cliff, cells;
        /** Cliff points by width of the headland behind (under 20, 40, 60, 80, wider), and those whose crest leaves a roof. */
        final long[] widths = new long[5], roofed = new long[5];
    }

    static void scan(long seed) {
        long t0 = System.nanoTime();
        RiverScan.Source src = new RiverScan.Source(seed, Path.of("build/slopeview-" + seed));
        // Regions first, few at a time (each needs much memory), then strips of 1 km, each with its own sampler.
        run(4, 25, k -> src.region(k % 5 - 2, k / 5 - 2));
        Part[] parts = new Part[16];
        run(8, 16, k -> parts[k] = part(src, 32 * k - 256));
        Part all = new Part();
        for (Part p : parts) {
            all.spots.addAll(p.spots);
            all.near.addAll(p.near);
            all.shore += p.shore; all.hard += p.hard; all.cliff += p.cliff; all.cells += p.cells;
            for (int k = 0; k < 5; k++) { all.widths[k] += p.widths[k]; all.roofed[k] += p.roofed[k]; }
        }
        // One place of each kind per 64 blocks (a stack at the tip and an arch behind it are two): the furthest worn first.
        all.spots.sort((p, q) -> p.w.kind != q.w.kind ? q.w.kind - p.w.kind : p.w.depth != q.w.depth ? Double.compare(q.w.depth, p.w.depth) : p.x != q.x ? p.x - q.x : p.z - q.z);
        List<Spot> kept = new ArrayList<>();
        for (Spot s : all.spots) if (kept.stream().noneMatch(k -> k.w.kind == s.w.kind && Math.hypot(k.x - s.x, k.z - s.z) < 64)) kept.add(s);
        StringBuilder out = new StringBuilder(String.format("seed %d: %d shore cells, shore %.1f km, hard and open %.1f km, with a cliff of %d+ %.1f km (%.0f s)%n  headland width <20, <40, <60, <80, more (km):", seed, all.cells,
                all.shore / 500.0, all.hard / 500.0, WaveWear.CLIFF_HI, all.cliff / 500.0, (System.nanoTime() - t0) / 1e9));
        for (long v : all.widths) out.append(String.format(" %.2f", v / 500.0));
        out.append("; crest high enough for a roof:");
        for (long v : all.roofed) out.append(String.format(" %.2f", v / 500.0));
        // Weak spots close to a second one: coves cut at both would leave a narrow headland between them.
        List<Spot> weak = new ArrayList<>();
        for (Spot s : all.spots) if (s.w.depth >= WaveWear.LEAST && weak.stream().noneMatch(k -> Math.hypot(k.x - s.x, k.z - s.z) < 16)) weak.add(s);
        long pairs = weak.stream().filter(s -> weak.stream().anyMatch(k -> { double d = Math.hypot(k.x - s.x, k.z - s.z); return d >= 24 && d <= 56; })).count();
        ColumnSampler cs = new ColumnSampler(src);
        out.append(String.format("%n  on a region border:"));
        weak.stream().filter(s -> !java.util.Arrays.equals(cs.ownerRegion(s.x - 40, s.z - 40), cs.ownerRegion(s.x + 40, s.z + 40))).limit(4).forEach(s -> out.append(" " + s.x + "," + s.z));
        out.append(String.format("%n  weak spots 16 apart: %d, with another 24-56 blocks away: %d%n", weak.size(), pairs));
        for (int k = 1; k <= 3; k++) {
            int n = 0;
            StringBuilder sb = new StringBuilder();
            for (Spot s : kept) if (s.w.kind == k && n++ < 6)
                sb.append(String.format("    %d,%d depth %.0f waves %.2f weak %.2f hard %.2f cliff %d width %d through %.0f crest %d%n", s.x, s.z, s.w.depth, s.w.waves, s.w.weak, s.w.hard, s.w.cliff, s.w.width, s.w.through, s.w.roof));
            out.append("  ").append(KIND[k]).append(' ').append(n).append('\n').append(sb);
        }
        // How near headlands with some crest come to an arch: share worn through, one place per 64 blocks.
        all.near.sort((p, q) -> Double.compare(q.w.through / q.w.width, p.w.through / p.w.width));
        List<Spot> best = new ArrayList<>();
        for (Spot q : all.near) if (best.stream().noneMatch(k -> Math.hypot(k.x - q.x, k.z - q.z) < 64)) best.add(q);
        out.append("  headlands with a crest of 7+, most worn through first (").append(best.size()).append(")\n");
        for (Spot q : best.subList(0, Math.min(12, best.size()))) out.append(String.format("    %d,%d worn %.2f of %d, this side %.0f, other %.0f, crest %d%n", q.x, q.z, q.w.through / q.w.width, q.w.width, q.w.depth, q.w.through - q.w.depth, q.w.roof));
        System.out.print(out);
    }

    private static void run(int threads, int n, java.util.function.IntConsumer job) {
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(threads)) {
            List<java.util.concurrent.Future<?>> f = new ArrayList<>();
            for (int k = 0; k < n; k++) { int q = k; f.add(pool.submit(() -> job.accept(q))); }
            for (var x : f) x.get();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static Part part(RiverScan.Source src, int j0) {
        ColumnSampler cs = new ColumnSampler(src);
        WaveWear ww = new WaveWear(cs);
        Part p = new Part();
        for (int j = j0; j < j0 + 32; j++) for (int i = -256; i < 256; i++) {
            int x0 = i * 32, z0 = j * 32;
            double g = cs.ground(x0 + 16, z0 + 16);
            if (g < -40 || g > 90) continue;
            boolean sea = false, land = false;
            for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
                double h = cs.ground(x0 + 16 + 32 * dx, z0 + 16 + 32 * dz);
                sea |= h < 3; land |= h > -3;
            }
            if (!sea || !land) continue;
            p.cells++;
            for (int z = z0; z < z0 + 32; z += 2) for (int x = x0; x < x0 + 32; x += 2) {
                if (ww.ground(x, z) == 0) continue;
                WaveWear.Wear w = ww.at(x, z);
                if (w != null && w.kind != 0) p.spots.add(new Spot(x, z, w));
                if (w != null && w.depth >= 4 && w.width > 0 && w.roof >= 7) p.near.add(new Spot(x, z, w));
                if (ww.ground(x + 2, z) != 0 && ww.ground(x - 2, z) != 0 && ww.ground(x, z + 2) != 0 && ww.ground(x, z - 2) != 0) continue;
                p.shore++;
                if ((w = ww.cut(x, z)) == null || ww.open(x, z) < 0.4) continue;
                p.hard++;
                if (w.cliff < WaveWear.CLIFF_HI) continue;
                p.cliff++;
                int[] n = ww.headland(x, z);
                int k = n == null ? 4 : Math.min(3, n[0] / 20);
                p.widths[k]++;
                if (n != null && n[1] >= WaveWear.OPENING + WaveWear.ROOF) p.roofed[k]++;
            }
        }
        return p;
    }

    /** "biome seed out.png x,z ...": the biome map of 128-block squares, darker under water; red where it says land but the sea stands. */
    static void biome(String[] a) throws Exception {
        ColumnSampler cs = sampler(Long.parseLong(a[1]));
        ColumnSampler.Column c = new ColumnSampler.Column();
        int n = 128, px = 4;
        BufferedImage img = new BufferedImage((a.length - 3) * (n * px + 8), n * px, BufferedImage.TYPE_INT_RGB);
        for (int k = 3; k < a.length; k++) {
            String[] p = a[k].split(",");
            int sea = 0, wrong = 0;
            for (int z = 0; z < n; z++) for (int x = 0; x < n; x++) {
                int wx = Integer.parseInt(p[0]) - n / 2 + x, wz = Integer.parseInt(p[1]) - n / 2 + z;
                cs.sample(wx, wz, c);
                boolean wet = c.waterTop == ColumnSampler.SEA_TOP && !c.river && !c.lake;
                var b = cs.surfaceBiomeAt(wx, wz);
                int rgb = b.color;
                if (wet) { sea++; rgb = rgb >> 1 & 0x7f7f7f; }
                if (wet && com.earthterrain.gen.core.Biomes.isLand(b)) { wrong++; rgb = 0xe02020; }
                for (int q = 0; q < px * px; q++) img.setRGB((k - 3) * (n * px + 8) + x * px + q % px, z * px + q / px, rgb);
            }
            System.out.printf("%s: %d sea columns, %d with a land biome%n", a[k], sea, wrong);
        }
        ImageIO.write(img, "png", new File(a[2]));
    }

    static void map(String[] a) throws Exception {
        long seed = Long.parseLong(a[1]);
        ColumnSampler cs = sampler(seed);
        WaveWear ww = new WaveWear(cs);
        int n = 256, px = 2;
        BufferedImage img = new BufferedImage((a.length - 3) * (n * px + 8), n * px, BufferedImage.TYPE_INT_RGB);
        for (int k = 3; k < a.length; k++) {
            String[] p = a[k].split(",");
            int x0 = Integer.parseInt(p[0]) - n / 2, z0 = Integer.parseInt(p[1]) - n / 2;
            for (int z = 0; z < n; z++) for (int x = 0; x < n; x++) {
                int g = ww.ground(x0 + x, z0 + z), rgb;
                if (g == 0) rgb = 0x3355aa;
                else {
                    int v = Math.min(200, 70 + 2 * (g - 62));
                    rgb = v << 16 | v << 8 | v;
                    if (ww.crack(x0 + x, z0 + z) > 0.25) rgb = 0x805020;
                    WaveWear.Wear w = ww.at(x0 + x, z0 + z);
                    if (w != null) {
                        double d = Math.min(1, w.depth / 20);
                        rgb = w.kind == WaveWear.ARCH ? 0x30ff30 : w.kind == WaveWear.STACK ? 0xff30ff : w.kind == WaveWear.CAVE ? 0xffffff : 0xff0000 | (int) (220 * (1 - d)) << 8;
                    }
                }
                for (int q = 0; q < px * px; q++) img.setRGB((k - 3) * (n * px + 8) + x * px + q % px, z * px + q / px, rgb);
            }
        }
        ImageIO.write(img, "png", new File(a[2]));
    }
}
