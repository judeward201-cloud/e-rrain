package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.RegionMaps;
import com.earthterrain.quake.core.Quake;
import com.earthterrain.quake.core.Shaking;
import com.earthterrain.slide.core.Instability;
import com.earthterrain.slide.core.MudRun;
import com.earthterrain.slide.core.Slides;
import com.earthterrain.slide.core.Slope;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import javax.imageio.ImageIO;

/**
 * Unstable ground on a map, and slides that run over the real heights (G4.3.1, G4.3.2).
 * gradlew runBiomeAudit -PauditMain=com.earthterrain.gen.chunk.SlideView --args="map seed out.png x,z,size" colours how likely the ground
 * slides over the terrain; --args="run seed out.png x,z side mm" lets the largest slide within 1000 blocks of a place go after that much rain
 * in the ground on top of the usual, and draws it from the side before and after, and from above;
 * --args="stats seed rx,rz ..." prints shares of land by risk, what scores high, and how many slides rain and quakes set off.
 */
public final class SlideView {
    public static void main(String[] a) throws Exception {
        long seed = Long.parseLong(a[1]);
        RiverScan.Source src = new RiverScan.Source(seed, Path.of("build/scan-regions-" + seed));
        switch (a[0]) {
            case "map" -> map(src, a);
            case "run" -> run(src, a);
            default -> stats(src, a);
        }
    }

    private static void map(RiverScan.Source src, String[] a) throws Exception {
        int[] p = ints(a[3]);
        int cs = src.settings().cellSize(), in = src.settings().cellsPerRegion(), k = p[2] / cs, scale = Math.max(1, 1100 / k), px = k * scale;
        BufferedImage im = new BufferedImage(px, px + 50, BufferedImage.TYPE_INT_RGB);
        java.util.Map<Long, Instability> maps = new java.util.HashMap<>();
        for (int j = 0; j < k; j++) for (int i = 0; i < k; i++) {
            int gi = Math.floorDiv(p[0] - p[2] / 2, cs) + i, gj = Math.floorDiv(p[1] - p[2] / 2, cs) + j, rx = Math.floorDiv(gi, in), rz = Math.floorDiv(gj, in);
            Instability is = maps.computeIfAbsent((long) rx << 32 ^ rz & 0xFFFFFFFFL, q -> new Instability(src.region(rx, rz), src.noise()));
            RegionMaps m = is.maps;
            int c = m.index(gi, gj);
            double shade = 1 - 0.55 * ((m.height[c + 1] - m.height[c - 1]) + (m.height[c + m.n] - m.height[c - m.n])) / (2 * cs);
            int rgb = m.height[c] <= 0 || m.isLake(c) || m.river[c] != 0 ? 0x5C8FC8 : shade(mix(0xDAD8CE, is.at(c).risk()), Math.max(0.4, Math.min(1.12, shade)));
            for (int v = 0; v < scale; v++) for (int u = 0; u < scale; u++) im.setRGB(i * scale + u, j * scale + v, rgb);
        }
        Graphics2D g = graphics(im);
        g.setColor(Color.WHITE);
        g.fillRect(0, px, px, 50);
        for (int i = 0; i < 200; i++) { g.setColor(new Color(mix(0xDAD8CE, i / 199.0))); g.fillRect(200 + i, px + 12, 1, 14); }
        g.setColor(Color.BLACK);
        g.drawString("slides after a wet week or a light quake", 408, px + 24);
        g.drawString("Ground: stays put", 60, px + 24);
        g.drawString(String.format("%.1f km wide, middle %d, %d", p[2] / 1000.0, p[0], p[1]), 200, px + 44);
        write(im, a[2]);
    }

    private static int mix(int base, double risk) {
        int[] stops = {base, 0xF2CF4A, 0xE8781E, 0xB0140F};
        double t = Math.min(2.999, risk * 3);
        int k = (int) t, out = 0;
        for (int s = 0; s <= 16; s += 8) {
            int x = stops[k] >> s & 255, y = stops[k + 1] >> s & 255;
            out |= (int) (x + (y - x) * (t - k)) << s;
        }
        return out;
    }

    private static int shade(int c, double s) {
        int out = 0;
        for (int k = 0; k <= 16; k += 8) out |= (int) Math.max(0, Math.min(255, (c >> k & 255) * s)) << k;
        return out;
    }

