package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.Volcanoes.Volcano;
import com.earthterrain.volcano.core.FlowPuffs;
import com.earthterrain.volcano.core.Plume;
import com.earthterrain.volcano.core.PyroFlow;
import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * A pyroclastic flow over real heights seen slantwise from the north, at three moments, and the ash it leaves; what it costs (G4.1.1.13).
 * gradlew runBiomeAudit -PauditMain=com.earthterrain.gen.chunk.FlowView --args="seed out.png x,z half-size flow-seed"
 */
public final class FlowView {
    public static void main(String[] a) throws Exception {
        long seed = Long.parseLong(a[0]);
        int cx = Integer.parseInt(a[2].split(",")[0]), cz = Integer.parseInt(a[2].split(",")[1]), half = Integer.parseInt(a[3]);
        ColumnSampler cs = new ColumnSampler(new RiverScan.Source(seed, Path.of("build/scan-regions-" + seed)));
        Volcano v = cs.rm.noise().volcanoes.in(cx - 500, cz - 500, cx + 500, cz + 500).get(0);
        int cells = 2 * half / 4, i0 = Math.floorDiv(cx - half, 4), j0 = Math.floorDiv(cz - half, 4);
        float[] y = new float[cells * cells];
        boolean[] water = new boolean[y.length];
        java.util.Arrays.fill(y, Float.NaN);
        ColumnSampler.Column c = new ColumnSampler.Column();
        long[] ground = {0, 0};
        PyroFlow.Land land = (i, j) -> {
            int k = Math.min(cells - 1, Math.max(0, j - j0)) * cells + Math.min(cells - 1, Math.max(0, i - i0));
            if (Float.isNaN(y[k])) {
                long t = System.nanoTime();
                cs.sample((k % cells + i0) * 4 + 2, (k / cells + j0) * 4 + 2, c);
                y[k] = Math.max(c.surfaceY, c.waterTop);
                water[k] = c.waterTop > c.surfaceY;
                ground[0] += System.nanoTime() - t;
                ground[1]++;
            }
            return y[k];
        };
        land.height((int) v.x() / 4, (int) v.z() / 4); // the regions
        ground[0] = 0;
        PyroFlow f = new PyroFlow(v, Long.parseLong(a[4]), land);
        long t0 = System.nanoTime();
        while (f.step(50_000)) { }
        double ms = (System.nanoTime() - t0) / 1e6;
        int hit = 0;
        double far = 0;
        int fast = 0, points = 0;
        for (long k : f.chunks().keySet()) for (int n = 0; n < 16; n++) {
            PyroFlow.Chunk h = f.chunks().get(k);
            if (h.from[n] < 0) continue;
            hit += 16;
            fast = Math.max(fast, h.speed[n]);
            far = Math.max(far, Math.hypot((((int) k << 2) + n % 4) * 4 - v.x(), (((int) (k >> 32) << 2) + n / 4) * 4 - v.z()));
        }
        for (PyroFlow.Track t : f.tracks()) points += t.seconds() + 1;
        System.out.printf(Locale.ROOT, "way in %.0f ms, of which %d ground columns %.0f ms; %,d columns in %d chunks, farthest %.0f, fastest %d blocks/s, over after %d s; %d ways, about %d KB to send%n", ms, ground[1],
                ground[0] / 1e6, hit, f.chunks().size(), far, fast, f.over() / 4, f.tracks().size(), points * 6 / 1024);
        for (int k = 0; k < y.length; k++) land.height(k % cells + i0, k / cells + j0);

        int w = cells, h = cells / 2 + 260;
        BufferedImage out = new BufferedImage(2 * w + 10, 2 * h + 10, BufferedImage.TYPE_INT_RGB), puff = new BufferedImage(128, 128, BufferedImage.TYPE_INT_ARGB);
        int[] grey = Plume.picture(128);
        double[] times = {12, 35, 75, 400};
        for (int m = 0; m < 4; m++) {
            Graphics2D g = out.createGraphics();
            g.translate(m % 2 * (w + 10), m / 2 * (h + 10));
            g.setClip(0, 0, w, h);
            g.setColor(new Color(150, 190, 235));
            g.fillRect(0, 0, w, h);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            List<double[]> puffs = new ArrayList<>();
            Plume.Puff p = new Plume.Puff();
            for (int t = 0; t < f.tracks().size(); t++) for (int n = FlowPuffs.first(f.tracks().get(t), times[m]); n < FlowPuffs.end(f.tracks().get(t), times[m]); n++) {
                FlowPuffs.puff(f.tracks().get(t), t, n, times[m], p);
                if (p.alpha > 0.01) puffs.add(new double[]{(j0 * 2 + cells) * 4 - p.z, (i0 * 2 + cells) * 4 - p.x, p.y, p.radius, p.turn, p.shade * 0.34 * (0.8 + 0.5 * p.age), p.alpha});
            }
            puffs.sort(Comparator.comparingDouble(o -> o[0]));
            if (m < 3) System.out.printf("%d puffs after %.0f s%n", puffs.size(), times[m]);
            int next = 0;
            for (int j = 0; j < cells; j++) {
                for (int i = 0; i < cells; i++) {
                    int k = (cells - 1 - j) * cells + cells - 1 - i, e = Math.max(0, k - 1), w1 = Math.min(y.length - 1, k + 1), no = Math.min(y.length - 1, k + cells);
                    double s = Math.max(0.4, Math.min(1.35, 1 + 0.09 * (y[e] - y[w1] + y[k] - y[no])));
                    double[] col = water[k] ? new double[]{70, 130, 215} : new double[]{125, 160, 95};
                    PyroFlow.Chunk q = f.chunks().get(PyroFlow.key(cells - 1 - i + i0 >> 2, cells - 1 - j + j0 >> 2));
                    int cell = (cells - 1 - j + j0 & 3) * 4 + (cells - 1 - i + i0 & 3);
                    if (q != null && !water[k] && q.from[cell] >= 0 && q.from[cell] <= times[m] * 4) {
                        double b = 175 - 22 * q.ash(cell);
                        col = new double[]{b, b - 3, b - 6};
                    }
                    if (water[k]) s = 1;
                    g.setColor(new Color((int) Math.min(255, col[0] * s), (int) Math.min(255, col[1] * s), (int) Math.min(255, col[2] * s)));
                    int top = (int) (150 + j * 0.5 - (y[k] - 200) * 0.25 * 0.87);
                    g.drawLine(i, top, i, top + 40);
                }
                for (; next < puffs.size() && puffs.get(next)[0] / 4 - j0 <= j; next++) {
                    double[] o = puffs.get(next);
                    for (int q = 0; q < grey.length; q++) {
                        int s = (int) Math.min(255, (grey[q] & 255) * o[5]);
                        puff.setRGB(q % 128, q / 128, grey[q] & 0xFF000000 | s << 16 | s << 8 | s);
                    }
                    AffineTransform t = AffineTransform.getTranslateInstance(o[1] / 4 - i0, 150 + (o[0] / 4 - j0) * 0.5 - (o[2] - 200) * 0.25 * 0.87);
                    t.rotate(o[4]);
                    t.scale(o[3] / 256, o[3] / 256);
                    t.translate(-64, -64);
                    g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, (float) o[6]));
                    g.drawImage(puff, t, null);
                    g.setComposite(AlphaComposite.SrcOver);
                }
            }
            g.setColor(Color.BLACK);
            g.drawString(m < 3 ? "after " + (int) times[m] + " s" : "afterwards: ash, darker = deeper", 8, 16);
            g.dispose();
        }
        javax.imageio.ImageIO.write(out, "png", new File(a[1]));
    }
}
