package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.RegionSource;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

/**
 * Counts dams (G1.5.5.21): narrow strips of dry land with water close on both sides that cut one body of water off from
 * the next. tools/damscan.py runs it over ordinary ground and the riverscan areas.
 * java ... DamScan --seed 8675309 [--out dir] [--list] [--png] x0,z0,x1,z1,name ...
 */
public final class DamScan {
    /** Widest dry strip that counts, in blocks along an axis, and how far above the higher water it may stand. */
    static final int WIDTH = 8, RISE = 6;
    /** Two waters joined by water within this many blocks of the strip are one shore going round a point: no dam. */
    static int AROUND = 24;

    /** One strip: cells, where, narrowest width, both water tops, kinds (0 sea, 1 region river, 2 lake, 3 plan river), in a drawn channel. */
    record Dam(int cells, int x, int z, int width, int lowTop, int highTop, int ground, String kinds, int inChannel, int length) {
        /** Cuts across a channel, or is short: land running along between two rivers is not a dam. */
        boolean across() { return inChannel > 0 || length <= 2 * WIDTH; }
    }

    /** Count strips beside a floodplain's ponds too ({@code --ponds}). */
    static boolean PONDS;

    /** --list also prints the first lake mouth steps of each area. */
    static boolean LIST_MOUTHS;

    /** Open-water counts of the last scan, see {@link #openWater}. */
    static int[] last;
    /** River columns of the last scan on every tenth row and column, so a test needn't sample them again. */
    static int riverTenth;

