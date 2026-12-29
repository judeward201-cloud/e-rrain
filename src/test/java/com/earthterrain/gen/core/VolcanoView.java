package com.earthterrain.gen.core;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.HashMap;
import java.util.Map;

/**
 * A picture of one place after erosion (G4.1.1): shaded map without and with volcanoes, and under it the ground west to east
 * through the middle. gradlew runBiomeAudit -PauditMain=com.earthterrain.gen.core.VolcanoView --args="seed out.png x,z half-size"
 */
public final class VolcanoView {
    private static final int SIDE = 520, GAP = 20, TOP = 30, GRAPH = 260;

    /** Worn ground and lakes of the regions around a place, blocks above the sea. */
    private record Ground(WorldNoise wn, Map<Long, RegionMaps> regions) {
        RegionMaps region(int gi, int gj, int inner) {
            int rx = Math.floorDiv(gi, inner), rz = Math.floorDiv(gj, inner);
            return regions.computeIfAbsent((long) rx << 32 ^ rz & 0xFFFFFFFFL, k -> RegionPipeline.generate(wn, GenSettings.DEFAULT, rx, rz));
        }

        double cell(int gi, int gj) {
            RegionMaps m = region(gi, gj, GenSettings.DEFAULT.regionSize() / GenSettings.DEFAULT.cellSize());
            return m.height[m.index(gi, gj)];
        }

        double at(double x, double z) {
            int cs = GenSettings.DEFAULT.cellSize();
            double u = x / cs - 0.5, v = z / cs - 0.5;
            int i = (int) Math.floor(u), j = (int) Math.floor(v);
            return Grid.lerp(Grid.lerp(cell(i, j), cell(i + 1, j), u - i), Grid.lerp(cell(i, j + 1), cell(i + 1, j + 1), u - i), v - j);
        }

        /** Lake level at a point, or NaN. */
        double lake(double x, double z) {
            int cs = GenSettings.DEFAULT.cellSize(), i = (int) Math.floor(x / cs), j = (int) Math.floor(z / cs);
            RegionMaps m = region(i, j, GenSettings.DEFAULT.regionSize() / cs);
            return m.lakeSurface[m.index(i, j)];
        }
    }

    public static void main(String[] a) throws Exception {
        long seed = Long.parseLong(a[0]);
        String[] q = a[2].split(",");
        double cx = Double.parseDouble(q[0]), cz = Double.parseDouble(q[1]), half = Double.parseDouble(a[3]);
        BufferedImage img = new BufferedImage(2 * SIDE + 3 * GAP, TOP + SIDE + 40 + GRAPH + 40, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, img.getWidth(), img.getHeight());
        double[][] line = new double[2][img.getWidth() - 2 * GAP - 40], lake = new double[2][line[0].length];
        for (int k = 0; k < 2; k++) {
            Volcanoes.ENABLED = k == 1;
            Ground ground = new Ground(new WorldNoise(seed, GenSettings.DEFAULT), new HashMap<>());
            int x0 = GAP + k * (SIDE + GAP);
            double step = 2 * half / SIDE;
            for (int j = 0; j < SIDE; j++) for (int i = 0; i < SIDE; i++) {
                double x = cx - half + (i + 0.5) * step, z = cz - half + (j + 0.5) * step;
                img.setRGB(x0 + i, TOP + j, colour(ground, x, z));
            }
            for (int i = 0; i < line[k].length; i++) {
                double x = cx - half + (i + 0.5) * 2 * half / line[k].length;
                line[k][i] = ground.at(x, cz);
                lake[k][i] = ground.lake(x, cz);
            }
            g.setColor(Color.BLACK);
            g.drawString(k == 0 ? "Without volcanoes" : "With volcanoes (as on main)", x0, TOP - 10);
            g.setColor(new Color(200, 0, 0));
            g.drawLine(x0, TOP + SIDE / 2, x0 + 12, TOP + SIDE / 2);
            g.drawLine(x0 + SIDE - 12, TOP + SIDE / 2, x0 + SIDE, TOP + SIDE / 2);
        }
        Volcanoes.ENABLED = true;
        graph(g, line, lake, TOP + SIDE + 40, String.format("Ground west to east between the red marks (block Y): grey without, black with volcanoes. Seed %d, middle %s, %.0f blocks wide", seed, a[2], 2 * half));
        File out = new File(a[1]).getAbsoluteFile();
        out.getParentFile().mkdirs();
        javax.imageio.ImageIO.write(img, "png", out);
        System.out.println(out);
    }

    private static int colour(Ground ground, double x, double z) {
        double h = ground.at(x, z), lake = ground.lake(x, z);
        if (h <= 0) {
            float d = (float) Grid.clamp(-h / 250, 0, 1);
            return new Color(0.45f - 0.35f * d, 0.7f - 0.45f * d, 0.9f - 0.4f * d).getRGB();
        }
        if (!Double.isNaN(lake) && lake > h) return new Color(60, 120, 210).getRGB();
        double d = 16, shade = 1 + ((ground.at(x + d, z + d) - ground.at(x - d, z - d)) / (2 * d)) * 1.1;
        double t = Grid.clamp(h / 600, 0, 1);
        double[] c = {Grid.lerp(120, 225, t), Grid.lerp(160, 205, t), Grid.lerp(100, 185, t)};
        for (int i = 0; i < 3; i++) c[i] = Grid.clamp(c[i] * Grid.clamp(shade, 0.35, 1.3), 0, 255);
        return new Color((int) c[0], (int) c[1], (int) c[2]).getRGB();
    }

    private static void graph(Graphics2D g, double[][] line, double[][] lake, int y0, String title) {
        double lo = 0, hi = 0;
        for (double[] l : line) for (double h : l) { lo = Math.min(lo, h); hi = Math.max(hi, h); }
        double span = Math.max(1, hi - lo), base = lo;
        int left = GAP + 40;
        java.util.function.DoubleUnaryOperator y = h -> y0 + GRAPH - (h - base) / span * GRAPH;
        g.setColor(Color.BLACK);
        g.drawString(title, GAP, y0 - 14);
        for (int h = (int) Math.ceil((lo + 63) / 100) * 100; h <= hi + 63; h += 100) {
            int p = (int) y.applyAsDouble(h - 63);
            g.setColor(new Color(225, 225, 225));
            g.drawLine(left, p, left + line[0].length, p);
            g.setColor(Color.BLACK);
            g.drawString("" + h, GAP, p + 4);
        }
        g.setColor(new Color(60, 120, 210));
        g.drawLine(left, (int) y.applyAsDouble(0), left + line[0].length, (int) y.applyAsDouble(0));
        for (int i = 0; i < line[1].length; i++) if (lake[1][i] > line[1][i]) g.drawLine(left + i, (int) y.applyAsDouble(lake[1][i]), left + i, (int) y.applyAsDouble(line[1][i]));
        for (int k = 0; k < 2; k++) {
            g.setColor(k == 0 ? new Color(160, 160, 160) : Color.BLACK);
            g.setStroke(new java.awt.BasicStroke(2));
            for (int i = 1; i < line[k].length; i++) g.drawLine(left + i - 1, (int) y.applyAsDouble(line[k][i - 1]), left + i, (int) y.applyAsDouble(line[k][i]));
        }
    }
}
