package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.Simplex;
import com.earthterrain.gen.core.Volcanoes.Volcano;
import com.earthterrain.volcano.core.EruptionClock;
import com.earthterrain.volcano.core.LavaFlow;
import com.earthterrain.volcano.core.PyroFlow;
import com.earthterrain.volcano.core.StreamPlan;
import com.earthterrain.volcano.core.Vents;
import com.earthterrain.volcano.run.Beds;
import com.earthterrain.volcano.run.MadeGround;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Streams buried by a pyroclastic flow or by lava, before, just after and as they come back, over the real blocks, slantwise from the south (G4.1.1.16, .18).
 * gradlew runBiomeAudit -PauditMain=com.earthterrain.gen.chunk.BuriedView --args="seed out.png volcano-x,z half-size flow|lava [x,z]"
 * Without a place to look at: where the most is buried.
 */
public final class BuriedView {
    private static final int SCALE = 4;

    private static int cx, cz, half;
    private static ColumnSampler sampler;
    private static Beds beds;
    private static final Map<Long, int[]> land = new HashMap<>();
    private static final Map<Long, PyroFlow.Chunk> hits = new HashMap<>();
    private static LavaFlow lava;
    private static MadeGround bare, over;

    public static void main(String[] a) throws Exception {
        long seed = Long.parseLong(a[0]);
        int vx = Integer.parseInt(a[2].split(",")[0]), vz = Integer.parseInt(a[2].split(",")[1]);
        half = Integer.parseInt(a[3]);
        ColumnSampler cs = new ColumnSampler(new RiverScan.Source(seed, Path.of("build/scan-regions-" + seed)));
        sampler = cs;
        beds = new Beds(cs, k -> true);
        Volcano v = cs.rm.noise().volcanoes.in(vx - 500, vz - 500, vx + 500, vz + 500).get(0);
        boolean flow = a[4].equals("flow");
        double[] days;
        if (flow) {
            ColumnSampler.Column c = new ColumnSampler.Column();
            Map<Long, Float> heights = new HashMap<>();
            PyroFlow f = new PyroFlow(v, 1, (i, j) -> heights.computeIfAbsent(PyroFlow.key(i, j), k -> {
                cs.sample(i * 4 + 2, j * 4 + 2, c);
                return (float) Math.max(c.surfaceY, c.waterTop);
            }));
            while (f.step(50_000)) { }
            hits.putAll(f.chunks());
            days = new double[]{-1, 0, 1, 4, 14, 26};
        } else {
            bare = new MadeGround(cs, k -> true);
            over = new MadeGround(cs, k -> true, beds);
            EruptionClock.Eruption e = new EruptionClock(seed).eruption(v, 0);
            e = new EruptionClock.Eruption(e.number(), e.smoke(), e.rumbling(), e.start(), e.end(), e.cold(), e.lava(), Simplex.mix(e.seed() + 1));
            int[] vent = Vents.find(v, e, bare);
            for (MadeGround g : new MadeGround[]{bare, over}) {
                lava = new LavaFlow(g, vent[0], vent[1], e.lava(), v.shield(), e.seed());
                while (!lava.ended()) lava.step(100_000, Integer.MAX_VALUE, 0, (x, y, z) -> {});
                int far = 0, wide = 0;
                int[] end = vent;
                for (long c : lava.chunks()) for (int i = 0; i < 256; i++) {
                    int x = ((int) c << 4) + (i & 15), z = ((int) (c >> 32) << 4) + (i >> 4), r = (int) Math.hypot(x - vent[0], z - vent[1]);
                    if (lava.depth(x, z) == 0) continue;
                    wide++;
                    if (r > far) { far = r; end = new int[]{x, z}; }
                }
                System.out.printf(Locale.ROOT, "%s: vent %d %d Y %d; laid %,d of %,d, lost %,d; %d blocks far, to %d %d; %,d columns%n", g == bare ? "stopped by streams" : "across streams",
                        vent[0], vent[1], bare.height(vent[0], vent[1]), lava.laid(), e.lava(), lava.lost(), far, end[0], end[1], wide);
            }
            days = new double[]{-1, 0, 9, 25, 45, 61};
        }
        long t = System.nanoTime();
        long buried = 0, blocks = 0, plans = 0, streams = 0;
        int best = -1;
        for (long k : flow ? hits.keySet() : lava.chunks()) {
            if (flow && java.util.stream.IntStream.range(0, 16).noneMatch(n -> hits.get(k).parcels(n) >= StreamPlan.LEAST)) continue;
            StreamPlan p = beds.plan((int) k, (int) (k >> 32));
            plans++;
            int n = 0;
            for (int c = 0; c < 256; c++) if (filled(p, k, c)) { n++; blocks += p.top[c] - p.bed[c]; if (p.stream(c, StreamPlan.MIDDLE)) streams++; }
            buried += n;
            if (n > best) { best = n; cx = ((int) k << 4) + 8; cz = ((int) (k >> 32) << 4) + 8; }
        }
        System.out.printf(Locale.ROOT, "%,d columns of water filled (%,d of streams), %,d blocks; %,d chunk plans, %.1f ms each%n", buried, streams, blocks, plans, (System.nanoTime() - t) / 1e6 / plans);
        if (a.length > 5) { cx = Integer.parseInt(a[5].split(",")[0]); cz = Integer.parseInt(a[5].split(",")[1]); }
        int w = 2 * half * SCALE, h = (int) (2 * half * SCALE * 0.6) + 40 * SCALE, top = 22;
        BufferedImage im = new BufferedImage(3 * w + 20, 2 * (h + top), BufferedImage.TYPE_INT_RGB);
        Graphics2D d = im.createGraphics();
        d.setColor(Color.WHITE);
        d.fillRect(0, 0, im.getWidth(), im.getHeight());
        d.setColor(Color.BLACK);
        for (int s = 0; s < 6; s++) {
            int left = s % 3 * (w + 10), up = s / 3 * (h + top) + top;
            draw(im, days[s], left, up, w, h);
            d.drawString((days[s] < 0 ? "before" : days[s] == 0 ? "just after" : String.format(Locale.ROOT, "%.0f days after", days[s])) + (s == 0 ? ", middle " + cx + " " + at(cx, cz)[0] + " " + cz : ""), left + 8, up - 7);
        }
        System.out.println("middle " + cx + " " + at(cx, cz)[0] + " " + cz);
        File out = new File(a[1]).getAbsoluteFile();
        out.getParentFile().mkdirs();
        javax.imageio.ImageIO.write(im, "png", out);
        System.out.println(out);
    }

