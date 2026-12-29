package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.Volcanoes.Volcano;
import com.earthterrain.volcano.core.Activity;
import com.earthterrain.volcano.core.EruptionClock;
import com.earthterrain.volcano.core.LavaCover;
import com.earthterrain.volcano.core.LavaFlow;
import com.earthterrain.volcano.core.PyroFlow;
import com.earthterrain.volcano.core.Vents;
import com.earthterrain.volcano.run.MadeGround;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.zip.GZIPOutputStream;

/**
 * The lava of one eruption over the real block heights of a volcano, slantwise from downhill, at four moments, run as the game does ({@code Lavas}), all land
 * loaded; and what it costs without the game's blocks (G4.1.1.8).
 * gradlew runBiomeAudit -PauditMain=com.earthterrain.gen.chunk.LavaView --args="seed out.png x,z half-size eruption-number"
 * With "start" for the number: the eruption /tc volcano start gives at day 0, the first time.
 */
public final class LavaView {
    private static final int RUNS = 400, CHANGES = 400, LEAP = 20;

    public static void main(String[] a) throws Exception {
        long seed = Long.parseLong(a[0]);
        int cx = Integer.parseInt(a[2].split(",")[0]), cz = Integer.parseInt(a[2].split(",")[1]), half = Integer.parseInt(a[3]);
        ColumnSampler cs = new ColumnSampler(new RiverScan.Source(seed, Path.of("build/scan-regions-" + seed)));
        Volcano v = cs.rm.noise().volcanoes.in(cx - 500, cz - 500, cx + 500, cz + 500).get(0);
        boolean start = a[4].equals("start");
        EruptionClock.Eruption e = new EruptionClock(seed).eruption(v, start ? 0 : Long.parseLong(a[4]));
        if (e == null) throw new IllegalArgumentException("dead: " + v);
        if (start) e = new EruptionClock.Eruption(e.number(), e.smoke(), e.rumbling(), e.start(), e.end(), e.cold(), e.lava(), com.earthterrain.gen.core.Simplex.mix(e.seed() + 1));
        MadeGround g = new MadeGround(cs, k -> true, new com.earthterrain.volcano.run.Beds(cs, k -> true));
        g.kind(cx, cz);
        for (int z = -900; z <= 900; z += 100) for (int x = -900; x <= 900; x += 100) g.kind(cx + x, cz + z); // the regions
        long t = System.nanoTime();
        int before = g.columns();
        int[] vent = Vents.find(v, e, g);
        System.out.printf(Locale.ROOT, "%s, %s%n%s%nvent %d,%d Y %d, found in %.0f ms (%,d columns)%n", v, Activity.of(v), e, vent[0], vent[1], g.height(vent[0], vent[1]), (System.nanoTime() - t) / 1e6,
                g.columns() - before);
        LavaFlow f = new LavaFlow(g, vent[0], vent[1], e.lava(), v.shield(), e.seed());
        long dayTicks = Math.round((e.end() - e.start()) * 24000);

        double a0 = Math.atan2(vent[1] - v.z(), vent[0] - v.x());
        int side = 2 * half, w = side, h = side / 2 + 260, top = 24;
        BufferedImage im = new BufferedImage(2 * w + 10, 2 * (h + top), BufferedImage.TYPE_INT_RGB);
        Graphics2D d = im.createGraphics();
        d.setColor(Color.WHITE);
        d.fillRect(0, 0, im.getWidth(), im.getHeight());

        Map<Long, LavaCover> covers = new HashMap<>();
        int[] changes = {0}, lays = {0};
        LavaCover.Blocks world = new LavaCover.Blocks() {
            public int open(int x, int z) { return g.height(x, z); }
            public void lay(int x, int y, int z, int heat) { changes[0]++; lays[0]++; }
            public void turn(int x, int y, int z, int heat, boolean on) { changes[0]++; }
        };
        java.util.Set<Long> fresh = new java.util.LinkedHashSet<>();
        java.util.ArrayDeque<Long> round = new java.util.ArrayDeque<>();
        double[] at = {0.12, 0.45, 1.02, 0};
        long ran = 0, run = 0, cover = 0, worst = 0, bytes = 0;
        int shot = 0, most = 0, ground = g.columns(), chunks = 0;
        for (long k = 0; shot < 4; k++) {
            long t0 = System.nanoTime();
            for (int left = RUNS; !f.ended(); ran = Math.min(k, ran + LEAP)) {
                left -= f.step(left, e.out(e.start() + ran / 24000.0), (int) ran, (x, y, z) -> fresh.add(PyroFlow.key(x >> 4, z >> 4)));
                if (left <= 0 || ran >= k) break;
            }
            long t1 = System.nanoTime();
            int left = CHANGES, was = changes[0];
            for (var it = fresh.iterator(); it.hasNext() && left > 0; ) {
                long c = it.next();
                int n = covers.computeIfAbsent(c, o -> new LavaCover(1)).sync(f, (int) c, (int) (c >> 32), k, left, world);
                if (n < left) it.remove();
                left -= n;
            }
            if (round.isEmpty() && k % 20 == 0) round.addAll(f.chunks());
            for (int i = 0; i < 4 && left > 0 && !round.isEmpty(); i++) {
                long c = round.poll();
                left -= covers.computeIfAbsent(c, o -> new LavaCover(1)).sync(f, (int) c, (int) (c >> 32), k, left, world);
            }
            long t2 = System.nanoTime();
            run += t1 - t0;
            cover += t2 - t1;
            if (k > 200) worst = Math.max(worst, t2 - t0);
            most = Math.max(most, changes[0] - was);
            boolean cold = k > dayTicks + LavaFlow.COLD;
            if (shot < 3 ? k < at[shot] * dayTicks : !cold) continue;
            draw(im, g, f, vent, a0, half, k, shot % 2 * (w + 10), shot / 2 * (h + top) + top, w, h);
            d.setColor(Color.BLACK);
            if (shot == 2) mark(d, g, f, vent, vent, a0, half, "comes out at " + vent[0] + " " + g.height(vent[0], vent[1]) + " " + vent[1], 0, h + 2 * top, h);
            if (shot == 2) {
                int[] end = end(f, vent);
                mark(d, g, f, vent, end, a0, half, "ends at " + end[0] + " " + g.height(end[0], end[1]) + " " + end[1], 0, h + 2 * top, h);
            }
            d.drawString(String.format(Locale.ROOT, shot == 3 ? "cold: %.1f days after the start" : "%.2f days after the start: %,d blocks", shot == 3 ? k / 24000.0 : k / 24000.0, f.laid()), shot % 2 * (w + 10) + 8, shot / 2 * (h + top) + 16);
            if (shot == 2) {
                chunks = f.chunks().size();
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                try (DataOutputStream o = new DataOutputStream(new GZIPOutputStream(b))) { f.write(o); }
                bytes = b.size();
            }
            shot++;
        }
        int far = 0, wide = 0, fx = 0, fz = 0, deep = 0;
        for (long c : f.chunks()) for (int i = 0; i < 256; i++) {
            int x = ((int) c << 4) + (i & 15), z = ((int) (c >> 32) << 4) + (i >> 4), n = f.depth(x, z);
            if (n == 0) continue;
            wide++;
            deep = Math.max(deep, n);
            int r = (int) Math.hypot(x - vent[0], z - vent[1]);
            if (r > far) { far = r; fx = x; fz = z; }
        }
        System.out.printf(Locale.ROOT, "laid %,d of %,d, lost %,d; reaches %d blocks, to %d %d %d; %,d columns in %d chunks, at most %d deep%n", f.laid(), e.lava(), f.lost(), far, fx, g.height(fx, fz), fz, wide, chunks, deep);
        System.out.printf(Locale.ROOT, "run %.0f ms (with %,d new ground columns), blocks to change %.0f ms, worst tick %.1f ms; %,d blocks laid, %,d changed in all, at most %d a tick; saved %,d bytes%n", run / 1e6,
                g.columns() - ground, cover / 1e6, worst / 1e6, lays[0], changes[0], most, bytes);
        File out = new File(a[1]).getAbsoluteFile();
        out.getParentFile().mkdirs();
        javax.imageio.ImageIO.write(im, "png", out);
        System.out.println(out);
    }

