package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.FloodZones;
import com.earthterrain.gen.core.RegionMaps;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import javax.imageio.ImageIO;

/**
 * Draws the flood zones ({@link FloodZones}, G1.7.1.2) over the ground and lists the choke points.
 * gradlew runBiomeAudit -PauditMain=com.earthterrain.gen.chunk.FloodZoneScan --args="seed out.png x,z,size[,pixels a cell] ..."
 * x,z is the middle of a square in blocks; one picture per square (out.png, out-2.png ...). Blue: river, orange: backed up behind a
 * choke point, purple: storm surge, darker is deeper; red rings: choke points; white lines: region borders.
 */
public final class FloodZoneScan {
    public static void main(String[] a) throws Exception {
        long seed = Long.parseLong(a[0]);
        var src = new RiverScan.Source(seed, Path.of("build/floodzones-" + seed));
        for (int k = 2; k < a.length; k++) {
            String[] p = a[k].split(",");
            int size = Integer.parseInt(p[2]) / 32, gi0 = Math.floorDiv(Integer.parseInt(p[0]), 32) - size / 2, gj0 = Math.floorDiv(Integer.parseInt(p[1]), 32) - size / 2;
            int px = p.length > 3 ? Integer.parseInt(p[3]) : Math.max(2, 1000 / size);
            FloodZones z = FloodZones.window(src::region, 256, 32, gi0, gj0, size); // loads the regions, so the next one is timed alone
            long t = System.nanoTime();
            z = FloodZones.window(src::region, 256, 32, gi0, gj0, size);
            System.out.printf("seed %d, %d blocks round %s,%s: %d ms%n", seed, size * 32, p[0], p[1], (System.nanoTime() - t) / 1_000_000);
            if (size >= 256) {
                RegionMaps m = src.region(Math.floorDiv(gi0, 256), Math.floorDiv(gj0, 256));
                FloodZones.of(m, src::region);
                t = System.nanoTime();
                FloodZones.of(m, src::region);
                System.out.printf("  one region: %d ms%n", (System.nanoTime() - t) / 1_000_000);
            }
            report(src, z);
            File out = new File(k == 2 ? a[1] : a[1].replace(".png", "-" + (k - 1) + ".png"));
            if (out.getParentFile() != null) out.getParentFile().mkdirs();
            ImageIO.write(draw(src, z, px, "Seed " + seed), "png", out);
        }
        System.exit(0);
    }

    static RegionMaps owner(RiverScan.Source src, int gi, int gj) {
        return src.region(Math.floorDiv(gi, 256), Math.floorDiv(gj, 256));
    }

    static void report(RiverScan.Source src, FloodZones z) {
        int land = 0;
        for (int c = 0; c < z.n * z.n; c++) {
            int gi = z.gi0 + c % z.n, gj = z.gj0 + c / z.n;
            RegionMaps m = owner(src, gi, gj);
            if (m.height[m.index(gi, gj)] > 0) land++;
        }
        String[] name = {"river", "backwater", "surge"};
        for (int k = 0; k < 3; k++) {
            float[] d = new float[z.n * z.n];
            int all = 0, first = 0;
            for (int c = 0; c < d.length; c++) {
                if ((z.from[c] >> k & 1) != 0) all++;
                if (z.zone[c] == 1 << k) d[first++] = z.depth[c];
            }
            Arrays.sort(d, 0, first);
            System.out.printf("  %-9s reaches %5.2f%% of the land, highest on %5.2f%%, depth median %.1f, 90%% %.1f, most %.1f%n", name[k],
                    100.0 * all / Math.max(1, land), 100.0 * first / Math.max(1, land), first == 0 ? 0 : d[first / 2], first == 0 ? 0 : d[first * 9 / 10], first == 0 ? 0 : d[first - 1]);
        }
        System.out.println("  choke points: " + z.chokes.size());
        z.chokes.stream().sorted(Comparator.comparingInt(c -> -c.cells())).limit(12).forEach(c -> System.out.printf(
                "    %d,%d water %.0f, rise %.1f (%.1f without), valley %.0f wide after %.0f, %d cells backed up%n",
                c.x(), c.z(), c.water(), c.rise(), c.plain(), c.width(), c.basin(), c.cells()));
    }

