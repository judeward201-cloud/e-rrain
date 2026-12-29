package com.earthterrain.flood;

import com.earthterrain.flood.core.FloodSim;
import com.earthterrain.gen.chunk.ColumnSampler;
import com.earthterrain.gen.chunk.RiverScan;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;

/**
 * Draws a river flood over the mod's own ground (cells of 2 x 2 blocks, one pixel each) and times the simulation. Water comes in where a
 * river enters the square and leaves over its other edges. Four pictures: before, at the end of the peak, at the highest water, and at the end.
 * gradlew runBiomeAudit -PauditMain=com.earthterrain.flood.FloodMap --args="seed x0 z0 size out.png [peak blocks³/s] [minutes] [source x,z]"
 */
public final class FloodMap {
    public static void main(String[] a) throws Exception {
        long seed = Long.parseLong(a[0]);
        int x0 = Integer.parseInt(a[1]), z0 = Integer.parseInt(a[2]), n = Integer.parseInt(a[3]) / 128 * 64;
        double peak = a.length > 5 ? Double.parseDouble(a[5]) : 600, seconds = 60 * (a.length > 6 ? Double.parseDouble(a[6]) : 20), dt = 0.25;
        long t0 = System.nanoTime();
        ColumnSampler cs = new ColumnSampler(new RiverScan.Source(seed, Path.of("build/scan-regions-" + seed)));
        float[] h = new float[n * n];
        byte[] wet = new byte[n * n]; // 1 river, 2 lake, 3 sea
        ColumnSampler.Column c = new ColumnSampler.Column();
        for (int bz = 0; bz < n; bz += 8) for (int bx = 0; bx < n; bx += 8) {
            int wx = x0 + 2 * bx, wz = z0 + 2 * bz;
            cs.prepareRivers(wx, wz, wx + 15, wz + 15);
            for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                cs.sample(wx + x, wz + z, c);
                int k = (bz + z / 2) * n + bx + x / 2;
                boolean w = c.waterTop > c.surfaceY;
                h[k] += (Math.max(c.waterTop, c.surfaceY) + 1) / 4f;
                if (w) wet[k] = (byte) (c.river ? 1 : c.waterTop > ColumnSampler.SEA_TOP ? 2 : 3);
            }
        }
        System.out.printf("ground of %d x %d cells: %.1f s%n", n, n, (System.nanoTime() - t0) / 1e9);

        int source = -1;
        if (a.length > 7) {
            String[] p = a[7].split(",");
            source = (Integer.parseInt(p[1]) - z0) / 2 * n + (Integer.parseInt(p[0]) - x0) / 2;
        } else { // the river that enters highest, by the river cells round the point where it comes in
            double best = 0;
            for (int z = 12; z < n - 12; z++) for (int x = 12; x < n - 12; x++) {
                if (x != 12 && z != 12 && x != n - 13 && z != n - 13 || wet[z * n + x] != 1) continue;
                if (Math.min(x, n - 1 - x) + Math.min(z, n - 1 - z) < 80) continue; // not in a corner
                int wide = 0;
                for (int j = -10; j <= 10; j++) for (int i = -10; i <= 10; i++) if (wet[(z + j) * n + x + i] == 1) wide++;
                double score = wide + 4 * (h[z * n + x] - 63);
                if (score > best) { best = score; source = z * n + x; }
            }
        }
        if (source < 0) throw new IllegalStateException("no river comes in here");
        List<int[]> in = new ArrayList<>();
        for (int j = -10; j <= 10; j++) for (int i = -10; i <= 10; i++) {
            int k = source + j * n + i;
            if (k >= 0 && k < n * n && wet[k] == wet[source]) in.add(new int[] {k % n, k / n});
        }

