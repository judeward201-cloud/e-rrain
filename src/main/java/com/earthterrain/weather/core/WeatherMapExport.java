package com.earthterrain.weather.core;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.List;
import javax.imageio.ImageIO;

/** Renders the live atmosphere to PNG ({@code /tc map weather <layer>} and the headless WeatherTool). */
public final class WeatherMapExport {
    private WeatherMapExport() {}

    public static final List<String> LAYERS = List.of(
            "overview", "temperature", "pressure", "wind", "humidity", "clouds", "precip", "snow", "soil", "instability", "fog", "jet");

    /** Pixels per atmosphere cell. */
    public static final int SCALE = 16;

    public static void write(AtmosphereGrid g, String layer, File file) throws IOException {
        file.getAbsoluteFile().getParentFile().mkdirs();
        ImageIO.write(render(g, layer), "png", file);
    }

    /** Where the map is and how large, for the command's message: its centre in blocks, blocks per pixel and width. */
    public static String describe(AtmosphereGrid g) {
        int width = g.n * g.cs;
        return String.format(java.util.Locale.ROOT, "centre %d, %d; %s blocks per pixel, %d blocks wide; north is up",
                g.originX + width / 2, g.originZ + width / 2,
                g.cs % SCALE == 0 ? Integer.toString(g.cs / SCALE) : Double.toString((double) g.cs / SCALE), width);
    }

    public static BufferedImage render(AtmosphereGrid g, String layer) {
        int n = g.n, w = n * SCALE;
        if (layer.equals("jet")) return renderJet(g);
        BufferedImage img = new BufferedImage(w, w, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < w; y++) {
            for (int x = 0; x < w; x++) {
                // Smooth render: sample bilinearly between cell centres.
                double bx = g.originX + (x + 0.5) * g.cs / SCALE, bz = g.originZ + (y + 0.5) * g.cs / SCALE;
                int k = g.cellAt(bx, bz);
                int base = g.isWater(k) ? 0x1c3a6e : 0x3d6b35;
                int rgb = switch (layer) {
                    case "temperature" -> ramp((g.sampleAt(g.t, bx, bz) + 30) / 70.0);
                    case "pressure" -> diverging(g.sampleAt(g.p, bx, bz) - 1013, 20);
                    case "wind" -> ramp(Math.hypot(g.sampleAt(g.u, bx, bz), g.sampleAt(g.v, bx, bz)) / 1.5);
                    case "humidity" -> blues(g.sampleAt(g.q, bx, bz) / 25.0);
                    case "clouds" -> mix(base, 0xf4f4f4, g.sampleAt(g.cover, bx, bz));
                    case "precip" -> precipColor(g, k, g.sampleAt(g.precip, bx, bz), base);
                    case "snow" -> mix(base, 0xffffff, Math.min(1, g.sampleAt(g.snow, bx, bz) / 40.0));
                    case "soil" -> mix(0xb08850, 0x205030, g.sampleAt(g.soil, bx, bz));
                    case "instability" -> ramp(g.sampleAt(g.instab, bx, bz) / 15.0);
                    case "fog" -> mix(base, 0xd0d0d8, g.sampleAt(g.fog, bx, bz));
                    default -> overview(g, k, bx, bz, base);
                };
                img.setRGB(x, y, rgb);
            }
        }
        if (layer.equals("wind") || layer.equals("pressure") || layer.equals("overview")) drawArrows(g, img);
        if (layer.equals("pressure") || layer.equals("overview")) drawLows(g, img);
        return img;
    }

