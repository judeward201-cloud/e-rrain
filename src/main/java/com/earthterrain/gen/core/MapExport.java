package com.earthterrain.gen.core;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.List;
import javax.imageio.ImageIO;

/** Renders region maps to PNG (no Minecraft classes). */
public final class MapExport {
    private MapExport() {}

    public static final List<String> LAYERS = List.of(
            "height", "before-erosion", "carved", "temperature", "sun", "wind", "rain", "flow", "biomes", "hand", "rock");

    public static void write(RegionMaps m, String layer, File file) throws IOException {
        file.getParentFile().mkdirs();
        ImageIO.write(render(m, layer), "png", file);
    }

    public static BufferedImage render(RegionMaps m, String layer) {
        int n = m.n;
        BufferedImage img = new BufferedImage(n, n, BufferedImage.TYPE_INT_RGB);
        for (int j = 0; j < n; j++) {
            for (int i = 0; i < n; i++) {
                int c = j * n + i;
                int rgb = switch (layer) {
                    case "before-erosion" -> heightColor(m.preHeight, n, i, j, m.cellSize);
                    case "carved" -> diverging(m.height[c] - m.preHeight[c], 150);
                    case "temperature" -> ramp((m.temp[c] * 50 - 15 + 30) / 60.0);
                    case "sun" -> ramp((m.sun[c] + 0.15) / 1.15);
                    case "wind" -> ramp(m.windSpeed[c]);
                    case "rain" -> blues(m.rain[c] / 1.2);
                    case "flow" -> m.height[c] <= 0 ? 0x101830 : blues(Math.log1p(m.flow[c]) / 8);
                    case "biomes" -> m.river[c] != 0 ? 0x3070ff : BiomeId.byId(m.biome[c]).color;
                    case "rock" -> m.height[c] <= 0 ? 0x102050 : ramp((m.rock[c] - 0.75) / 0.6);
                    case "hand" -> m.height[c] <= 0 ? 0x102050 : ramp(1 - Math.min(1, m.hand[c] / 60.0));
                    default -> {
                        int base = heightColor(m.height, n, i, j, m.cellSize);
                        if (m.isLake(c)) base = 0x3a78d0;
                        else if (m.river[c] != 0 && m.height[c] > 0) base = 0x2a60e0;
                        yield base;
                    }
                };
                img.setRGB(i, j, rgb);
            }
        }
        if (layer.equals("wind")) {
            java.awt.Graphics2D g = img.createGraphics();
            g.setColor(java.awt.Color.BLACK);
            for (int j = 8; j < n; j += 16) {
                for (int i = 8; i < n; i += 16) {
                    int c = j * n + i;
                    g.drawLine(i, j, (int) (i + m.windU[c] * 7), (int) (j + m.windV[c] * 7));
                    g.fillRect(i - 1, j - 1, 2, 2);
                }
            }
            g.dispose();
        }
        return img;
    }

    private static int heightColor(float[] h, int n, int i, int j, int cs) {
        double v = h[j * n + i];
        double shade = 1;
        if (v > 0) {
            double gx = Grid.gradX(h, n, i, j, cs), gz = Grid.gradZ(h, n, i, j, cs);
            shade = Grid.clamp(0.85 - 0.6 * (gx + gz), 0.35, 1.25);
        }
        int r, g, b;
        if (v <= 0) {
            double d = Grid.clamp(-v / 420, 0, 1);
            r = (int) (40 - 30 * d); g = (int) (90 - 60 * d); b = (int) (200 - 110 * d);
        } else if (v < 150) {
            double t = v / 150; r = (int) (80 + 60 * t); g = (int) (150 + 20 * t); b = (int) (70 + 10 * t);
        } else if (v < 700) {
            double t = (v - 150) / 550; r = (int) (140 + 20 * t); g = (int) (170 - 60 * t); b = (int) (80 + 20 * t);
        } else {
            double t = Math.min(1, (v - 700) / 900); r = (int) (160 + 95 * t); g = (int) (110 + 145 * t); b = (int) (100 + 155 * t);
        }
        return rgb(r * shade, g * shade, b * shade);
    }

    private static int ramp(double t) {
        t = Grid.clamp(t, 0, 1);
        double r = Grid.clamp(1.5 - Math.abs(4 * t - 3), 0, 1), g = Grid.clamp(1.5 - Math.abs(4 * t - 2), 0, 1),
                b = Grid.clamp(1.5 - Math.abs(4 * t - 1), 0, 1);
        return rgb(r * 255, g * 255, b * 255);
    }

    private static int blues(double t) {
        t = Grid.clamp(t, 0, 1);
        return rgb(240 - 220 * t, 240 - 160 * t, 220 - 40 * t);
    }

    private static int diverging(double v, double scale) {
        double t = Grid.clamp(v / scale, -1, 1);
        return t < 0 ? rgb(255, 255 * (1 + t), 255 * (1 + t)) : rgb(255 * (1 - t), 255 * (1 - t), 255);
    }

    private static int rgb(double r, double g, double b) {
        int ri = (int) Grid.clamp(r, 0, 255), gi = (int) Grid.clamp(g, 0, 255), bi = (int) Grid.clamp(b, 0, 255);
        return (ri << 16) | (gi << 8) | bi;
    }
}
