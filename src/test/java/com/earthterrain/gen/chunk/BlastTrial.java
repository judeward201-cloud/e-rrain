package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.Grid;
import com.earthterrain.gen.core.Volcanoes.Volcano;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Locale;
import java.util.Random;

/**
 * Trial for the design of G4.1.1.12 and G4.1.1.13, not used by the mod: how many blocks a volcano loses with its top, and how far and
 * fast a pyroclastic flow runs over real block heights (looked at every 4 blocks).
 * gradlew runBiomeAudit -PauditMain=com.earthterrain.gen.chunk.BlastTrial --args="seed out.png x,z half-size share-of-height-lost"
 */
public final class BlastTrial {
    private static final int CELL = 4;
    /** Pyroclastic flow: parcels, seconds a step, slope on which it just keeps going, drag. */
    private static final int PARCELS = 3000;
    private static final double DT = 0.25, RUB = 0.1, DRAG = 0.0028, G = 10;

    public static void main(String[] a) throws Exception {
        long seed = Long.parseLong(a[0]);
        double share = Double.parseDouble(a[4]);
        int cx = Integer.parseInt(a[2].split(",")[0]), cz = Integer.parseInt(a[2].split(",")[1]), half = Integer.parseInt(a[3]), n = 2 * half / CELL;
        RiverScan.Source src = new RiverScan.Source(seed, Path.of("build/scan-regions-" + seed));
        ColumnSampler cs = new ColumnSampler(src);
        Volcano v = src.noise().volcanoes.in(cx - 500, cz - 500, cx + 500, cz + 500).get(0);
        int x0 = (int) v.x() - half, z0 = (int) v.z() - half;
        float[] y = new float[n * n], after = new float[n * n], came = new float[n * n], speed = new float[n * n];
        boolean[] water = new boolean[n * n];
        ColumnSampler.Column c = new ColumnSampler.Column();
        for (int j = 0; j < n; j++) for (int i = 0; i < n; i++) {
            cs.sample(x0 + i * CELL + 2, z0 + j * CELL + 2, c);
            y[j * n + i] = c.surfaceY;
            water[j * n + i] = c.waterTop > c.surfaceY;
        }
        // The side it breaks open to: where the ground at half the radius is lowest.
        double best = Double.MAX_VALUE, side = 0;
        for (int k = 0; k < 64; k++) {
            double t = k * Math.PI / 32, h = at(y, n, half + Math.cos(t) * v.radius() / 2, half + Math.sin(t) * v.radius() / 2);
            if (h < best) { best = h; side = t; }
        }
        double top = 0;
        for (double t = 0; t < 6.28; t += 0.05) for (double r = v.crater() * 0.6; r < v.crater() * 1.6; r += 4) top = Math.max(top, at(y, n, half + r * Math.cos(t), half + r * Math.sin(t)));
        double room = (0.09 + 0.25 * share) * v.radius(), floor = top - share * v.height();
        System.out.printf(Locale.ROOT, "%s%nhighest rim Y %.0f, new floor Y %.0f, half-width of the floor %.0f, opens toward %.0f degrees (0 = east, 90 = south)%n", v, top, floor, room, Math.toDegrees(side));
        double gone = 0, newTop = 0;
        int columns = 0, reach = 0;
        BitSet chunks = new BitSet();
        for (int j = 0; j < n; j++) for (int i = 0; i < n; i++) {
            double dx = i * CELL + 2 - half, dz = j * CELL + 2 - half, u = dx * Math.cos(side) + dz * Math.sin(side), w = -dx * Math.sin(side) + dz * Math.cos(side);
            double off = u > 0 ? Math.abs(w) : Math.hypot(u, w), bowl = floor - 0.03 * Math.max(0, u) + 1.1 * Math.max(0, off - room) + Math.max(0, u - 0.6 * v.radius());
            int k = j * n + i;
            after[k] = (float) Math.min(y[k], bowl);
            if (y[k] - after[k] >= 1) {
                gone += (y[k] - after[k]) * CELL * CELL;
                columns += CELL * CELL;
                chunks.set(j * CELL / 16 * 4096 + i * CELL / 16);
                reach = Math.max(reach, (int) Math.hypot(dx, dz));
            }
            if (Math.hypot(dx, dz) < v.crater() * 2) newTop = Math.max(newTop, after[k]);
        }
        System.out.printf(Locale.ROOT, "top lost: %,.0f blocks, %,d columns, %d chunks, up to %d blocks from the vent, highest point now Y %.0f%n", gone, columns, chunks.cardinality(), reach, newTop);
        for (int budget : new int[]{1500, 4000, 10000, 30000}) System.out.printf(Locale.ROOT, "  at %,d blocks a tick: %.1f minutes%n", budget, gone / budget / 1200);

        Arrays.fill(came, Float.MAX_VALUE);
        Random rnd = new Random(seed);
        long t0 = System.nanoTime(), steps = 0;
        double farthest = 0, longest = 0, fastest = 0;
        double[] ends = new double[PARCELS];
        for (int p = 0; p < PARCELS; p++) {
            // The column falls back over the open side, most of it near the middle; it goes on for 20 seconds.
            double t = side + rnd.nextGaussian() * 0.45, px = half + Math.cos(t) * v.crater() * 1.2, pz = half + Math.sin(t) * v.crater() * 1.2, vx = 12 * Math.cos(t), vz = 12 * Math.sin(t);
            double time = 20.0 * p / PARCELS;
            while (time < 240) {
                double gx = (at(after, n, px + 6, pz) - at(after, n, px - 6, pz)) / 12, gz = (at(after, n, px, pz + 6) - at(after, n, px, pz - 6)) / 12, s = Math.hypot(vx, vz);
                double f = s < 1e-6 ? 0 : Math.min(s, DT * (G * RUB + DRAG * s * s)) / Math.max(s, 1e-6);
                vx += -G * Grid.clamp(gx, -1.2, 1.2) * DT - vx * f + rnd.nextGaussian() * 0.5;
                vz += -G * Grid.clamp(gz, -1.2, 1.2) * DT - vz * f + rnd.nextGaussian() * 0.5;
                px += vx * DT; pz += vz * DT; time += DT; steps++;
                int i = (int) (px / CELL), j = (int) (pz / CELL);
                if (i < 2 || j < 2 || i >= n - 2 || j >= n - 2) break;
                s = Math.hypot(vx, vz);
                fastest = Math.max(fastest, s);
                for (int q = -1; q <= 1; q++) for (int r = -1; r <= 1; r++) {
                    int k = (j + q) * n + i + r;
                    came[k] = (float) Math.min(came[k], time);
                    speed[k] = (float) Math.max(speed[k], s);
                }
                if (s < 2.5) break;
            }
            ends[p] = Math.hypot(px - half, pz - half);
            farthest = Math.max(farthest, ends[p]);
            longest = Math.max(longest, time);
        }
        double ms = (System.nanoTime() - t0) / 1e6;
        int hit = 0;
        for (float f : came) if (f < Float.MAX_VALUE) hit += CELL * CELL;
        Arrays.sort(ends);
        System.out.printf(Locale.ROOT, "flow: %,d steps in %.0f ms, %,d columns hit, half of it ends within %.0f blocks, farthest %.0f; over after %.0f s, fastest %.0f blocks/s%n", steps, ms, hit, ends[PARCELS / 2], farthest, longest, fastest);
        for (int d = 500; d <= farthest; d += 500) {
            float first = Float.MAX_VALUE;
            for (int k = 0; k < came.length; k++) if (Math.abs(Math.hypot(k % n * CELL - half, k / n * CELL - half) - d) < 6) first = Math.min(first, came[k]);
            System.out.printf(Locale.ROOT, "  %d blocks from the vent after %.0f s%n", d, first);
        }

        int px = 600, gap = 12, head = 26;
        BufferedImage im = new BufferedImage(3 * px + 4 * gap, px + head + gap, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = im.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, im.getWidth(), im.getHeight());
        String[] names = {"Now", String.format(Locale.ROOT, "Top lost: %.1f million blocks", gone / 1e6), "Pyroclastic flow: yellow first, dark red after " + (int) longest + " s"};
        for (int m = 0; m < 3; m++) {
            float[] h = m == 0 ? y : after;
            for (int j = 0; j < px; j++) for (int i = 0; i < px; i++) {
                int gi = Math.min(n - 2, Math.max(1, i * n / px)), gj = Math.min(n - 2, Math.max(1, j * n / px)), k = gj * n + gi;
                double s = Grid.clamp(1 + 0.12 * (h[k + 1] - h[k - 1] + h[k + n] - h[k - n]), 0.3, 1.35);
                double[] col = water[k] ? new double[]{70, 130, 215} : y[k] - after[k] >= 1 && m > 0 ? new double[]{165, 155, 150} : new double[]{165, 180, 140};
                if (m == 2 && came[k] < Float.MAX_VALUE) {
                    double q = Math.sqrt(came[k] / longest);
                    col = new double[]{255 - 110 * q, 215 - 190 * q, 60 - 30 * q};
                }
                im.setRGB(gap + m * (px + gap) + i, head + j, new Color((int) Grid.clamp(col[0] * s, 0, 255), (int) Grid.clamp(col[1] * s, 0, 255), (int) Grid.clamp(col[2] * s, 0, 255)).getRGB());
            }
            g.setColor(Color.BLACK);
            g.drawString(names[m] + (m == 0 ? ", " + 2 * half + " blocks wide, north up" : ""), gap + m * (px + gap), head - 9);
        }
        javax.imageio.ImageIO.write(im, "png", new File(a[1]));
    }

    private static double at(float[] y, int n, double x, double z) {
        double u = Grid.clamp(x / CELL - 0.5, 0, n - 1.001), v = Grid.clamp(z / CELL - 0.5, 0, n - 1.001);
        int i = (int) u, j = (int) v, k = j * n + i;
        return Grid.lerp(Grid.lerp(y[k], y[k + 1], u - i), Grid.lerp(y[k + n], y[k + n + 1], u - i), v - j);
    }
}