    /** Jet layer: speed over land/sea, the core in white, arrows along the jet. Sampled every 4 px. */
    static BufferedImage renderJet(AtmosphereGrid g) {
        int w = g.n * SCALE, st = 4, m = w / st + 1;
        double px = (double) g.cs / SCALE;
        double[] sp = new double[m * m], dist = new double[m * m], ju = new double[m * m], jv = new double[m * m];
        for (int j = 0; j < m; j++) {
            for (int i = 0; i < m; i++) {
                JetStream.Sample s = g.jetAt(g.originX + (i * st + 0.5) * px, g.originZ + (j * st + 0.5) * px);
                int c = j * m + i;
                if (s != null) { sp[c] = s.speed; dist[c] = s.distance; ju[c] = s.u; jv[c] = s.v; }
                else dist[c] = Double.POSITIVE_INFINITY;
            }
        }
        BufferedImage img = new BufferedImage(w, w, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < w; y++) {
            for (int x = 0; x < w; x++) {
                double bx = g.originX + (x + 0.5) * px, bz = g.originZ + (y + 0.5) * px;
                int c = (y / st) * m + x / st;
                img.setRGB(x, y, jetColor(g.isWater(g.cellAt(bx, bz)), sp[c], dist[c], px * st));
            }
        }
        for (int j = 8; j < m; j += 16) {
            for (int i = 8; i < m; i += 16) {
                int c = j * m + i;
                if (sp[c] > 0.5) arrow(img, i * st, j * st, ju[c] / sp[c], jv[c] / sp[c], 0x101010);
            }
        }
        return img;
    }

    /** Colour of one jet-map pixel; the core (within 3/4 of a sample step) is white. */
    public static int jetColor(boolean water, double speed, double distance, double step) {
        if (Math.abs(distance) < step * 0.75) return 0xffffff;
        int base = water ? 0x1c3a6e : 0x3d6b35;
        double f = speed / JetStream.CORE_SPEED;
        return mix(base, ramp(f), Math.min(1, f * 2));
    }

    public static void arrow(BufferedImage img, int x0, int y0, double dx, double dy, int rgb) {
        for (int t = -10; t <= 10; t++) setSafe(img, (int) Math.round(x0 + dx * t), (int) Math.round(y0 + dy * t), rgb);
        for (int t = 1; t <= 5; t++) {
            setSafe(img, (int) Math.round(x0 + dx * (10 - t) - dy * t * 0.6), (int) Math.round(y0 + dy * (10 - t) + dx * t * 0.6), rgb);
            setSafe(img, (int) Math.round(x0 + dx * (10 - t) + dy * t * 0.6), (int) Math.round(y0 + dy * (10 - t) - dx * t * 0.6), rgb);
        }
    }

    private static void setSafe(BufferedImage img, int x, int y, int rgb) {
        if (x >= 0 && y >= 0 && x < img.getWidth() && y < img.getHeight()) img.setRGB(x, y, rgb);
    }

    private static int overview(AtmosphereGrid g, int k, double bx, double bz, int base) {
        int rgb = mix(base, 0xffffff, Math.min(1, g.sampleAt(g.snow, bx, bz) / 30.0));
        rgb = mix(rgb, 0xe8e8ec, 0.85 * g.sampleAt(g.cover, bx, bz));
        float pr = g.sampleAt(g.precip, bx, bz);
        if (pr > NearestRain.MIN) rgb = precipColor(g, k, pr, rgb);
        return mix(rgb, 0xc8c8d0, 0.7 * g.sampleAt(g.fog, bx, bz));
    }

    private static int precipColor(AtmosphereGrid g, int k, double pr, int base) {
        if (pr <= NearestRain.MIN) return base;
        int col = switch (g.ptype[k]) {
            case AtmosphereGrid.SNOW -> 0xb0e0ff;
            case AtmosphereGrid.SLEET -> 0x90a0ff;
            case AtmosphereGrid.FREEZING_RAIN -> 0xff60c0;
            case AtmosphereGrid.HAIL -> 0xff3030;
            default -> pr > 1 ? 0xe0c020 : pr > 0.5 ? 0x20a040 : 0x3070e0; // radar style: light → heavy
        };
        return mix(base, col, 0.35 + 0.65 * Math.min(1, pr));
    }