    static BufferedImage draw(RiverScan.Source src, FloodZones z, int px, String title) {
        int w = z.n * px;
        BufferedImage img = new BufferedImage(w, w + 34, BufferedImage.TYPE_INT_RGB);
        for (int j = 0; j < z.n; j++) for (int i = 0; i < z.n; i++) {
            int gi = z.gi0 + i, gj = z.gj0 + j, c = j * z.n + i;
            RegionMaps m = owner(src, gi, gj);
            int s = m.index(gi, gj);
            double h = m.height[s], shade = 1 + 0.5 * Math.max(-1, Math.min(1, (h - m.height[s - 1] + h - m.height[s - m.n]) / 24)), t = Math.min(1, h / 700);
            double[] rgb = h <= 0 ? new double[]{38, 70, 110} : new double[]{(150 + 70 * t) * shade, (165 + 45 * t) * shade, (125 + 85 * t) * shade};
            int over = z.zone[c] == FloodZones.RIVER ? 0x1F6FE0 : z.zone[c] == FloodZones.BACKWATER ? 0xF08010 : 0xA030C0;
            double f = z.zone[c] == 0 ? 0 : 0.45 + 0.5 * Math.min(1, z.depth[c] / 12);
            if (h > 0 && (m.river[s] != 0 || m.isLake(s))) { over = 0x0A2A66; f = 0.85; }
            int v = 0;
            for (int k = 0; k < 3; k++) v = v << 8 | (int) Math.max(0, Math.min(255, rgb[k] * (1 - f) + (over >> 16 - 8 * k & 255) * f));
            for (int y = 0; y < px; y++) for (int x = 0; x < px; x++) img.setRGB(i * px + x, j * px + y, v);
        }
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(new Color(255, 255, 255, 110));
        for (int i = 0; i < z.n; i++) {
            if (Math.floorMod(z.gi0 + i, 256) == 0) g.drawLine(i * px, 0, i * px, w);
            if (Math.floorMod(z.gj0 + i, 256) == 0) g.drawLine(0, i * px, w, i * px);
        }
        g.setFont(new Font("SansSerif", Font.BOLD, 13));
        for (FloodZones.Choke c : z.chokes) {
            int x = (int) ((c.x() / 32.0 - z.gi0) * px), y = (int) ((c.z() / 32.0 - z.gj0) * px);
            g.setStroke(new BasicStroke(2.5f));
            g.setColor(Color.RED);
            g.drawOval(x - 8, y - 8, 16, 16);
            if (c.cells() < 60) continue;
            String l = c.x() + "," + c.z();
            int tx = Math.min(w - 90, x + 11);
            g.setColor(Color.BLACK);
            g.drawString(l, tx + 1, y + 6);
            g.setColor(Color.WHITE);
            g.drawString(l, tx, y + 5);
        }
        g.setColor(Color.BLACK);
        g.fillRect(0, w, w, 34);
        int x = 8;
        Object[][] legend = {{title + "  " + z.gi0 * 32 + "," + z.gj0 * 32 + " +" + z.n * 32, Color.WHITE}, {"river flood", new Color(0x5C9CF5)},
                {"backed up behind a narrows", new Color(0xF08010)}, {"storm surge", new Color(0xC860E0)}, {"O choke point", Color.RED}};
        for (Object[] o : legend) {
            g.setColor((Color) o[1]);
            g.drawString((String) o[0], x, w + 22);
            x += g.getFontMetrics().stringWidth((String) o[0]) + 18;
        }
        g.dispose();
        return img;
    }
}
