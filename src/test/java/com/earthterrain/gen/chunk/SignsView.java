package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.Volcanoes.Volcano;
import com.earthterrain.volcano.core.BadAir;
import com.earthterrain.volcano.core.CraterLake;
import com.earthterrain.volcano.core.EruptionClock;
import com.earthterrain.volcano.core.EruptionClock.Eruption;
import com.earthterrain.volcano.core.Eruptions;
import com.earthterrain.volcano.core.Restless;
import com.earthterrain.volcano.core.Signs;
import com.earthterrain.volcano.run.SignGround;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The warnings of one volcano (G4.1.1.20, .22, .24): its crater from above at four moments, over the real land, and what happens on which day. Also says how large the
 * lake is that sinks and where the trees die, and what that costs to work out.
 * gradlew runBiomeAudit -PauditMain=com.earthterrain.gen.chunk.SignsView --args="seed out.png x,z eruption-number"
 */
public final class SignsView {
    private static final int SIDE = 380, GAP = 14;

    public static void main(String[] a) throws Exception {
        long seed = Long.parseLong(a[0]);
        int cx = Integer.parseInt(a[2].split(",")[0]), cz = Integer.parseInt(a[2].split(",")[1]);
        ColumnSampler cs = new ColumnSampler(new RiverScan.Source(seed, Path.of("build/scan-regions-" + seed)));
        Volcano v = cs.rm.noise().volcanoes.in(cx - 500, cz - 500, cx + 500, cz + 500).get(0);
        EruptionClock clock = new EruptionClock(seed);
        Eruptions all = new Eruptions(clock, Map.of());
        Eruption e = clock.eruption(v, Long.parseLong(a[3]));
        cs.surfaceYAt(cx, cz); // the regions
        long t = System.nanoTime();
        CraterLake lake = CraterLake.of((int) Math.floor(v.x()), (int) Math.floor(v.z()), v.crater(), new SignGround.Waters(cs));
        long t1 = System.nanoTime();
        List<BadAir.Patch> patches = BadAir.of(v, cs::surfaceYAt);
        int n = 0;
        for (byte[] b : lake.columns.values()) for (byte c : b) if (c != 0) n++;
        System.out.printf(Locale.ROOT, "%s%n%s%nlake: top %d, sinks %d, %,d columns in %d chunks, %.0f ms; hollows %.0f ms: %s%n", v, e, lake.top, lake.most, n, lake.columns.size(), (t1 - t) / 1e6,
                (System.nanoTime() - t1) / 1e6, patches);

        int w = 4 * SIDE + 5 * GAP, h = SIDE + 420;
        BufferedImage im = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = im.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, w, h);
        g.setColor(new Color(0x222222));
        g.setFont(new Font("SansSerif", Font.BOLD, 20));
        g.drawString(String.format(Locale.ROOT, "Before the eruption: the volcano at %d, %d (seed %d), seen from above", (int) v.x(), (int) v.z(), seed), GAP, 28);

        double[] at = {0.05, 0.52, 0.7, 0.97};
        String[] says = {"Quiet", "First steam: lake turns grey", "Steam blasts: lake milky green, sinks", "Just before: ash, bare trees"};
        double zoom = Math.max(1, 2.6 * v.crater() / SIDE);
        ColumnSampler.Column c = new ColumnSampler.Column();
        int[][] ground = new int[SIDE + 1][SIDE + 1], water = new int[SIDE][SIDE];
        int[] wx = new int[SIDE + 1], wz = new int[SIDE + 1];
        for (int i = 0; i <= SIDE; i++) {
            wx[i] = (int) (v.x() + (i - SIDE / 2) * zoom);
            wz[i] = (int) (v.z() + (i - SIDE / 2) * zoom);
        }
        cs.prepareRivers(wx[0], wz[0], wx[SIDE], wz[SIDE]);
        for (int j = 0; j <= SIDE; j++) for (int i = 0; i <= SIDE; i++) {
            cs.sample(wx[i], wz[j], c);
            ground[j][i] = c.surfaceY;
            if (i < SIDE && j < SIDE) water[j][i] = c.waterTop > c.surfaceY ? c.waterTop : Integer.MIN_VALUE;
        }
        for (int k = 0; k < 4; k++) {
            int x0 = GAP + k * (SIDE + GAP), y0 = 72, sunk = Math.min(lake.most, Restless.sunk(at[k]));
            double dead = Restless.dead(at[k]);
            for (int j = 0; j < SIDE; j++) for (int i = 0; i < SIDE; i++) {
                double lit = Math.max(0.55, Math.min(1.3, 1 + 0.12 * (ground[j][i + 1] - ground[j][i] + ground[j + 1][i] - ground[j][i]) / zoom));
                int rgb = 0x6F8F55;
                for (BadAir.Patch p : patches) if (BadAir.dead(p, wx[i], ground[j][i], wz[j], dead)) rgb = 0x8A7B68;
                int top = lake.has(wx[i], wz[j]) ? Math.min(water[j][i], lake.top - sunk) : water[j][i];
                if (top > ground[j][i]) {
                    rgb = lake.has(wx[i], wz[j]) ? Restless.water(0x3F76E4, at[k]) : 0x3F76E4;
                    lit = 1;
                } else if (water[j][i] != Integer.MIN_VALUE) rgb = 0xB9AD96; // dry shore
                int out = 0;
                for (int s = 16; s >= 0; s -= 8) out |= (int) Math.min(255, (rgb >> s & 255) * lit) << s;
                im.setRGB(x0 + i, y0 + j, out);
            }
            g.setColor(new Color(0x222222));
            g.setFont(new Font("SansSerif", Font.BOLD, 16));
            g.drawString(says[k], x0, y0 - 10);
        }