    private static void drawArrows(AtmosphereGrid g, BufferedImage img) {
        Graphics2D gr = img.createGraphics();
        gr.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        gr.setColor(new Color(0, 0, 0, 150));
        gr.setStroke(new BasicStroke(1.2f));
        for (int j = 1; j < g.n; j += 2) for (int i = 1; i < g.n; i += 2) {
            int k = j * g.n + i;
            double cx = (i + 0.5) * SCALE, cy = (j + 0.5) * SCALE;
            double ex = cx + g.u[k] * SCALE * 1.2, ey = cy + g.v[k] * SCALE * 1.2;
            gr.drawLine((int) cx, (int) cy, (int) ex, (int) ey);
            gr.fillOval((int) ex - 2, (int) ey - 2, 4, 4);
        }
        gr.dispose();
    }

    private static void drawLows(AtmosphereGrid g, BufferedImage img) {
        Graphics2D gr = img.createGraphics();
        gr.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        gr.setStroke(new java.awt.BasicStroke(3f));
        for (AtmosphereGrid.Low l : g.activeLows()) {
            if (Fronts.strength(l) <= 0.2) continue;
            double[][] d = Fronts.directions(l, g.settings.spin());
            double[] len = {Fronts.coldLength(l), Fronts.warmLength(l)};
            Color[] col = {new Color(30, 60, 220), new Color(220, 40, 40)};
            for (int f = 0; f < 2; f++) {
                double s0 = 0.2 * l.radius;
                int x0 = (int) ((l.x + d[f][0] * s0 - g.originX) / g.cs * SCALE), y0 = (int) ((l.z + d[f][1] * s0 - g.originZ) / g.cs * SCALE);
                int x1 = (int) ((l.x + d[f][0] * len[f] - g.originX) / g.cs * SCALE), y1 = (int) ((l.z + d[f][1] * len[f] - g.originZ) / g.cs * SCALE);
                gr.setColor(col[f]);
                gr.drawLine(x0, y0, x1, y1);
                for (int m = 1; m <= 4; m++) { // front symbols: triangles (cold) or dots (warm)
                    int mx = x0 + (x1 - x0) * m / 5, my = y0 + (y1 - y0) * m / 5;
                    if (f == 0) gr.fillPolygon(new int[] {mx - 5, mx + 5, mx}, new int[] {my + 4, my + 4, my - 6}, 3);
                    else gr.fillOval(mx - 5, my - 5, 10, 10);
                }
            }
        }
        for (AtmosphereGrid.Low l : g.activeLows()) {
            int x = (int) ((l.x - g.originX) / g.cs * SCALE), y = (int) ((l.z - g.originZ) / g.cs * SCALE);
            gr.setColor(l.tropical ? new Color(200, 0, 160) : new Color(200, 0, 0));
            gr.setFont(gr.getFont().deriveFont(java.awt.Font.BOLD, 16f));
            gr.drawString("L", x - 5, y + 6);
            gr.drawString(String.format("%.0f", 1013 - l.depth), x + 8, y + 6);
        }
        gr.dispose();
    }

    static int mix(int a, int b, double f) {
        f = Math.max(0, Math.min(1, f));
        int r = (int) (((a >> 16) & 255) * (1 - f) + ((b >> 16) & 255) * f);
        int gg = (int) (((a >> 8) & 255) * (1 - f) + ((b >> 8) & 255) * f);
        int bb = (int) ((a & 255) * (1 - f) + (b & 255) * f);
        return (r << 16) | (gg << 8) | bb;
    }

    static int ramp(double f) {
        f = Math.max(0, Math.min(1, f));
        int[] stops = {0x2030a0, 0x30a0e0, 0x40c060, 0xe0e040, 0xe06020, 0x900010};
        double s = f * (stops.length - 1);
        int i = Math.min(stops.length - 2, (int) s);
        return mix(stops[i], stops[i + 1], s - i);
    }

    static int blues(double f) {
        return mix(0xf0e8d0, 0x103080, f);
    }

    static int diverging(double v, double range) {
        double f = Math.max(-1, Math.min(1, v / range));
        return f < 0 ? mix(0xf0f0f0, 0xc02020, -f) : mix(0xf0f0f0, 0x2040c0, f);
    }
}