        FloodSim s = new FloodSim((tx, tz, out) -> {
            if (tx < 0 || tz < 0 || tx >= n / 64 || tz >= n / 64) return false;
            for (int j = 0; j < 64; j++) System.arraycopy(h, (tz * 64 + j) * n + tx * 64, out, j * 64, 64);
            return true;
        }, 2, 0.04, 4000);
        for (int k = 0; k < n * n; k++) {
            int x = k % n, z = k / n;
            if (Math.hypot(x - source % n, z - source / n) < 110) continue; // the water may not leave where it comes in
            if (wet[k] == 3 || x == 0 || z == 0 || x == n - 1 || z == n - 1) s.hold(x, z, h[k]);
        }
        BufferedImage[] shots = new BufferedImage[4];
        shots[0] = draw(s, h, wet, n, null, "before");
        float[] most = new float[n * n];
        int steps1 = 0;
        double busy = 0, cells = 0, worst = 0, fastest = 0;
        int steps = (int) (seconds / dt);
        for (int i = 0; i < steps; i++) {
            double t = i * dt / seconds, q = peak * (t < 0.15 ? t / 0.15 : t < 0.4 ? 1 : Math.max(0, 1 - (t - 0.4) / 0.2));
            for (int[] p : in) s.add(p[0], p[1], q * dt / in.size());
            long t1 = System.nanoTime();
            steps1 += s.advance(dt, 0.0625, dt);
            double ms = (System.nanoTime() - t1) / 1e6;
            if (i > 400) { busy += ms; cells += s.awakeTiles(); worst = Math.max(worst, ms); }
            if (i % 40 == 0) for (int k = 0; k < n * n; k++) {
                if (wet[k] != 3) most[k] = Math.max(most[k], (float) s.depth(k % n, k / n));
                fastest = Math.max(fastest, Math.hypot(s.speedX(k % n, k / n), s.speedZ(k % n, k / n)));
            }
            if (i == (int) (0.4 * steps)) shots[1] = draw(s, h, wet, n, null, String.format("after %.0f min, %.0f blocks\u00b3/s", i * dt / 60, peak));
            if (i % 480 == 0) System.out.printf("%5.1f min: in %.0f, water %.0f, out %.0f, awake %d of %d tiles%n", i * dt / 60, q, s.volume(), s.removed(), s.awakeTiles(), s.tileCount());
        }
        shots[2] = draw(s, h, wet, n, most, "highest water");
        shots[3] = draw(s, h, wet, n, null, String.format("after %.0f min", seconds / 60));
        System.out.printf("source %d,%d; one thread: %.2f ms per 0.25 s in %.1f steps (worst %.1f), %.3f ms per awake tile in that time, %.1f awake on average; fastest water %.1f blocks/s%n",
                x0 + 2 * (source % n), z0 + 2 * (source / n), busy / (steps - 401), (double) steps1 / steps, worst, busy / cells, cells / (steps - 401), fastest);
        double area = 0, deep = 0;
        for (int k = 0; k < n * n; k++) if (wet[k] == 0 && most[k] > 0.1) { area += 4; deep = Math.max(deep, most[k]); }
        System.out.printf("dry land flooded: %.0f blocks², deepest %.1f; water in %.0f, balance off by %.4f%n", area, deep, s.added(), s.added() - s.removed() - s.volume());

        BufferedImage im = new BufferedImage(2 * n + 4, 2 * n + 4, BufferedImage.TYPE_INT_RGB);
        for (int k = 0; k < 4; k++) im.createGraphics().drawImage(shots[k], k % 2 * (n + 4), k / 2 * (n + 4), null);
        File out = new File(a[4]);
        out.getAbsoluteFile().getParentFile().mkdirs();
        ImageIO.write(im, "png", out);
    }

    private static final int[] DEPTHS = {0xffe08a, 0xffa94d, 0xf0653a, 0xc22f55, 0x7a1f6b};
    private static final double[] UPTO = {0.5, 1, 2, 4, 1e9};

    private static BufferedImage draw(FloodSim s, float[] h, byte[] wet, int n, float[] most, String title) {
        BufferedImage im = new BufferedImage(n, n, BufferedImage.TYPE_INT_RGB);
        for (int z = 0; z < n; z++) for (int x = 0; x < n; x++) {
            int k = z * n + x;
            double gx = (h[z * n + Math.min(n - 1, x + 1)] - h[z * n + Math.max(0, x - 1)]) / 4, gz = (h[Math.min(n - 1, z + 1) * n + x] - h[Math.max(0, z - 1) * n + x]) / 4;
            double l = Math.max(0.25, Math.min(1.25, (gx * 0.6 + gz * 0.6 + 0.8) / Math.sqrt(gx * gx + gz * gz + 1) / 0.8));
            double d = most != null ? most[k] : s.depth(x, z);
            int rgb = wet[k] != 0 ? 0x4a86c8 : 0xa9b89a;
            if (d > 0.05 && wet[k] != 3) {
                int b = 0;
                while (d > UPTO[b]) b++;
                rgb = DEPTHS[b];
                l = 0.75 + 0.25 * l;
            }
            if (wet[k] != 0 && rgb == 0x4a86c8) l = 1;
            int r = 0;
            for (int sh = 16; sh >= 0; sh -= 8) r = r << 8 | (int) Math.min(255, (rgb >> sh & 255) * l);
            im.setRGB(x, z, r);
        }
        Graphics2D g = im.createGraphics();
        g.setColor(new Color(0, 0, 0, 170));
        g.fillRect(0, 0, 330, 34);
        g.setColor(Color.WHITE);
        g.drawString(title, 6, 13);
        String[] names = {"to 0.5", "1", "2", "4", "deeper"};
        for (int b = 0; b < 5; b++) {
            g.setColor(new Color(DEPTHS[b]));
            g.fillRect(6 + b * 62, 20, 10, 10);
            g.setColor(Color.WHITE);
            g.drawString(names[b], 19 + b * 62, 30);
        }
        return im;
    }
}
