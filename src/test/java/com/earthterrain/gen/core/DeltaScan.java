package com.earthterrain.gen.core;

import java.awt.image.BufferedImage;
import java.io.File;
import java.util.List;
import javax.imageio.ImageIO;

/**
 * Lists the deltas of the 2 x 2 plan tiles (131 x 131 km) round 0,0 per seed (G1.9.15.3), and the big river mouths without one.
 * gradlew runBiomeAudit -PauditMain=com.earthterrain.gen.core.DeltaScan --args="outdir seed ..." (a map per delta in outdir, or - for none)
 * --args="borders 1 40" lists deltas closer together than {@link Deltas#REACH} across a plan tile border, seeds 1 to 40.
 * --args="time seed rx,rz ..." compares region time without and with deltas.
 */
public final class DeltaScan {
    public static void main(String[] a) throws Exception {
        if (a[0].equals("time")) { time(a); return; }
        if (a[0].equals("borders")) { borders(Integer.parseInt(a[1]), Integer.parseInt(a[2])); return; }
        for (int k = 1; k < a.length; k++) {
            WorldNoise wn = new WorldNoise(Long.parseLong(a[k]), GenSettings.DEFAULT);
            int count = 0, mouths = 0;
            StringBuilder without = new StringBuilder();
            for (int tz = -1; tz <= 0; tz++) for (int tx = -1; tx <= 0; tx++) {
                List<ContinentalPlan.Segment> segs = wn.plan(tx, tz).segments;
                long t = System.nanoTime();
                List<Deltas.Delta> ds = wn.deltas.tile(tx, tz);
                double ms = (System.nanoTime() - t) / 1e6;
                System.out.printf("seed %s tile %d,%d: %d deltas, %.0f ms%n", a[k], tx, tz, ds.size(), ms);
                for (Deltas.Delta d : ds) {
                    count++;
                    System.out.printf("  delta %.0f, %.0f: flow %.0f, exposure %.2f, sediment %.0f M, land %.2f km2, %d mouths, %d channels, widest %.0f%n", d.x, d.z, d.flow, d.exposure, d.volume / 1e6, d.land / 1e6, d.mouths, d.branches.size(), 2 * d.branches.get(0).halfWidth()[33 + 4]);
                    if (!a[0].equals("-")) draw(wn, d, new File(a[0], a[k] + "_" + (int) d.x + "_" + (int) d.z + ".png"));
                }
                for (ContinentalPlan.Segment s : segs) {
                    if (s.next() >= 0 || s.flow() < Deltas.MIN_FLOW || wn.deltas.ground(s.bx(), s.bz()) > 0) continue;
                    mouths++;
                    if (ds.stream().anyMatch(d -> d.x == s.bx() && d.z == s.bz())) continue;
                    double e = wn.deltas.exposure(s.bx(), s.bz()), out = 0;
                    for (int q = 0; q < 16; q++) out = Math.min(out, wn.deltas.ground(s.bx() + 600 * Math.cos(q * Math.PI / 8), s.bz() + 600 * Math.sin(q * Math.PI / 8)));
                    without.append(String.format("  none %.0f, %.0f: flow %.0f, exposure %.2f, sediment %.0f M, deepest within 600: %.0f%s%n", s.bx(), s.bz(), s.flow(), e, wn.deltas.volume(segs, s, e) / 1e6, out, s.fjord(ContinentalPlan.CARVE_PIECES - 1) ? ", fjord" : ""));
                }
            }
            System.out.printf("seed %s: %d deltas at %d big mouths%n%s", a[k], count, mouths, without);
        }
    }

    /** Pairs of big mouths across the borders of the tiles round 0,0, and which of them have deltas. */
    private static void borders(int from, int to) {
        for (int seed = from; seed <= to; seed++) {
            WorldNoise wn = new WorldNoise(seed, GenSettings.DEFAULT);
            List<ContinentalPlan.Segment> big = new java.util.ArrayList<>();
            List<Deltas.Delta> ds = new java.util.ArrayList<>();
            for (int t = 0; t < 4; t++) {
                for (ContinentalPlan.Segment s : wn.plan(t % 2 - 1, t / 2 - 1).segments) if (s.next() < 0 && s.flow() >= Deltas.MIN_FLOW && wn.deltas.ground(s.bx(), s.bz()) <= 0) big.add(s);
            }
            for (ContinentalPlan.Segment s : big) for (ContinentalPlan.Segment o : big) {
                if (s.tx() == o.tx() && s.tz() == o.tz() || Deltas.BIGGEST.compare(s, o) >= 0 || Math.hypot(s.bx() - o.bx(), s.bz() - o.bz()) >= Deltas.REACH) continue;
                if (ds.isEmpty()) for (int t = 0; t < 4; t++) ds.addAll(wn.deltas.tile(t % 2 - 1, t / 2 - 1));
                System.out.printf("seed %d: (%.0f,%.0f) flow %.0f delta %b, (%.0f,%.0f) flow %.0f delta %b%n", seed, s.bx(), s.bz(), s.flow(), ds.stream().anyMatch(d -> d.x == s.bx() && d.z == s.bz()),
                        o.bx(), o.bz(), o.flow(), ds.stream().anyMatch(d -> d.x == o.bx() && d.z == o.bz()));
            }
        }
    }

    /** The delta alone on the ground before erosion, 8 blocks per pixel. */
    private static void draw(WorldNoise wn, Deltas.Delta d, File f) throws Exception {
        int px = 2 * Deltas.REACH / 8;
        BufferedImage img = new BufferedImage(px, px, BufferedImage.TYPE_INT_RGB);
        for (int j = 0; j < px; j++) for (int i = 0; i < px; i++) {
            double x = d.x - Deltas.REACH + i * 8, z = d.z - Deltas.REACH + j * 8, b = wn.deltas.ground(x, z);
            double h = Deltas.shape(List.of(d), x, z, b + Math.max(0, d.sediment(x, z)), wn.surface.noise(x / 37 + 900, z / 37), 0);
            int v = (int) Grid.clamp(-h * 4, 0, 160), g = (int) Grid.clamp(h * 40, 0, 90);
            img.setRGB(i, j, h < -0.7 ? (60 - v / 4) << 16 | (170 - v) << 8 | (235 - v / 2) : b > 0 ? 0x9a8f60 : (90 + g) << 16 | (150 + g) << 8 | 70);
        }
        f.getAbsoluteFile().getParentFile().mkdirs();
        ImageIO.write(img, "png", f);
    }

    /** CPU time of this thread, the best of three runs each, plan and deltas already made. */
    private static void time(String[] a) {
        var clock = java.lang.management.ManagementFactory.getThreadMXBean();
        WorldNoise wn = new WorldNoise(Long.parseLong(a[1]), GenSettings.DEFAULT);
        for (int i = 2; i < a.length; i++) {
            int rx = Integer.parseInt(a[i].split(",")[0]), rz = Integer.parseInt(a[i].split(",")[1]);
            double[] best = {1e9, 1e9};
            for (int run = 0; run < 4; run++) for (int on = 0; on < 2; on++) {
                Deltas.ENABLED = on == 1;
                long t = clock.getCurrentThreadCpuTime();
                RegionPipeline.generate(wn, GenSettings.DEFAULT, rx, rz);
                if (run > 0) best[on] = Math.min(best[on], (clock.getCurrentThreadCpuTime() - t) / 1e6);
            }
            System.out.printf("region %d,%d: %.0f ms without, %.0f ms with%n", rx, rz, best[0], best[1]);
        }
    }
}