    private static void run(RiverScan.Source src, String[] a) throws Exception {
        int[] p = ints(a[3]);
        int side = Integer.parseInt(a[4]);
        double more = Double.parseDouble(a[5]);
        Slides slides = new Slides(src);
        int cs = src.settings().cellSize();
        List<Slides.Slide> all = slides.byWater(p[0] - 1000, p[1] - 1000, p[0] + 1000, p[1] + 1000, (x, z) -> slides.slope((int) Math.floor(x / cs), (int) Math.floor(z / cs)).usual() + more);
        System.out.printf("%d slides within 1000 blocks of %s with %.0f mm more in the ground%n", all.size(), a[3], more);
        Slides.Slide s = all.stream().max(Comparator.comparingDouble(Slides.Slide::volume)).orElseThrow();
        ColumnSampler sampler = new ColumnSampler(src);
        ColumnSampler.Column col = new ColumnSampler.Column();
        java.util.Set<Long> water = new java.util.HashSet<>();
        MudRun.Land land = (x, z) -> {
            if ((x & 15) == 0 && (z & 15) == 0) sampler.prepareRivers(x, z, x + 15, z + 15);
            sampler.sample(x, z, col);
            if (col.waterTop > col.surfaceY) water.add((long) x << 32 ^ z & 0xFFFFFFFFL);
            return col.surfaceY;
        };
        MudRun r = new MudRun(s, land, side, 1);
        int n = r.n;
        int[] h = new int[n * n];
        for (int j = 0; j < n; j++) for (int i = 0; i < n; i++) h[j * n + i] = land.height(r.x0 + i, r.z0 + j);
        long t0 = System.nanoTime();
        r.run();
        double ms = (System.nanoTime() - t0) / 1e6;
        int[] change = r.change();
        t0 = System.nanoTime();
        MudRun coarse = new MudRun(s, (x, z) -> h[Math.max(0, Math.min(n - 1, z - r.z0)) * n + Math.max(0, Math.min(n - 1, x - r.x0))], side, 2).run();
        System.out.printf("with cells of 2 blocks: %.0f ms, %.0f s%n", (System.nanoTime() - t0) / 1e6, coarse.seconds());
        double far = 0, fast = 0, deep = 0;
        int on = 0, thick = 0;
        for (int c = 0; c < n * n; c++) {
            int x = r.x0 + c % n, z = r.z0 + c / n;
            fast = Math.max(fast, r.fastest(x, z));
            deep = Math.max(deep, r.deepest(x, z));
            if (change[c] > 0) { on++; thick = Math.max(thick, change[c]); far = Math.max(far, Math.hypot(x - s.x(), z - s.z())); }
        }
        System.out.printf("slide of %d cells (%s) at %.0f, %.0f, wet %.2f: %.0f blocks broke off, %.0f picked up; ran %.0f s, up to %.0f blocks/s, %.1f deep; reaches %.0f blocks, "
                        + "%d columns higher by up to %d; at the grid's edge: %b; %.0f ms to work out%n", s.cells().size(), s.cells().get(0).slope().kind(), s.x(), s.z(), s.wet(), r.broke(), r.picked(),
                r.seconds(), fast, deep, far, on, thick, r.atEdge(), ms);
        BufferedImage im = new BufferedImage(1500, 1010, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = graphics(im);
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, 1500, 1010);
        double dx = 0, dz = 0;
        for (Slides.Cell c : s.cells()) { dx += c.slope().downX(); dz += c.slope().downZ(); }
        double yaw = Math.atan2(-dx, dz) + 0.5; // looking up the slope, a little from the side
        int[] after = h.clone(), kind = new int[n * n], none = new int[n * n];
        for (int c = 0; c < n * n; c++) {
            after[c] += change[c];
            boolean wet = water.contains((long) (r.x0 + c % n) << 32 ^ r.z0 + c / n & 0xFFFFFFFFL);
            none[c] = wet ? 3 : 0;
            kind[c] = change[c] > 0 ? 1 : change[c] < 0 ? 2 : none[c];
        }
        view(im, h, none, n, yaw, 0, 24, 748, 470);
        view(im, after, kind, n, yaw, 752, 24, 748, 470);
        above(im, h, none, n, 0, 526, 480);
        above(im, after, kind, n, 752, 526, 480);
        g.setColor(Color.BLACK);
        g.drawString("Before", 6, 17);
        g.drawString("After: brown = where the ground came to rest, orange = where it is gone", 758, 17);
        g.drawString("The same from above (north is up)", 6, 518);
        g.drawString(String.format("%.0f blocks, reaches %.0f blocks far. Middle %d, %d (seed %s)", r.broke(), far, r.x0 + n / 2, r.z0 + n / 2, a[1]), 758, 518);
        write(im, a[2]);
    }