        // Day by day: long enough for a false alarm before.
        double from = e.start() - 32, to = e.start() + 1.5;
        int y1 = SIDE + 110, left = 190, right = w - 30;
        g.setFont(new Font("SansSerif", Font.BOLD, 20));
        g.drawString("Day by day: how near the magma is, and what you notice", GAP, y1);
        int base = y1 + 150, high = 125;
        g.setFont(new Font("SansSerif", Font.PLAIN, 15));
        g.drawString("Magma", GAP, base - 60);
        g.setColor(new Color(0xDDDDDD));
        g.drawLine(left, base, right, base);
        g.setColor(new Color(0xC0392B));
        g.setStroke(new BasicStroke(3));
        int lx = left, ly = base;
        for (int x = left; x <= right; x++) {
            double day = from + (to - from) * (x - left) / (right - left), r = all.signs(v, day).restless();
            int y = base - (int) (high * r);
            g.drawLine(lx, ly, x, y);
            lx = x;
            ly = y;
        }
        String[] rows = {"Small quakes", "Steam", "Steam blasts", "Lake", "Trees die", "Ash"};
        for (int k = 0; k < rows.length; k++) {
            int y = base + 14 + 19 * k;
            g.setColor(new Color(0x222222));
            g.drawString(rows[k], GAP, y + 13);
            for (int x = left; x <= right; x++) {
                double day = from + (to - from) * (x - left) / (right - left);
                Signs s = all.signs(v, day);
                double r = s.restless();
                boolean out = day >= e.start();
                Color col = switch (k) {
                    case 0 -> r > 0 ? shade(0x7D3C98, 0.25 + s.rumble()) : null;
                    case 1 -> s.smoke() > 0 ? shade(0x5D7F99, 0.3 + s.smoke()) : null;
                    case 2 -> r >= Restless.BLASTS && !out ? shade(0x2E86C1, 0.7) : null;
                    case 3 -> new Color(Restless.water(0x3F76E4, r));
                    case 4 -> Restless.dead(r) > 0 ? shade(0x7E5109, 0.3 + 0.7 * Restless.dead(r)) : null;
                    default -> s.dark() > 0.06 ? shade(0x333333, 0.2 + s.dark()) : null;
                };
                if (col == null) continue;
                g.setColor(col);
                g.fillRect(x, y, 1, 15);
            }
        }
        g.setStroke(new BasicStroke(2, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10, new float[]{6, 5}, 0));
        int xe = left + (int) ((e.start() - from) / (to - from) * (right - left));
        g.setColor(new Color(0xC0392B));
        g.drawLine(xe, base - high - 12, xe, base + 130);
        g.drawString("Eruption", xe - 75, base - high);
        g.setColor(new Color(0x666666));
        for (int d = 30; d >= 0; d -= 5) g.drawString(d == 0 ? "" : d + " days before", left + (int) ((e.start() - d - from) / (to - from) * (right - left)) - 40, base + 148);
        ImageOut.write(im, a[1]);
    }

    private static Color shade(int rgb, double much) {
        double m = Math.min(1, much);
        return new Color((int) (255 + m * ((rgb >> 16 & 255) - 255)), (int) (255 + m * ((rgb >> 8 & 255) - 255)), (int) (255 + m * ((rgb & 255) - 255)));
    }

    private static final class ImageOut {
        static void write(BufferedImage im, String file) throws Exception {
            File f = new File(file);
            if (f.getParentFile() != null) f.getParentFile().mkdirs();
            javax.imageio.ImageIO.write(im, "png", f);
        }
    }
}
