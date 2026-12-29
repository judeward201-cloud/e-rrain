package com.earthterrain.volcano.core;

import com.earthterrain.gen.core.GenSettings;
import com.earthterrain.gen.core.Volcanoes.Volcano;
import com.earthterrain.gen.core.WorldNoise;
import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Lava fountain, smoke and bombs from the side over the fresh outline of a volcano (G4.1.1.14, G4.1.1.10): by day, by night and close by.
 * gradlew runBiomeAudit -PauditMain=com.earthterrain.volcano.core.FountainView --args="out.png seed x,z [seed x,z ...]"
 */
public final class FountainView {
    private static final int W = 760, H = 440, SIZE = 96;
    private static final int[] GREY = Plume.picture(SIZE);

    public static void main(String[] a) throws Exception {
        int rows = (a.length - 1) / 2;
        BufferedImage out = new BufferedImage(3 * W, rows * H, BufferedImage.TYPE_INT_RGB);
        for (int r = 0; r < rows; r++) {
            int x = Integer.parseInt(a[2 + 2 * r].split(",")[0]), z = Integer.parseInt(a[2 + 2 * r].split(",")[1]);
            Volcano v = new WorldNoise(Long.parseLong(a[1 + 2 * r]), GenSettings.DEFAULT).volcanoes.in(x - 100, z - 100, x + 100, z + 100).get(0);
            double high = Fountain.height(v.shield(), v.profile(v.crater()) - v.profile(0));
            // A moment with a hard burst.
            int when = 100_000;
            while (Bomb.due(v.key(), when - 60, v.shield(), 1) == 0) when++;
            long t0 = System.nanoTime();
            Fountain.Blob b = new Fountain.Blob();
            for (int k = 0; k < 200; k++) for (int i = 0; i < Fountain.BLOBS; i++) Fountain.blob(i, Fountain.BLOBS, k, 1, v.shield(), high, 5, b);
            System.out.printf(Locale.ROOT, "%s, crater %.0f wide, %.0f deep; fountain %.0f blocks; its blobs worked out in %.0f us a frame%n", v.shield() ? "shield" : "steep", 2 * v.crater(),
                    v.profile(v.crater()) - v.profile(0), high, (System.nanoTime() - t0) / 200e3);
            draw(out, 0, r, v, high, when, 1800.0 / W, false);
            draw(out, 1, r, v, high, when, 1800.0 / W, true);
            draw(out, 2, r, v, high, when, Math.max(2.6 * v.crater(), 2.5 * high) / W, true);
        }
        javax.imageio.ImageIO.write(out, "png", new File(a[0]));
    }

    private static void draw(BufferedImage out, int col, int row, Volcano v, double high, int when, double scale, boolean night) {
        Graphics2D g = out.createGraphics();
        g.translate(col * W, row * H);
        g.setClip(0, 0, W, H);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setColor(night ? new Color(10, 13, 28) : new Color(150, 190, 235));
        g.fillRect(0, 0, W, H);
        double floor = v.profile(0), bottom = col == 2 ? floor - 0.25 * H * scale : Math.max(0, floor - 0.6 * H * scale);
        double light = night ? 0.12 : 1;
        // The far side of the crater, then all that glows and smokes, then the near ground cut through the middle.
        g.setColor(night ? new Color(24, 22, 24) : new Color(80, 88, 72));
        for (int i = 0; i < W; i++) {
            double d = Math.abs(i - W / 2.0) * scale;
            g.drawLine(i, y(v.profile(Math.max(d, v.crater())), bottom, scale), i, H);
        }
        Plume.Puff p = new Plume.Puff();
        for (int i = 0; i < Plume.ALL; i++) {
            Plume.puff(i, when, v.key(), 1, v.crater(), 0.7, 0, p);
            double glow = Math.pow(1 - p.age, 24) * 0.9, dim = 0.25 * p.shade * light;
            puff(g, W / 2.0 + p.x / scale, y(floor + p.y, bottom, scale), p.radius / scale, p.turn, p.alpha, dim + glow * 0.8, dim + glow * 0.28, dim + glow * 0.06);
        }
        Fountain.Blob b = new Fountain.Blob();
        for (int i = 0; i < Fountain.BLOBS; i++) {
            Fountain.blob(i, Fountain.BLOBS, when, v.key(), v.shield(), high, Fountain.width(v.shield(), v.crater()), b);
            float[] c = Fountain.colour(b.heat);
            if (b.alpha > 0) puff(g, W / 2.0 + b.x / scale, y(floor + b.y, bottom, scale), b.radius / scale, i, b.alpha, c[0], c[1], c[2]);
        }
        List<Bomb> bombs = new ArrayList<>(Bomb.salvo(v, 63 + v.base() + floor, 8, v.shield() ? 2 : 9, 1, 0, when - 60));
        bombs.addAll(Bomb.salvo(v, 63 + v.base() + floor, 9, v.shield() ? 1 : 6, 1, 50, when - 190));
        for (Bomb o : bombs) {
            double t = o.time(when);
            for (int n = BombPuffs.first(t); n < BombPuffs.end(t, 99); n++) {
                BombPuffs.trail(o, n, t, p);
                double glow = 0.8 * Math.pow(1 - p.age, 14), dim = 0.4 * p.shade * light;
                puff(g, W / 2.0 + (p.x - v.x()) / scale, y(p.y - 63 - v.base(), bottom, scale), p.radius / scale, p.turn, p.alpha, dim + glow, dim + glow * 0.5, dim + glow * 0.12);
            }
            if (t > 0) puff(g, W / 2.0 + (o.x(t) - v.x()) / scale, y(o.y(t) - 63 - v.base(), bottom, scale), Math.max(1.6, 1.35 * o.size() / scale), 0, 1, 1, 0.5, 0.12);
        }
        g.setColor(night ? new Color(17, 16, 18) : new Color(95, 105, 85));
        for (int i = 0; i < W; i++) g.drawLine(i, y(v.profile(Math.abs(i - W / 2.0) * scale), bottom, scale), i, H);
        g.setColor(night ? Color.LIGHT_GRAY : Color.BLACK);
        g.drawString(String.format(Locale.ROOT, "%s, %s, %.0f blocks wide", v.shield() ? "shield" : "steep", col == 0 ? "day" : "night", W * scale), 10, 18);
        g.dispose();
    }

    private static int y(double up, double bottom, double scale) {
        return (int) (H - (up - bottom) / scale);
    }

    private static void puff(Graphics2D g, double x, double y, double radius, double turn, double alpha, double r, double gr, double b) {
        if (alpha < 0.01) return;
        BufferedImage img = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_ARGB);
        for (int q = 0; q < GREY.length; q++) {
            int s = GREY[q] & 255;
            img.setRGB(q % SIZE, q / SIZE, GREY[q] & 0xFF000000 | (int) (s * Math.min(1, r)) << 16 | (int) (s * Math.min(1, gr)) << 8 | (int) (s * Math.min(1, b)));
        }
        AffineTransform t = AffineTransform.getTranslateInstance(x, y);
        t.rotate(turn);
        t.scale(2 * radius / SIZE, 2 * radius / SIZE);
        t.translate(-SIZE / 2.0, -SIZE / 2.0);
        g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, (float) Math.min(1, alpha)));
        g.drawImage(img, t, null);
        g.setComposite(AlphaComposite.SrcOver);
    }
}