    static List<Dam> scan(RegionSource src, int x0, int z0, int x1, int z1, File png) throws Exception {
        int w = x1 - x0, h = z1 - z0;
        int[] surf = new int[w * h], top = new int[w * h];
        byte[] kind = new byte[w * h];
        boolean[] chan = new boolean[w * h], pond = new boolean[w * h], fall = new boolean[w * h]; // round a waterfall's face: a sheer drop is meant to be there
        ColumnSampler cs = new ColumnSampler(src);
        cs.smallRelief = !RiverScan.NO_RELIEF;
        ColumnSampler.Column c = new ColumnSampler.Column();
        int S = 16;
        riverTenth = 0;
        for (int cz = z0; cz < z1; cz += S) for (int cx = x0; cx < x1; cx += S) {
            cs.prepareRivers(cx, cz, cx + S - 1, cz + S - 1);
            List<double[]> near = new ArrayList<>();
            for (double[] g : cs.debugSegments()) {
                double r = Math.max(g[6], g[7]);
                if (Math.max(g[0], g[2]) + r < cx || Math.min(g[0], g[2]) - r > cx + S || Math.max(g[1], g[3]) + r < cz || Math.min(g[1], g[3]) - r > cz + S) continue;
                near.add(g);
            }
            for (int z = cz; z < Math.min(z1, cz + S); z++) for (int x = cx; x < Math.min(x1, cx + S); x++) {
                cs.sample(x, z, c);
                int i = (z - z0) * w + x - x0;
                surf[i] = c.surfaceY;
                fall[i] = c.nearFall;
                pond[i] = c.pond;
                if (c.river && (x - x0) % 10 == 0 && (z - z0) % 10 == 0) riverTenth++;
                top[i] = c.waterTop > c.surfaceY ? c.waterTop : Integer.MIN_VALUE;
                kind[i] = (byte) (c.river ? (c.debugKind == 2 ? 3 : 1) : c.lake ? 2 : 0);
                if (top[i] != Integer.MIN_VALUE) continue;
                for (double[] g : near) {
                    double dx = g[2] - g[0], dz = g[3] - g[1], l2 = dx * dx + dz * dz;
                    double t = l2 > 0 ? Math.max(0, Math.min(1, ((x + 0.5 - g[0]) * dx + (z + 0.5 - g[1]) * dz) / l2)) : 0;
                    if (Math.hypot(g[0] + dx * t - x - 0.5, g[1] + dz * t - z - 0.5) < 0.6 * Math.max(1, g[6] + (g[7] - g[6]) * t)) { chan[i] = true; break; }
                }
            }
        }
        // Water bodies within a window are told apart by a flood fill around each strip.
        boolean[] dam = new boolean[w * h];
        int[] ea = new int[w * h], eb = new int[w * h], wd = new int[w * h];
        int[] dirs = {1, w, w + 1, w - 1};
        for (int z = WIDTH + 1; z < h - WIDTH - 1; z++) for (int x = WIDTH + 1; x < w - WIDTH - 1; x++) {
            int i = z * w + x;
            if (top[i] != Integer.MIN_VALUE) continue;
            for (int q = 0; q < 4; q++) {
                int d = dirs[q], a = 1, b = 1, max = surf[i], lim = q < 2 ? WIDTH : (int) (WIDTH / 1.4);
                while (a <= lim && top[i + a * d] == Integer.MIN_VALUE) { max = Math.max(max, surf[i + a * d]); a++; }
                if (a > lim) continue;
                while (a + b - 1 <= lim && top[i - b * d] == Integer.MIN_VALUE) { max = Math.max(max, surf[i - b * d]); b++; }
                if (a + b - 1 > lim) continue;
                int ia = i + a * d, ib = i - b * d, hi = Math.max(top[ia], top[ib]);
                if (max > hi + RISE) continue;
                if (dam[i] && wd[i] <= a + b - 1) continue;
                dam[i] = true; ea[i] = ia; eb[i] = ib; wd[i] = a + b - 1;
            }
        }
        List<Dam> out = new ArrayList<>();
        boolean[] seen = new boolean[w * h], bad = new boolean[w * h];
        int[] st = new int[w * h], mark = new int[w * h];
        int stamp = 0;
        for (int i0 = 0; i0 < w * h; i0++) {
            if (!dam[i0] || seen[i0]) continue;
            int n = 0, p = 0;
            st[n++] = i0; seen[i0] = true;
            int best = -1, in = 0, cells = 0, mnx = w, mxx = 0, mnz = h, mxz = 0;
            while (p < n) {
                int i = st[p++], x = i % w, z = i / w;
                for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
                    int xx = x + dx, zz = z + dz;
                    if (xx < 0 || zz < 0 || xx >= w || zz >= h) continue;
                    int j = zz * w + xx;
                    if (dam[j] && !seen[j]) { seen[j] = true; st[n++] = j; }
                }
            }
            int[] comp = java.util.Arrays.copyOf(st, n);
            // Cells whose two waters are joined close by are points of land, not dams.
            for (int i : comp) {
                // Land between the ponds of a floodplain, or a pond and its river, is meant to be there (G1.5.5.2.5).
                if (!PONDS && (pond[ea[i]] || pond[eb[i]])) continue;
                stamp++;
                if (joined(top, mark, stamp, w, h, ea[i], eb[i], i)) continue;
                int x = i % w, z = i / w;
                cells++; bad[i] = true;
                if (chan[i]) in++;
                mnx = Math.min(mnx, x); mxx = Math.max(mxx, x); mnz = Math.min(mnz, z); mxz = Math.max(mxz, z);
                if (best < 0 || wd[i] < wd[best]) best = i;
            }
            if (best < 0) continue;
            int ta = top[ea[best]], tb = top[eb[best]], ka = kind[ea[best]], kb = kind[eb[best]];
            out.add(new Dam(cells, x0 + best % w, z0 + best / w, wd[best], Math.min(ta, tb), Math.max(ta, tb), surf[best],
                    Math.min(ka, kb) + "-" + Math.max(ka, kb) + (pond[ea[best]] || pond[eb[best]] ? "p" : ""), in, Math.max(mxx - mnx, mxz - mnz) + 1));
        }
        last = openWater(surf, top, kind, fall, w, h, x0, z0);
        if (png != null) {
            var img = new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB);
            for (int i = 0; i < w * h; i++) {
                int g = Math.min(255, Math.max(0, 70 + Math.floorMod(surf[i], 64) * 2));
                int b = 120 + Math.floorMod(top[i] * 23, 130);
                int[] col = {0x102060, (20 << 16) | (b / 2 << 8) | b, (b << 8) | b, (90 << 16) | (b / 3 << 8) | b};
                img.setRGB(i % w, i / w, bad[i] ? (chan[i] ? 0xFF0000 : 0xFFA000) : top[i] != Integer.MIN_VALUE ? col[kind[i]] : g << 16 | g << 8 | g * 4 / 5);
            }
            png.getParentFile().mkdirs();
            javax.imageio.ImageIO.write(img, "png", png);
        }
        return out;
    }

    /** How near lake water a water step counts as the river's mouth. */
    static final int MOUTH = 16;

    /** {dry bits of at most 16 blocks with water all round, river-lake neighbours at different levels, beds there 3+ apart,
     * water steps of 2+ with lake water within {@link #MOUTH} blocks}; waterfalls are no steps. */
    private static int[] openWater(int[] surf, int[] top, byte[] kind, boolean[] fall, int w, int h, int x0, int z0) {
        int bits = 0, mouth = 0, ledge = 0, steps = 0;
        boolean[] seen = new boolean[w * h];
        int[] st = new int[w * h];
        for (int i0 = 0; i0 < w * h; i0++) {
            if (top[i0] != Integer.MIN_VALUE) {
                for (int d : new int[]{1, w}) {
                    int j = i0 + d;
                    if (j >= w * h || d == 1 && j % w == 0 || top[j] == Integer.MIN_VALUE) continue;
                    if (fall[i0] && fall[j] && Math.abs(top[i0] - top[j]) >= 4) continue; // a waterfall (G1.9.15.2.1), as in RiverScan
                    if (Math.abs(top[i0] - top[j]) >= 2 && lakeNear(top, kind, w, h, i0)) steps++;
                    if (kind[i0] == kind[j] || kind[i0] != 2 && kind[j] != 2) continue;
                    if (top[i0] != top[j] && mouth++ < 8 && LIST_MOUTHS) System.out.println("  mouth step " + (x0 + i0 % w) + "," + (z0 + i0 / w) + " tops " + top[i0] + "/" + top[j]);
                    if (Math.abs(surf[i0] - surf[j]) >= 3) ledge++;
                }
                continue;
            }
            if (seen[i0]) continue;
            int n = 0, p = 0;
            boolean edge = false;
            st[n++] = i0; seen[i0] = true;
            while (p < n) {
                int i = st[p++], x = i % w, z = i / w;
                if (x == 0 || z == 0 || x == w - 1 || z == h - 1) { edge = true; continue; }
                for (int d : new int[]{1, -1, w, -w}) if (top[i + d] == Integer.MIN_VALUE && !seen[i + d]) { seen[i + d] = true; st[n++] = i + d; }
            }
            if (!edge && n <= 16) bits++;
        }
        return new int[]{bits, mouth, ledge, steps};
    }

    private static boolean lakeNear(int[] top, byte[] kind, int w, int h, int i) {
        for (int z = Math.max(0, i / w - MOUTH); z <= Math.min(h - 1, i / w + MOUTH); z++)
            for (int x = Math.max(0, i % w - MOUTH); x <= Math.min(w - 1, i % w + MOUTH); x++)
                if (kind[z * w + x] == 2 && top[z * w + x] != Integer.MIN_VALUE) return true;
        return false;
    }

    /** Whether water joins a and b within {@link #AROUND} blocks of the centre cell. */
    private static boolean joined(int[] top, int[] mark, int stamp, int w, int h, int a, int b, int centre) {
        int cx = centre % w, cz = centre / w, n = 0, p = 0;
        int[] q = new int[(2 * AROUND + 1) * (2 * AROUND + 1)];
        q[n++] = a; mark[a] = stamp;
        while (p < n) {
            int i = q[p++];
            if (i == b) return true;
            int x = i % w, z = i / w;
            for (int k = 0; k < 4; k++) {
                int xx = x + (k == 0 ? 1 : k == 1 ? -1 : 0), zz = z + (k == 2 ? 1 : k == 3 ? -1 : 0);
                if (xx < 0 || zz < 0 || xx >= w || zz >= h || Math.abs(xx - cx) > AROUND || Math.abs(zz - cz) > AROUND) continue;
                int j = zz * w + xx;
                if (top[j] != Integer.MIN_VALUE && mark[j] != stamp) { mark[j] = stamp; q[n++] = j; }
            }
        }
        return false;
    }

    public static void main(String[] args) throws Exception {
        long seed = 8675309;
        String out = "build/dams", regions = null;
        boolean list = false, png = false;
        List<String> areas = new ArrayList<>();
        for (int a = 0; a < args.length; a++) {
            switch (args[a]) {
                case "--norocks" -> com.earthterrain.gen.core.RockField.ENABLED = false;
                case "--novolcanoes" -> com.earthterrain.gen.core.Volcanoes.ENABLED = false;
                case "--norelief" -> RiverScan.NO_RELIEF = true;
                case "--seed" -> seed = Long.parseLong(args[++a]);
                case "--out" -> out = args[++a];
                case "--around" -> AROUND = Integer.parseInt(args[++a]);
                case "--regions" -> regions = args[++a];
                case "--bays" -> { // low max, fine max (tuning)
                    String[] q = args[++a].split(",");
                    ColumnSampler.LOW_BAY_MAX = Double.parseDouble(q[0]);
                    ColumnSampler.FINE_BAY_MAX = Double.parseDouble(q[1]);
                }
                case "--nofalls" -> com.earthterrain.gen.core.Falls.ENABLED = false;
                case "--lakePass" -> com.earthterrain.gen.core.RiverNetwork.LAKE_PASS = Double.parseDouble(args[++a]);
                case "--backwater" -> com.earthterrain.gen.core.RiverNetwork.BACKWATER = Double.parseDouble(args[++a]);
                case "--outlet" -> com.earthterrain.gen.core.RiverNetwork.OUTLET_DROP = Double.parseDouble(args[++a]);
                case "--list" -> list = LIST_MOUTHS = true;
                case "--png" -> png = true;
                case "--ponds" -> PONDS = true;
                default -> areas.add(args[a]);
            }
        }
        RiverScan.Source src = new RiverScan.Source(seed, new File(regions != null ? regions : out + "/regions").toPath());
        for (String s : areas) {
            RiverScan.Area ar = RiverScan.Area.parse(s);
            List<Dam> dams = scan(src, ar.x0(), ar.z0(), ar.x1(), ar.z1(), png ? new File(out, ar.name() + ".png") : null);
            TreeMap<String, Integer> why = new TreeMap<>();
            int across = 0, in = 0;
            for (Dam d : dams) {
                if (d.across()) across++;
                if (d.inChannel > 0) in++;
                why.merge(d.kinds + (d.inChannel > 0 ? "c" : d.across() ? "" : "long"), 1, Integer::sum);
                if (list) System.out.println("  " + seed + " " + d);
            }
            double km2 = (ar.x1() - ar.x0()) / 1000.0 * (ar.z1() - ar.z0()) / 1000.0;
            System.out.printf("DAMS %s %d km2 %.2f dams %d inChannel %d all %d %s bits %d mouthSteps %d ledges %d%n", ar.name(), seed, km2, across, in, dams.size(), why, last[0], last[1], last[2]);
        }
    }
}