    private static final int[] COLOURS = {0x86A85C, 0x6B4A2E, 0xD08A4A, 0x4A7FD0};

    private static void above(BufferedImage im, int[] h, int[] kind, int n, int left, int top, int px) {
        for (int v = 0; v < px; v++) for (int u = 0; u < px; u++) {
            int x = Math.max(2, Math.min(n - 3, u * n / px)), z = Math.max(2, Math.min(n - 3, v * n / px));
            double s = 1 - 0.12 * (h[z * n + x + 2] - h[z * n + x - 2] + h[(z + 2) * n + x] - h[(z - 2) * n + x]);
            im.setRGB(left + u, top + v, shade(COLOURS[kind[z * n + x]], Math.max(0.35, Math.min(1.25, s))));
        }
    }

    /** The blocks in three dimensions from 30 degrees above, parallel rays. */
    private static void view(BufferedImage im, int[] h, int[] kind, int n, double yaw, int left, int top, int w, int hh) {
        double pitch = Math.toRadians(32), sin = Math.sin(yaw), cos = Math.cos(yaw), px = n * 0.92 / w;
        double[] d = {sin * Math.cos(pitch), -Math.sin(pitch), -cos * Math.cos(pitch)}, up = {sin * Math.sin(pitch), Math.cos(pitch), -cos * Math.sin(pitch)};
        double mid = 0;
        int hi = 0;
        for (int v : h) { mid += v / (double) h.length; hi = Math.max(hi, v); }
        for (int v = 0; v < hh; v++) for (int u = 0; u < w; u++) {
            double a = (u - w / 2.0) * px, b = (hh / 2.0 - v) * px;
            double x = n / 2.0 + a * cos + b * up[0], y = mid + b * up[1], z = n / 2.0 + a * sin + b * up[2];
            double back = (hi + 1 - y) / d[1]; // to the height of the highest block
            x += d[0] * back; y += d[1] * back; z += d[2] * back;
            int rgb = 0xBFD8EE;
            for (int k = 0; k < 4 * n; k++) {
                int i = (int) Math.floor(x), j = (int) Math.floor(z);
                if (i >= 0 && j >= 0 && i < n && j < n && y < h[j * n + i] + 1) {
                    int c = j * n + i;
                    int i0 = Math.max(0, i - 2), i1 = Math.min(n - 1, i + 2), j0 = Math.max(0, j - 2), j1 = Math.min(n - 1, j + 2);
                    double s = 1 - 0.1 * (h[j * n + i1] - h[j * n + i0]) + 0.05 * (h[j1 * n + i] - h[j0 * n + i]);
                    boolean side = y < h[c] + 1 - 0.8;
                    rgb = shade(COLOURS[kind[c]], Math.max(0.4, Math.min(1.25, s)) * (side ? 0.78 : 1));
                    break;
                }
                x += d[0] * 0.6; y += d[1] * 0.6; z += d[2] * 0.6;
                if (y < 0) break;
            }
            im.setRGB(left + u, top + v, rgb);
        }
    }

