package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.Rocks;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Path;
import java.util.Arrays;
import javax.imageio.ImageIO;

/**
 * Hillshade of real block heights at 1 block per pixel, before (left) and after (right) the small relief and rocks of
 * G1.9.7 (rocks tinted: boulders red, outcrops orange; water blue).
 * gradlew runBiomeAudit -PauditMain=com.earthterrain.gen.chunk.DetailMap --args="seed size out.png x0,z0 slope0.6-0.8 ..."
 */
public final class DetailMap {
    /** Ground heights and rocks of a square. Kinds: 0 ground, 1 water, 2 boulder, 3 outcrop. */
    static final class Area {
        final int[] y, ground;
        final byte[] kind;
        final double[] slope;
        int boulders, outcrops;

        Area(ColumnSampler cs, int x0, int z0, int n, boolean detail) {
            y = new int[n * n]; kind = new byte[n * n]; slope = new double[n * n];
            cs.smallRelief = detail;
            ColumnSampler.Column c = new ColumnSampler.Column();
            for (int bz = 0; bz < n; bz += 16) for (int bx = 0; bx < n; bx += 16) {
                cs.prepareRivers(x0 + bx, z0 + bz, x0 + bx + 15, z0 + bz + 15);
                for (int z = bz; z < Math.min(n, bz + 16); z++) for (int x = bx; x < Math.min(n, bx + 16); x++) {
                    cs.sample(x0 + x, z0 + z, c);
                    int i = z * n + x;
                    boolean wet = c.waterTop > c.surfaceY;
                    y[i] = wet ? c.waterTop : c.surfaceY;
                    slope[i] = c.slope;
                    kind[i] = (byte) (wet ? 1 : 0);
                }
            }
            ground = y.clone();
            if (!detail) return;
            for (int cz = z0 >> 4; cz <= z0 + n - 1 >> 4; cz++) for (int cx = x0 >> 4; cx <= x0 + n - 1 >> 4; cx++) {
                for (Rocks.Rock r : Rocks.inChunk(cs.rm.noise(), cx, cz, new RockGround(cs.rm, cx, cz))) {
                    int rx = r.x() - x0, rz = r.z() - z0, m = r.reach();
                    if (rx < 0 || rz < 0 || rx >= n || rz >= n) continue;
                    if (r.boulder()) boulders++; else outcrops++;
                    int gy = ground[rz * n + rx];
                    for (int z = Math.max(0, rz - m); z <= Math.min(n - 1, rz + m); z++) for (int x = Math.max(0, rx - m); x <= Math.min(n - 1, rx + m); x++) {
                        int i = z * n + x, top = r.topY(x0 + x, z0 + z, gy, ground[i]);
                        if (top <= y[i]) continue;
                        y[i] = top;
                        kind[i] = (byte) (r.boulder() ? 2 : 3);
                    }
                }
            }
        }
    }

    /** The first spot in the regions around the origin whose mean map slope over n blocks is between lo and hi, dry: {x, z}, or null. */
    static int[] find(ColumnSampler cs, int n, double lo, double hi) {
        ColumnSampler.Column c = new ColumnSampler.Column();
        for (int z0 = -6144; z0 < 6144; z0 += n) for (int x0 = -6144; x0 < 6144; x0 += n) {
            double s = 0;
            boolean ok = true;
            for (int z = n / 8; z < n && ok; z += n / 4) for (int x = n / 8; x < n && ok; x += n / 4) {
                cs.sample(x0 + x, z0 + z, c);
                s += c.slope / 16;
                ok = c.waterTop == Integer.MIN_VALUE;
            }
            if (ok && s >= lo && s < hi) return new int[]{x0, z0};
        }
        return null;
    }

    public static void main(String[] a) throws Exception {
        long seed = Long.parseLong(a[0]);
        int n = Integer.parseInt(a[1]);
        ColumnSampler cs = new ColumnSampler(new RiverScan.Source(seed, Path.of("build/scan-regions-" + seed)));
        String[] pts = Arrays.copyOfRange(a, 3, a.length);
        BufferedImage im = new BufferedImage(2 * n + 4, pts.length * (n + 4), BufferedImage.TYPE_INT_RGB);
        for (int k = 0; k < pts.length; k++) {
            if (pts[k].startsWith("slope")) { // slope0.6-0.8
                String[] q = pts[k].substring(5).split("-");
                int[] f = find(cs, n, Double.parseDouble(q[0]), Double.parseDouble(q[1]));
                pts[k] = f[0] + "," + f[1];
            }
            String[] p = pts[k].split(",");
            int x0 = Integer.parseInt(p[0]), z0 = Integer.parseInt(p[1]);
            Area old = new Area(cs, x0, z0, n, false), neu = new Area(cs, x0, z0, n, true);
            draw(im, old, n, 0, k * (n + 4));
            draw(im, neu, n, n + 4, k * (n + 4));
            double d = 0, dm = 0, s = 0;
            int diff = 0;
            for (int i = 0; i < n * n; i++) {
                int e = Math.abs(neu.ground[i] - old.ground[i]);
                d += neu.ground[i] - old.ground[i]; dm = Math.max(dm, e); s += old.slope[i];
                if (e > 0) diff++;
            }
            System.out.printf("%s biome %s mean slope %.2f: columns changed %.0f%%, mean change %.2f, max %.0f, boulders %d, outcrops %d%n", pts[k],
                    cs.surfaceBiomeAt(x0 + n / 2, z0 + n / 2), s / (n * n), 100.0 * diff / (n * n), d / (n * n), dm, neu.boulders, neu.outcrops);
        }
        File out = new File(a[2]);
        out.getAbsoluteFile().getParentFile().mkdirs();
        ImageIO.write(im, "png", out);
    }

    private static void draw(BufferedImage im, Area ar, int n, int ox, int oz) {
        for (int z = 0; z < n; z++) for (int x = 0; x < n; x++) {
            int i = z * n + x, w = ar.y[z * n + Math.max(0, x - 1)], e = ar.y[z * n + Math.min(n - 1, x + 1)];
            int u = ar.y[Math.max(0, z - 1) * n + x], d = ar.y[Math.min(n - 1, z + 1) * n + x];
            double gx = (e - w) / 2.0, gz = (d - u) / 2.0, len = Math.sqrt(gx * gx + gz * gz + 1);
            double l = Math.max(0.05, (gx * 0.5 + gz * 0.5 + 0.7) / len);
            double[] col = switch (ar.kind[i]) {
                case 1 -> new double[]{60, 110, 200};
                case 2 -> new double[]{255, 90, 80};
                case 3 -> new double[]{255, 170, 60};
                default -> new double[]{200, 205, 190};
            };
            if (ar.kind[i] == 1) l = 1;
            int rgb = 0;
            for (double v : col) rgb = rgb << 8 | (int) Math.min(255, v * l);
            im.setRGB(ox + x, oz + z, rgb);
        }
    }
}