    private static boolean filled(StreamPlan p, long chunk, int c) {
        if (lava != null) return p.lavaFills(c) && lava.depth(((int) chunk << 4) + (c & 15), ((int) (chunk >> 32) << 4) + (c >> 4)) > 0;
        PyroFlow.Chunk hit = hits.get(chunk);
        return hit != null && p.flowFills(c, hit.parcels((c >> 6) * 4 + (c >> 2 & 3)));
    }

    /** Y and colour of the top of a column on a day. */
    private static int[] look(int x, int z, double day) {
        int[] g = at(x, z);
        long chunk = PyroFlow.key(x >> 4, z >> 4);
        int c = (z & 15) << 4 | x & 15;
        int wet = 0x4682D7, land = 0x96AC78;
        if (day < 0) return new int[]{Math.max(g[0], g[1]), g[1] > g[0] ? wet : land};
        StreamPlan p = beds.plan(x >> 4, z >> 4);
        boolean fill = filled(p, chunk, c);
        if (lava != null) {
            int deep = lava.depth(x, z);
            if (deep == 0 || fill && day >= p.lavaOpens(c)) return new int[]{Math.max(g[0], g[1]), g[1] > g[0] ? wet : land};
            return new int[]{Math.max(g[0], g[1]) + deep, day == 0 ? 0xFF8219 : Simplex.hash01(7, x >> 1, z >> 1) < 0.3 ? 0x3A363C : 0x4C4A50};
        }
        PyroFlow.Chunk hit = hits.get(chunk);
        boolean came = hit != null && hit.from[(c >> 6) * 4 + (c >> 2 & 3)] >= 0;
        if (fill && day < p.flowOpens(c)) return new int[]{p.top[c] - (day >= p.blast(c) ? p.pit(c) : 0), day >= p.blast(c) && p.pit(c) > 0 ? 0x5E615C : 0x8C8C88};
        return new int[]{Math.max(g[0], g[1]), g[1] > g[0] ? wet : came ? 0xA5A4A0 : land};
    }

    private static int[] at(int x, int z) {
        return land.computeIfAbsent(PyroFlow.key(x, z), k -> {
            ColumnSampler.Column c = new ColumnSampler.Column();
            sampler.sample(x, z, c);
            return new int[]{c.surfaceY, c.waterTop};
        });
    }

    /** From the south, 40 degrees from above. */
    private static void draw(BufferedImage im, double day, int left, int up, int w, int h) {
        int base = Math.max(at(cx, cz)[0], at(cx, cz)[1]);
        for (int i = 0; i < 2 * half; i++) {
            int filled = h;
            for (int k = 0; k < 2 * half && filled > 0; k++) {
                int x = cx - half + i, z = cz + half - k;
                int[] q = look(x, z, day), n = look(x, z - 1, day), e = look(x - 1, z, day);
                double y = h - 20 * SCALE - k * SCALE * 0.6 - (q[0] - base) * SCALE * 0.8;
                boolean flat = q[1] == 0x4682D7 || q[1] == 0xFF8219;
                double light = flat ? 1 : Math.max(0.55, Math.min(1.25, 1 + 0.13 * (q[0] - n[0]) + 0.13 * (q[0] - e[0])));
                int lit = shade(q[1], light), side = shade(q[1], 0.6);
                int to = (int) Math.min(filled, Math.ceil(y + SCALE * 0.6));
                for (int r = Math.max(0, (int) y); r < filled; r++) for (int s = 0; s < SCALE; s++) im.setRGB(left + i * SCALE + s, up + r, r < to ? lit : side);
                filled = Math.max(0, Math.min(filled, (int) y));
            }
            for (int r = 0; r < filled; r++) for (int s = 0; s < SCALE; s++) im.setRGB(left + i * SCALE + s, up + r, 0xDCE8F2);
        }
    }

    private static int shade(int rgb, double by) {
        int out = 0;
        for (int s = 0; s < 24; s += 8) out |= (int) Math.max(0, Math.min(255, (rgb >> s & 255) * by)) << s;
        return out;
    }
}