    private static void stats(RiverScan.Source src, String[] a) {
        double[] rains = {40, 80, 150, 250, 400, 700};
        for (int k = 2; k < a.length; k++) {
            int[] p = ints(a[k]);
            RegionMaps m = src.region(p[0], p[1]);
            long t0 = System.nanoTime();
            Instability is = new Instability(m, src.noise());
            double ms = (System.nanoTime() - t0) / 1e6;
            int land = 0;
            int[] by = new int[5], kinds = new int[4], unstable = new int[4];
            int bare = 0;
            for (int c = 0; c < m.height.length; c++) {
                if (m.height[c] <= 0) continue;
                land++;
                Slope s = is.at(c);
                by[(int) Math.min(4, s.risk() * 5)]++;
                kinds[s.kind().ordinal()]++;
                if (s.risk() >= Instability.UNSTABLE) unstable[s.kind().ordinal()]++;
                if (s.kind() == Slope.Kind.NONE && m.slope[c] > 0.5) bare++;
            }
            if (land == 0) { System.out.println(a[k] + ": sea"); continue; }
            System.out.printf("region %s: land %d cells, %.0f ms; risk 0-.2 %.1f%%, .2-.4 %.1f%%, .4-.6 %.1f%%, .6-.8 %.1f%%, .8-1 %.1f%%; steep but bare %.1f%%; unstable: soil %d, ash %d, beds %d (cells with beds %d)%n", a[k], land, ms,
                    100.0 * by[0] / land, 100.0 * by[1] / land, 100.0 * by[2] / land, 100.0 * by[3] / land, 100.0 * by[4] / land, 100.0 * bare / land, unstable[1], unstable[2], unstable[3], kinds[3]);
            double[][] slope = new double[6][3];
            for (int c = 0; c < m.height.length; c++) if (m.height[c] > 0) { double[] q = slope[(int) Math.min(5, m.slope[c] / 0.25)]; q[0]++; q[1] += is.at(c).risk(); q[2] += is.at(c).thick(); }
            StringBuilder b = new StringBuilder("  mean risk / blocks of soil by slope");
            for (int q = 0; q < 6; q++) b.append(String.format("  %.2f+: %.2f / %.1f", q * 0.25, slope[q][1] / Math.max(1, slope[q][0]), slope[q][2] / Math.max(1, slope[q][0])));
            System.out.println(b);
            double[][] by4 = new double[4][2];
            for (int c = 0; c < m.height.length; c++) if (m.height[c] > 0 && m.slope[c] > 0.4 && m.slope[c] < 1) {
                double[] q = by4[(com.earthterrain.quake.core.Site.hardness(m, c) < 1 ? 0 : 1) + (m.rain[c] > 0.45 ? 0 : 2)];
                q[0]++; q[1] += is.at(c).risk();
            }
            System.out.printf("  mean risk on slopes of 0.4 to 1: soft wet %.3f, hard wet %.3f, soft dry %.3f, hard dry %.3f%n", by4[0][1] / by4[0][0], by4[1][1] / by4[1][0], by4[2][1] / by4[2][0], by4[3][1] / by4[3][0]);
            int size = src.settings().cellSize() * src.settings().cellsPerRegion(), x0 = p[0] * size, z0 = p[1] * size;
            for (double more : rains) {
                Slides s = new Slides(src);
                int cs = src.settings().cellSize();
                report("  " + (int) more + " mm more than usual", s.byWater(x0, z0, x0 + size - 1, z0 + size - 1, (x, z) -> s.slope((int) Math.floor(x / cs), (int) Math.floor(z / cs)).usual() + more), land);
            }
            for (double mag : new double[] {5, 6, 7}) {
                Quake q = new Quake(1, 0, x0 + size / 2.0, z0 + size / 2.0, 900, Math.max(100, 900 - Shaking.breaks(mag) / 3), mag, Quake.Cause.FOLD, 1, 0, Shaking.breaks(mag), 0);
                report("  quake of " + mag + " in the middle", new Slides(src).byQuake(x0, z0, x0 + size - 1, z0 + size - 1, Slides.Water.USUAL, q), land);
            }
        }
    }

    private static void report(String what, List<Slides.Slide> all, int land) {
        int cells = all.stream().mapToInt(s -> s.cells().size()).sum();
        Slides.Slide top = all.stream().max(Comparator.comparingDouble(Slides.Slide::volume)).orElse(null);
        System.out.printf("%s: %d slides, %.2f%% of the land%s%n", what, all.size(), 100.0 * cells / land,
                top == null ? "" : String.format(", largest %.0f blocks (%s, %d cells) at %.0f, %.0f", top.volume(), top.cells().get(0).slope().kind(), top.cells().size(), top.x(), top.z()));
    }

    private static int[] ints(String s) {
        return java.util.Arrays.stream(s.split(",")).mapToInt(Integer::parseInt).toArray();
    }

    private static Graphics2D graphics(BufferedImage im) {
        Graphics2D g = im.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setFont(new Font("SansSerif", Font.PLAIN, 14));
        return g;
    }

    private static void write(BufferedImage im, String name) throws Exception {
        File out = new File(name).getAbsoluteFile();
        out.getParentFile().mkdirs();
        ImageIO.write(im, "png", out);
        System.out.println(out);
    }
}
