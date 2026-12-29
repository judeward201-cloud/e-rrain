package com.earthterrain.volcano.core;

import com.earthterrain.gen.core.GenSettings;
import com.earthterrain.gen.core.Volcanoes.Volcano;
import com.earthterrain.gen.core.WorldNoise;
import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.List;
import java.util.Locale;

/**
 * The smoke of a volcano from the side in four stages, over its fresh outline (G4.1.1.7), and what looking for volcanoes costs.
 * gradlew runBiomeAudit -PauditMain=com.earthterrain.volcano.core.PlumeView --args="seed out.png x,z wind"
 */
public final class PlumeView {
    public static void main(String[] a) throws Exception {
        long seed = Long.parseLong(a[0]);
        int x = Integer.parseInt(a[2].split(",")[0]), z = Integer.parseInt(a[2].split(",")[1]);
        double wind = Double.parseDouble(a[3]);
        WorldNoise wn = new WorldNoise(seed, GenSettings.DEFAULT);
        long t0 = System.nanoTime();
        List<Volcano> near = wn.volcanoes.in(x - 12288, z - 12288, x + 12288, z + 12288);
        long t1 = System.nanoTime();
        Eruptions all = new Eruptions(new EruptionClock(seed), java.util.Map.of());
        double sum = 0;
        for (int k = 0; k < 100_000; k++) for (Volcano v : near) sum += Signs.of(all.next(v, k * 0.01), k * 0.01).smoke();
        System.out.printf(Locale.ROOT, "%d volcanoes in 36 squares looked up in %.1f ms (once); asking all of them what they do: %.2f us (%.0f)%n", near.size(),
                (t1 - t0) / 1e6, (System.nanoTime() - t1) / 1e3 / 100_000, sum);
        Volcano v = near.stream().filter(o -> Math.hypot(o.x() - x, o.z() - z) < 100).findFirst().orElseThrow();
        Signs[] signs = {new Signs(0.2, 0.1, 0, 0.6), new Signs(0.5, 0.5, 0.7, 1), new Signs(1, 1, 1, 1), new Signs(0.3, 0.3, 0, 0.5)};
        String[] names = {"smoke", "rumbling", "eruption", "cooling"};
        int w = 760, h = 420;
        double scale = 3800.0 / w;
        BufferedImage puff = new BufferedImage(128, 128, BufferedImage.TYPE_INT_ARGB), out = new BufferedImage(2 * w, 2 * h, BufferedImage.TYPE_INT_RGB);
        int[] grey = Plume.picture(128);
        Plume.Puff p = new Plume.Puff();
        for (int k = 0; k < 4; k++) {
            Graphics2D g = out.createGraphics();
            g.translate(k % 2 * w, k / 2 * h);
            g.setClip(0, 0, w, h);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setPaint(new GradientPaint(0, 0, new Color(110, 160, 230), 0, h, new Color(190, 215, 240)));
            g.fillRect(0, 0, w, h);
            int cx = w * 2 / 5, ground = h - 40;
            float dim = (float) (0.85 - 0.6 * signs[k].dark());
            for (int i = 0; i < Plume.PUFFS; i++) {
                Plume.puff(i, 1e6, v.key(), signs[k].smoke(), v.crater(), wind, 0, p);
                if (p.alpha < 0.01) continue;
                float c = (float) Math.min(1, dim * p.shade);
                for (int q = 0; q < grey.length; q++) {
                    int s = (int) ((grey[q] & 255) * c);
                    puff.setRGB(q % 128, q / 128, grey[q] & 0xFF000000 | s << 16 | s << 8 | s);
                }
                AffineTransform t = AffineTransform.getTranslateInstance(cx + p.x / scale, ground - (v.base() + v.profile(0) + p.y) / scale);
                t.rotate(p.turn);
                t.scale(p.radius / 64 / scale, p.radius / 64 / scale);
                t.translate(-64, -64);
                g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, (float) p.alpha));
                g.drawImage(puff, t, null);
            }
            g.setComposite(AlphaComposite.SrcOver);
            g.setColor(new Color(95, 105, 85));
            for (int i = 0; i < w; i++) {
                double d = Math.abs(i - cx) * scale;
                int top = (int) (Math.max(v.base() + v.profile(Math.max(d, v.crater())), v.base()) / scale);
                g.drawLine(i, ground - top, i, h);
            }
            g.setColor(Color.BLACK);
            g.drawString(names[k] + ", wind " + wind, 10, 18);
            g.dispose();
        }
        javax.imageio.ImageIO.write(out, "png", new File(a[1]));
    }
}