    private static int[] end(LavaFlow f, int[] vent) {
        int[] end = vent;
        double far = 0;
        for (long c : f.chunks()) for (int i = 0; i < 256; i++) {
            int x = ((int) c << 4) + (i & 15), z = ((int) (c >> 32) << 4) + (i >> 4);
            double r = Math.hypot(x - vent[0], z - vent[1]);
            if (f.depth(x, z) > 0 && r > far) { far = r; end = new int[]{x, z}; }
        }
        return end;
    }

    /** A label beside a place, with a line to it. */
    private static void mark(Graphics2D d, MadeGround g, LavaFlow f, int[] vent, int[] at, double a, int half, String text, int left, int up, int h) {
        double c = Math.cos(a), s = Math.sin(a), dx = at[0] - vent[0] - 0.45 * half * c, dz = at[1] - vent[1] - 0.45 * half * s;
        int x = left + (int) (half + dx * s - dz * c), y = up + (int) (h - 20 - (half - dx * c - dz * s) * 0.55 - (top(g, f, at[0], at[1]) - g.height(vent[0], vent[1]) + 160) * 0.8);
        d.drawLine(x, y, x + 90, y);
        d.drawString(text, x + 94, y + 4);
    }

    /** Seen from downhill, 40 degrees from above, one pixel a block. */
    private static void draw(BufferedImage im, MadeGround g, LavaFlow f, int[] vent, double a, int half, long now, int left, int up, int w, int h) {
        double c = Math.cos(a), s = Math.sin(a);
        double mx = vent[0] + 0.45 * half * c, mz = vent[1] + 0.45 * half * s;
        int[] ys = new int[2 * half + 1];
        int base = g.kind(vent[0], vent[1]) == com.earthterrain.volcano.core.Ground.Kind.OPEN ? g.height(vent[0], vent[1]) : 100;
        for (int i = 0; i < w; i++) {
            int filled = h;
            // From near (downhill) to far.
            for (int k = 0; k < 2 * half && filled > 0; k++) {
                double fw = half - k, u = i - half;
                int x = (int) Math.floor(mx + fw * c + u * s), z = (int) Math.floor(mz + fw * s - u * c);
                boolean wet = g.kind(x, z) == com.earthterrain.volcano.core.Ground.Kind.WATER;
                int d = f.depth(x, z), y = top(g, f, x, z);
                int row = (int) (h - 20 - k * 0.55 - (y - base + 160) * 0.8);
                if (k == 0) filled = Math.min(h, row + 1);
                if (row >= filled) continue;
                double light = Math.max(0.45, Math.min(1.3, 1 + 0.12 * (top(g, f, x - 1, z - 1) - top(g, f, x + 1, z + 1))));
                int heat = d > 0 ? f.heat(x, z, now) : -1;
                int[] q = heat == 2 ? new int[]{255, 130, 25} : heat == 1 ? new int[]{150, 50, 25} : heat == 0 ? new int[]{62, 58, 64} : wet ? new int[]{70, 130, 215} : new int[]{150, 172, 120};
                if (heat == 2 || wet) light = 1;
                int rgb = new Color(clamp(q[0] * light), clamp(q[1] * light), clamp(q[2] * light)).getRGB();
                for (int r = Math.max(0, row); r < filled; r++) im.setRGB(left + i, up + r, rgb);
                filled = Math.max(0, row);
            }
            for (int r = 0; r < filled; r++) im.setRGB(left + i, up + r, 0xDCE8F2);
        }
    }

    private static int top(MadeGround g, LavaFlow f, int x, int z) {
        return g.kind(x, z) == com.earthterrain.volcano.core.Ground.Kind.OPEN ? g.height(x, z) + f.depth(x, z) : water(g, x, z);
    }

    /** About the height of the water: that of the nearest bank. */
    private static int water(MadeGround g, int x, int z) {
        for (int r = 1; r < 300; r++) for (int[] o : new int[][]{{r, 0}, {-r, 0}, {0, r}, {0, -r}})
            if (g.kind(x + o[0], z + o[1]) == com.earthterrain.volcano.core.Ground.Kind.OPEN) return g.height(x + o[0], z + o[1]) - 1;
        return 62;
    }

    private static int clamp(double v) {
        return (int) Math.max(0, Math.min(255, v));
    }
}
