package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.BiomeId;
import com.earthterrain.gen.core.Grid;
import com.earthterrain.gen.core.RockField;
import com.earthterrain.gen.core.Rocks;
import com.earthterrain.gen.core.Simplex;
import com.earthterrain.gen.core.Strata;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;

/**
 * Slopes as they look from in front, with the rock, sand, soil and snow of {@link Surface} in plain colours (no Minecraft here, no plants), and how strong their shelves and bands
 * are. Uses nothing a branch may lack, so the same file can be run on two branches to compare them.
 * gradlew runBiomeAudit -PauditMain=com.earthterrain.gen.chunk.SlopeView --args="find seed" lists steep 256-block squares by
 * kind (desert, hard rock, forest, chalk and hard coast); --args="seed out.png x,z,rot ..." (rot 0-3: looking north,
 * east, south, west; -1: up the slope) draws squares side by side and prints per square: slope columns, level treads, ledge risers, steep
 * faces, bare rock. --args="3d seed out.png x,z,rot,size ..." draws the blocks themselves in three dimensions with sunlight
 * and shadows, overhangs and sea caves too: each square without (top) and with them (bottom); x,z is its middle, rot where it is seen from; after size the angle from above and the height looked at may follow.
 * With -Ddry=true the water is left out, to see the sea floor; -Dwidth=1400 draws a finer picture (700 wide otherwise). -Dtrench=true: streams cut 24 deep on long hillsides too, notches at the shore (before G1.9.43, G1.9.42).
 * "falls" instead of "3d" draws each square without and with the worn rock round its waterfall ({@link FallRocks}), falling water too; rot is then
 * counted from looking straight at the fall.
 * "caves" is the same view with the falling water (top) and without it (bottom), to see the hollow behind it ({@link FallCaves}).
 * "rocks" instead of "3d" draws each square without and with its boulders and crags ({@link Rocks}). "flat seed out.png k,0,rot,size" shows
 * the k-th crag on level ground, in a forest (top) and on the steppe (bottom).
 * "slide" instead of "3d" draws the ground before (top) and after (bottom) the landslide nearest to x,z that rain could set off (G4.3.4), and
 * says how far it runs and what working it out costs.
 * "top" does the same with the volcano nearest to x,z losing its top (G4.1.1.12), and says how much of it goes.
 * "mud" draws the ash of a pyroclastic flow (top) and what the mudflow leaves that rain makes of it (bottom), "mudnow" the mud itself at its highest (bottom), {@link MudView}.
 */
public final class SlopeView {
    static final int N = 256;

    public static void main(String[] a) throws Exception {
        if (Boolean.getBoolean("trench")) { com.earthterrain.gen.core.Rivers.HOPELESS = 99; com.earthterrain.gen.core.Shelf.NOTCHES = false; }
        if (a[0].equals("find")) { for (int i = 1; i < a.length; i++) find(Long.parseLong(a[i])); return; }
        if (a[0].equals("3d") || a[0].equals("rocks") || a[0].equals("flat") || a[0].equals("falls") || a[0].equals("caves") || a[0].equals("slide") || a[0].equals("top") || a[0].startsWith("mud")) { solid(a); return; }
        long seed = Long.parseLong(a[0]);
        ColumnSampler cs = new ColumnSampler(new RiverScan.Source(seed, Path.of("build/slopeview-" + seed)));
        BufferedImage img = new BufferedImage((a.length - 2) * (2 * N + 8), 620, BufferedImage.TYPE_INT_RGB);
        for (int i = 2; i < a.length; i++) {
            String[] p = a[i].split(",");
            draw(cs, Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]), img, (i - 2) * (2 * N + 8));
        }
        ImageIO.write(img, "png", new File(a[1]));
    }

    /** Blocks in three dimensions, seen from above at 30 degrees, parallel rays. */
    static void solid(String[] a) throws Exception {
        long seed = Long.parseLong(a[1]);
        int vw = Integer.getInteger("width", 700), vh = vw * 4 / 5;
        BufferedImage img = new BufferedImage((a.length - 3) * (vw + 6), 2 * (vh + 6), BufferedImage.TYPE_INT_RGB);
        for (int i = 3; i < a.length; i++) for (int on = 0; on < 2; on++) {
            String[] p = a[i].split(",");
            boolean caves = a[0].equals("caves"), falls = caves || a[0].equals("falls");
            Overhangs.ENABLED = SeaCaves.ENABLED = on == 1 || a[0].equals("rocks") || falls;
            FallRocks.ENABLED = on == 1 || !falls || caves;
            int n = p.length > 3 ? Integer.parseInt(p[3]) : 72, x0 = Integer.parseInt(p[0]) - n / 2, z0 = Integer.parseInt(p[1]) - n / 2;
            boolean flat = a[0].equals("flat");
            Level level = new Level(on == 0 ? BiomeId.FOREST : BiomeId.COLD_STEPPE);
            var wn = new com.earthterrain.gen.core.WorldNoise(seed, com.earthterrain.gen.core.GenSettings.DEFAULT);
            if (flat) { Rocks.Rock r = level.crag(wn, Integer.parseInt(p[0])); x0 = r.x() - n / 2; z0 = r.z() - n / 2; }
            RiverScan.Source source = new RiverScan.Source(seed, Path.of("build/slopeview-" + seed));
            if (a[0].equals("top") && on == 1) source.lost = List.of(top(source, Integer.parseInt(p[0]), Integer.parseInt(p[1])));
            ColumnSampler cs = new ColumnSampler(source);
            ColumnSampler.Column[] col = new ColumnSampler.Column[n * n];
            Ground shared = new Ground(cs.rm.noise());
            int[][] face = new int[n * n][];
            int lo = Integer.MAX_VALUE, hi = 0;
            for (int z = 0; z < n; z++) for (int x = 0; x < n; x++) {
                ColumnSampler.Column c = col[z * n + x] = new ColumnSampler.Column();
                if (flat) { c.surfaceY = 100; c.biome = level.biome; } else cs.sample(x0 + x, z0 + z, c);
                if (Boolean.getBoolean("dry")) c.waterTop = Integer.MIN_VALUE;
                if (caves && on == 1) c.fallTop = Integer.MIN_VALUE;
                shared.begin(x0 + x, z0 + z, c);
                face[z * n + x] = new int[60];
                for (int d = 0; d < 60; d++) face[z * n + x][d] = c.blown == 1 && d < 3 ? RUBBLE[(int) (4 * Simplex.hash01(5, x0 + x, z0 + z))] : shared.at(d);
                lo = Math.min(lo, c.surfaceY); hi = Math.max(hi, Math.max(c.surfaceY, Math.max(c.waterTop, c.fallTop)));
            }
            if (a[0].equals("rocks") && on == 1) hi = Math.max(hi, rocks(cs, col, face, n, x0, z0));
            if (a[0].equals("slide")) {
                if (on == 1) slide(seed, cs, col, face, n, x0, z0, Integer.parseInt(p[0]), Integer.parseInt(p[1]));
                for (ColumnSampler.Column c : col) { lo = Math.min(lo, c.surfaceY); hi = Math.max(hi, c.surfaceY); }
            }
            if (a[0].startsWith("mud")) {
                new MudView(cs, Integer.parseInt(p[0]), Integer.parseInt(p[1]), Long.getLong("flow", 5), 12).paint(cs, col, face, n, x0, z0, on == 0 ? 0 : a[0].equals("mudnow") ? 1 : 2);
                for (ColumnSampler.Column c : col) hi = Math.max(hi, c.surfaceY);
            }
            if (flat) {
                int[] ground = new int[n * n];
                java.util.Arrays.fill(ground, 100);
                for (int[] f : face) java.util.Arrays.fill(f, 0x80b050);
                for (int cz = z0 - 16 >> 4; cz <= z0 + n + 16 >> 4; cz++) for (int cx = x0 - 16 >> 4; cx <= x0 + n + 16 >> 4; cx++)
                    for (Rocks.Rock r : Rocks.inChunk(wn, cx, cz, level)) hi = Math.max(hi, paint(r, Rocks.Stone.STONE, on == 0, 100, ground, col, face, n, x0, z0));
            }
            double yawDeg = Double.parseDouble(p[2]);
            if (yawDeg <= -1000) { // from the side the square falls towards, a little off
                double ex = 0, ez = 0;
                for (int z = 0; z < n; z++) for (int x = 0; x < n; x++) { int h = col[z * n + x].groundY(); ex += h * (x - n / 2.0); ez += h * (z - n / 2.0); }
                yawDeg = Math.toDegrees(Math.atan2(ex, -ez)) + yawDeg + 1000;
            }
            double midY = col[n / 2 * n + n / 2].surfaceY;
            if (p.length > 5) midY = Double.parseDouble(p[5]);
            if (falls) {
                com.earthterrain.gen.core.Falls.Fall at = cs.fallNear(x0 + n / 2, z0 + n / 2);
                yawDeg += Math.toDegrees(Math.atan2(-at.ux(), at.uz()));
                midY = 62 + (at.top() + at.foot()) / 2;
            }
            double yaw = Math.toRadians(yawDeg), pitch = Math.toRadians(p.length > 4 ? Double.parseDouble(p[4]) : 22);
            double[] dir = {Math.sin(yaw) * Math.cos(pitch), -Math.sin(pitch), -Math.cos(yaw) * Math.cos(pitch)}; // yaw 0 looks north
            double[] right = {Math.cos(yaw), 0, Math.sin(yaw)}, up = {Math.sin(yaw) * Math.sin(pitch), Math.cos(pitch), -Math.cos(yaw) * Math.sin(pitch)};
            double[] sun = {0.5 * right[0] - 0.45 * dir[0], 0.75, 0.5 * right[2] - 0.45 * dir[2]};
            double px = n * 0.95 / vw, cy = midY, back = Math.max(150, n), far = Math.max(400, 2.5 * n); // squares of kilometres too
            for (int v = 0; v < vh; v++) for (int u = 0; u < vw; u++) {
                double a1 = (u - vw / 2.0) * px, b1 = (vh / 2.0 - v) * px;
                double ox = n / 2.0 + a1 * right[0] + b1 * up[0] - back * dir[0], oy = cy + b1 * up[1] - back * dir[1], oz = n / 2.0 + a1 * right[2] + b1 * up[2] - back * dir[2];
                int[] hit = cast(col, n, lo, hi, ox, oy, oz, dir, far);
                int rgb = 0x9cc4ee;
                if (hit != null) {
                    ColumnSampler.Column c = col[hit[2] * n + hit[0]];
                    boolean water = Math.max(c.waterTop, c.fallTop) >= hit[1] && hit[1] > c.surfaceY || c.caveWater(hit[1]);
                    int base = water ? c.fallTop >= hit[1] && hit[1] > c.waterTop && !c.caveWater(hit[1]) ? 0x7fa5e0 : 0x3355aa : face[hit[2] * n + hit[0]][Math.min(59, Math.max(0, c.surfaceY - hit[1]))];
                    double s = hit[3] == 1 ? 1 : hit[3] == 0 ? 0.82 : 0.72;
                    double fx = hit[0] + 0.5 + (hit[3] == 0 ? -0.51 * Math.signum(dir[0]) : 0), fy = hit[1] + 0.5 + (hit[3] == 1 ? 0.51 : 0), fz = hit[2] + 0.5 + (hit[3] == 2 ? -0.51 * Math.signum(dir[2]) : 0);
                    if (cast(col, n, lo, hi, fx, fy, fz, sun, 60) != null) s *= 0.55;
                    if ((hit[0] + hit[1] + hit[2] & 1) == 0) s *= 0.95;
                    rgb = StrataPeek.shade(base, s);
                }
                img.setRGB((i - 3) * (vw + 6) + u, on * (vh + 6) + v, rgb);
            }
        }
        ImageIO.write(img, "png", new File(a[2]));
    }

    private static final int[] RUBBLE = {0x6d6d66, 0x7f7a76, 0x85888a, 0x77675a};

    /** The shape of the volcano nearest to a place after it has lost its top; prints how much that takes away. */
    static com.earthterrain.gen.core.LostTop top(RiverScan.Source src, int x, int z) {
        var v = src.noise().volcanoes.in(x - 3000, z - 3000, x + 3000, z + 3000).stream().min(java.util.Comparator.comparingDouble(o -> Math.hypot(o.x() - x, o.z() - z))).orElseThrow();
        ColumnSampler cs = new ColumnSampler(src);
        ColumnSampler.Column c = new ColumnSampler.Column();
        long t0 = System.nanoTime();
        var t = com.earthterrain.gen.core.LostTop.of(v, 7, (px, pz) -> { cs.sample(px, pz, c); return Math.max(c.surfaceY, c.waterTop); });
        double ms = (System.nanoTime() - t0) / 1e6;
        long gone = 0, piled = 0;
        int far = (int) t.far(), before = 0, after = 0, reach = 0;
        java.util.Set<Long> chunks = new java.util.HashSet<>();
        for (int j = -far; j < far; j += 4) for (int i = -far; i < far; i += 4) {
            int bx = (int) v.x() + i, bz = (int) v.z() + j;
            cs.sample(bx, bz, c);
            int cap = t.cap(bx, bz), up = t.hummock(bx, bz), cut = c.surfaceY > cap ? c.surfaceY - cap : 0;
            if (Math.hypot(i, j) < 2 * v.crater()) { before = Math.max(before, c.surfaceY); after = Math.max(after, Math.min(c.surfaceY, cap)); }
            gone += 16L * cut;
            if (cut > 0) reach = Math.max(reach, (int) Math.hypot(i, j)); else piled += 16L * up;
            if (cut > 0 || up > 0) chunks.add((long) (bx >> 4) << 32 | (bz >> 4) & 0xFFFFFFFFL);
        }
        System.out.printf(java.util.Locale.ROOT, "TOP %s%n%s%nlooked at in %.0f ms; %,d blocks gone, %,d of rubble, %d chunks, up to %d blocks from the middle; highest point Y %d -> %d; %.1f minutes at 4000 a tick%n",
                v, t, ms, gone, piled, chunks.size(), reach, before, after, (gone + piled) / 4000 / 1200.0);
        return t;
    }

    /** Lets the slide nearest to a place come down over the columns of a square, by the plan the game uses too. */
    private static void slide(long seed, ColumnSampler cs, ColumnSampler.Column[] col, int[][] face, int n, int x0, int z0, int x, int z) {
        long t0 = System.nanoTime();
        var s = new com.earthterrain.slide.run.SlideWatch(cs.rm).nearest(x, z, 200, Double.NaN);
        long t1 = System.nanoTime();
        ColumnSampler.Column c = new ColumnSampler.Column();
        java.util.Map<Long, Integer> kept = new java.util.HashMap<>();
        java.util.Set<Long> wet = new java.util.HashSet<>();
        var land = new com.earthterrain.slide.core.MudRun.Land() {
            @Override public int height(int bx, int bz) {
                return kept.computeIfAbsent((long) (bx & ~1) << 32 | bz & ~1 & 0xffffffffL, k -> {
                    cs.sample(bx & ~1, bz & ~1, c);
                    if (c.waterTop > c.surfaceY) wet.add(k);
                    return c.surfaceY;
                });
            }

            @Override public boolean firm(int bx, int bz) {
                height(bx, bz);
                return wet.contains((long) (bx & ~1) << 32 | bz & ~1 & 0xffffffffL);
            }
        };
        var plan = com.earthterrain.slide.core.SlidePlan.of(s, land, 512, 2);
        if (plan.atEdge) plan = com.earthterrain.slide.core.SlidePlan.of(s, land, 1024, 2);
        long t2 = System.nanoTime(), film = 0;
        for (var f : plan.film) film += f.cells().length;
        int deep = 0, high = 0, area = 0;
        double far = 0;
        for (int k = 0; k < plan.end.length; k++) {
            deep = Math.min(deep, plan.end[k]);
            high = Math.max(high, plan.end[k]);
            if (plan.touched[k]) area++;
            if (plan.end[k] > 0) far = Math.max(far, Math.hypot(plan.x0 + k % plan.w * 2 - s.x(), plan.z0 + k / plan.w * 2 - s.z()));
        }
        System.out.printf("slide of %d cells at %.0f, %.0f (wet %.2f): %.0f blocks broke off, %.0f picked up, %.0f s, %.0f blocks far, scar %d deep, rubble up to %d, %d columns touched, square %d..%d, %d..%d; "
                        + "found in %.1f s, worked out in %.1f s, film %d pictures, %d cell changes%n", s.cells().size(), s.x(), s.z(), s.wet(), plan.broke, plan.picked, plan.seconds(), far, -deep, high, area * 4,
                plan.x0, plan.x0 + 2 * plan.w, plan.z0, plan.z0 + 2 * plan.h, (t1 - t0) / 1e9, (t2 - t1) / 1e9, plan.film.size(), film);
        for (int j = 0; j < plan.h * 2; j++) for (int i = 0; i < plan.w * 2; i++) {
            int bx = plan.x0 + i - x0, bz = plan.z0 + j - z0, k = j / 2 * plan.w + i / 2, up = plan.end[k];
            if (bx < 0 || bz < 0 || bx >= n || bz >= n || !plan.touched[k] && up == 0) continue;
            int[] f = face[bz * n + bx], was = f.clone();
            for (int d = 0; d < f.length; d++) f[d] = d < up || d == 0 && up >= 0 ? (bx * 7 + bz * 13 + d * 5) % 11 < 2 ? 0x77736c : 0x6e5136 : was[Math.max(0, Math.min(was.length - 1, d - up))];
            col[bz * n + bx].surfaceY += up;
        }
    }

    /** Puts the rocks of a square into its columns and colours; returns their highest top. */
    private static int rocks(ColumnSampler cs, ColumnSampler.Column[] col, int[][] face, int n, int x0, int z0) {
        int hi = 0;
        int[] ground = new int[n * n];
        for (int i = 0; i < n * n; i++) ground[i] = col[i].surfaceY;
        for (int cz = z0 >> 4; cz <= z0 + n - 1 >> 4; cz++) for (int cx = x0 >> 4; cx <= x0 + n - 1 >> 4; cx++) {
            RockGround rg = new RockGround(cs.rm, cx, cz);
            for (Rocks.Rock r : Rocks.inChunk(cs.rm.noise(), cx, cz, rg)) {
                Rocks.Stone main = rg.material(r);
                boolean damp = Rocks.damp(rg.biome(r.x(), r.z()));
                hi = Math.max(hi, paint(r, main, damp, rg.surfaceY(r.x(), r.z()), ground, col, face, n, x0, z0));
            }
        }
        return hi;
    }

    /** Level ground of one biome. */
    record Level(BiomeId biome) implements Rocks.Ground {
        @Override public BiomeId biome(int x, int z) { return biome; }
        @Override public double slope() { return 0; }
        @Override public double temp() { return 0.5; }
        @Override public int height(int x, int z) { return 100; }

        Rocks.Rock crag(com.earthterrain.gen.core.WorldNoise wn, int k) {
            for (int cz = 0; ; cz++) for (int cx = 0; cx < 60; cx++) for (Rocks.Rock r : Rocks.inChunk(wn, cx, cz, new Level(BiomeId.FOREST))) if (!r.boulder() && r.a() >= 3.6 && k-- == 0) return r;
        }
    }

    private static int paint(Rocks.Rock r, Rocks.Stone main, boolean damp, int gy, int[] ground, ColumnSampler.Column[] col, int[][] face, int n, int x0, int z0) {
        int m = r.skirtReach(), hi = 0;
        for (int z = Math.max(z0, r.z() - m); z <= Math.min(z0 + n - 1, r.z() + m); z++) for (int x = Math.max(x0, r.x() - m); x <= Math.min(x0 + n - 1, r.x() + m); x++) {
            int i = (z - z0) * n + x - x0, top = r.topY(x, z, gy, ground[i]);
            if (col[i].lip != 0 || col[i].waterTop > ground[i]) continue;
            if (top > col[i].surfaceY) {
                int[] f = face[i].clone();
                int d = top - col[i].surfaceY;
                for (int k = 0; k < 60; k++) face[i][k] = top - k >= ground[i] - Rocks.ROOT ? colour(r.at(main, damp, x, top - k, z)) : f[Math.max(0, k - d)];
                int level = 0;
                for (int k = 0; k < 4; k++) {
                    int px = x + (k == 0 ? 1 : k == 1 ? -1 : 0), pz = z + (k == 2 ? 1 : k == 3 ? -1 : 0);
                    if (px < x0 || pz < z0 || px >= x0 + n || pz >= z0 + n) continue;
                    int g = ground[(pz - z0) * n + px - x0];
                    if (Math.abs(Math.max(g, r.topY(px, pz, gy, g)) - top) <= 1) level++;
                }
                Rocks.Stone grown = r.cover(main, damp, x, z, level);
                if (grown != null) face[i][0] = colour(grown);
                col[i].surfaceY = top;
                hi = Math.max(hi, top);
            } else if (r.top(x, z) <= 0 && Math.abs(ground[i] - gy) <= 8 && col[i].surfaceY == ground[i]) {
                Rocks.Stone s = r.skirt(main, damp, x, z);
                if (s != null) face[i][0] = colour(s);
            }
        }
        return hi;
    }

    static int colour(Rocks.Stone s) {
        return switch (s) {
            case STONE -> 0x7d7d7d; case GRANITE -> 0x95674f; case DIORITE -> 0xc4c4c4; case ANDESITE -> 0x888a86; case CALCITE -> 0xdfe0dc;
            case SANDSTONE -> 0xd8cb9b; case RED_SANDSTONE -> 0xb5611d; case COBBLESTONE -> 0x6d6d6d; case MOSSY_COBBLESTONE -> 0x5f6f4c;
            case TUFF -> 0x6c6d66; case GRASS -> 0x80b050; case GRAVEL -> 0x837f7e; case COARSE_DIRT -> 0x77553b; case MOSS -> 0x596d2d;
        };
    }

    /** First block a ray meets: {x, y, z, axis of the face}, or null. */
    private static int[] cast(ColumnSampler.Column[] col, int n, int lo, int hi, double ox, double oy, double oz, double[] d, double far) {
        int x = (int) Math.floor(ox), y = (int) Math.floor(oy), z = (int) Math.floor(oz), axis = 1;
        int sx = d[0] > 0 ? 1 : -1, sy = d[1] > 0 ? 1 : -1, sz = d[2] > 0 ? 1 : -1;
        double ax = Math.abs(1 / d[0]), ay = Math.abs(1 / d[1]), az = Math.abs(1 / d[2]);
        double tx = (sx > 0 ? x + 1 - ox : ox - x) * ax, ty = (sy > 0 ? y + 1 - oy : oy - y) * ay, tz = (sz > 0 ? z + 1 - oz : oz - z) * az, t = 0;
        while (t < far) {
            if (x >= 0 && z >= 0 && x < n && z < n && y >= lo - 8 && y <= hi) {
                ColumnSampler.Column c = col[z * n + x];
                if (y <= Math.max(c.surfaceY, Math.max(c.waterTop, c.fallTop)) && (!c.gap(y) || c.caveWater(y))) return new int[]{x, y, z, axis};
            }
            if (tx < ty && tx < tz) { t = tx; tx += ax; x += sx; axis = 0; } else if (ty < tz) { t = ty; ty += ay; y += sy; axis = 1; } else { t = tz; tz += az; z += sz; axis = 2; }
        }
        return null;
    }

    static void find(long seed) {
        RiverScan.Source src = new RiverScan.Source(seed, Path.of("build/slopeview-" + seed));
        ColumnSampler cs = new ColumnSampler(src);
        RockField rf = new RockField(src.wn);
        ColumnSampler.Column c = new ColumnSampler.Column();
        String[] names = {"desert", "hard", "forest", "chalk coast", "hard coast"};
        List<List<int[]>> best = new ArrayList<>();
        for (String s : names) best.add(new ArrayList<>());
        for (int z0 = -12288; z0 < 12288; z0 += N) for (int x0 = -12288; x0 < 12288; x0 += N) {
            int[] n = new int[names.length];
            int sea = 0;
            for (int j = 16; j < N; j += 32) for (int i = 16; i < N; i += 32) {
                cs.sample(x0 + i, z0 + j, c);
                if (c.waterTop > c.surfaceY) { if (c.waterTop == ColumnSampler.SEA_TOP) sea++; continue; }
                if (c.slope < 0.5) continue;
                rf.column(x0 + i, z0 + j);
                int r = rf.rock(c.surfaceY);
                boolean hard = r == RockField.BASEMENT || r == RockField.VOLCANIC;
                if (c.biome == BiomeId.DESERT || c.biome == BiomeId.BADLANDS) n[0]++;
                if (hard && c.surfaceY > 300) n[1]++;
                if (FarColumn.treeCover(c.biome) >= 0.45) n[2]++;
                if (c.surfaceY < 130 && r == RockField.CHALK) n[3]++;
                if (c.surfaceY < 130 && hard) n[4]++;
            }
            for (int k = 0; k < names.length; k++) if (n[k] >= 6 && (k < 3 || sea >= 8)) best.get(k).add(new int[]{n[k], x0, z0});
        }
        for (int k = 0; k < names.length; k++) {
            best.get(k).sort((p, q) -> q[0] - p[0]);
            StringBuilder sb = new StringBuilder();
            for (int[] p : best.get(k).subList(0, Math.min(8, best.get(k).size()))) sb.append(String.format(" %d,%d(%d)", p[1], p[2], p[0]));
            System.out.printf("seed %d %s: %d squares%s%n", seed, names[k], best.get(k).size(), sb);
        }
    }

    static void draw(ColumnSampler cs, int x0, int z0, int rot, BufferedImage img, int left) {
        int m = N + 8;
        if (rot < 0) { // the side the square falls towards
            ColumnSampler.Column e = new ColumnSampler.Column();
            double ex = 0, ez = 0;
            for (int j = 8; j < N; j += 16) for (int i = 8; i < N; i += 16) {
                cs.sample(x0 + i, z0 + j, e);
                ex += e.surfaceY * (i - N / 2.0); ez += e.surfaceY * (j - N / 2.0);
            }
            rot = Math.abs(ez) > Math.abs(ex) ? (ez < 0 ? 0 : 2) : ex > 0 ? 1 : 3;
        }
        int[][] y = new int[m][m], rgb = new int[m][m];
        int[][][] face = new int[m][m][];
        double[][] slope = new double[m][m];
        Ground s = new Ground(cs.rm.noise());
        ColumnSampler.Column c = new ColumnSampler.Column();
        int lo = Integer.MAX_VALUE, hi = 0, ledge = 0, steep = 0, bare = 0, cols = 0, tread = 0;
        cs.smallRelief = true;
        for (int bv = 0; bv < m; bv += 8) for (int bu = 0; bu < m; bu += 8) {
            boolean ready = false;
            for (int v = bv; v < bv + 8; v++) for (int u = bu; u < bu + 8; u++) {
                // u to the right, v towards the viewer.
                int x = rot == 0 ? u : rot == 1 ? m - 1 - v : rot == 2 ? m - 1 - u : v, z = rot == 0 ? v : rot == 1 ? u : rot == 2 ? m - 1 - v : m - 1 - u;
                if (!ready) { int bx = x0 + Math.floorDiv(x, 8) * 8, bz = z0 + Math.floorDiv(z, 8) * 8; cs.prepareRivers(bx, bz, bx + 7, bz + 7); ready = true; }
                cs.sample(x0 + x, z0 + z, c);
                s.begin(x0 + x, z0 + z, c);
                boolean wet = c.waterTop > c.surfaceY;
                y[v][u] = wet ? c.waterTop : c.surfaceY;
                slope[v][u] = wet ? 0 : c.slope;
                lo = Math.min(lo, y[v][u]); hi = Math.max(hi, y[v][u]);
                face[v][u] = new int[40];
                for (int d = 0; d < 40; d++) face[v][u][d] = wet ? 0x3355aa : s.at(d);
                if (wet || c.slope < 0.5) continue;
                cols++;
                if (c.ledge) ledge++;
                if (c.faceSlope > 1) steep++;
                if (s.rocky) bare++;
            }
        }
        for (int v = 2; v < m - 2; v++) for (int u = 2; u < m - 2; u++)
            if (slope[v][u] >= 0.5 && Math.abs(y[v][u + 2] - y[v][u - 2]) + Math.abs(y[v + 2][u] - y[v - 2][u]) <= 1) tread++;
        double q = 100.0 / Math.max(1, cols);
        System.out.printf("%d,%d rot %d: Y %d-%d, %d slope columns, treads %.1f%%, ledge risers %.1f%%, faces over 1 %.1f%%, bare %.1f%%%n",
                x0, z0, rot, lo, hi, cols, tread * q, ledge * q, steep * q, bare * q);
        // Seen from in front and 30 degrees above: a column's top at 2 px per block across, 1 px deep, its face below it.
        double ky = Math.min(1.7, 480.0 / Math.max(1, hi - lo)), kz = 0.5;
        for (int v = 1; v < m - 1; v++) for (int u = 1; u < N; u++) {
            double base = 615 - (m - v) * kz + 0;
            int top = (int) (base - (y[v][u] - lo) * ky), drop = Math.max(1, y[v][u] - y[v + 1][u]);
            double light = 0.95 + 0.12 * Math.max(-2, Math.min(2, y[v][u - 1] - y[v][u + 1]));
            for (int px = top; px < 620; px++) {
                int d = (int) ((px - top) / ky);
                if (px < 0 || d > 39) continue;
                int col = face[v][u][d];
                double f = d < drop && y[v][u] > y[v + 1][u] ? 0.72 * light : light;
                int w = StrataPeek.shade(col, f);
                img.setRGB(left + 2 * u, px, w); img.setRGB(left + 2 * u + 1, px, w);
            }
        }
    }

    /** The parts of {@link Surface} that show on slopes, as colours. */
    static final class Ground {
        final com.earthterrain.gen.core.WorldNoise wn;
        final RockField rf;
        ColumnSampler.Column c;
        boolean rocky, dry, snow;
        int cover, x, z;

        Ground(com.earthterrain.gen.core.WorldNoise wn) { this.wn = wn; rf = new RockField(wn); }

        void begin(int x, int z, ColumnSampler.Column c) {
            this.c = c; this.x = x; this.z = z;
            rf.column(x, z);
            dry = c.rain + 0.03 * wn.surface.noise(x / 60.0 - 20, z / 60.0 + 70) < 0.22;
            double h = Simplex.hash01(wn.seed ^ 0x5EED, x, z);
            rocky = h < Grid.smoothstep(1.0, 1.7, c.faceSlope) * (c.biome.isAlpine() ? 0.9 : 1.0) || c.ledge;
            cover = 0;
            try { // rules a branch may have
                var m = Class.forName("com.earthterrain.gen.chunk.SlopeCover").getDeclaredMethod("bare", ColumnSampler.Column.class, double.class);
                rocky = (boolean) m.invoke(null, c, h);
                cover = (int) RockField.class.getMethod("sandCover", boolean.class, double.class)
                        .invoke(null, c.biome == BiomeId.DESERT || c.biome == BiomeId.BADLANDS, Math.max(c.slope, c.faceSlope));
            } catch (ReflectiveOperationException e) { /* not on this branch */ }
            rocky |= c.biome == BiomeId.STONY_PEAKS || c.biome == BiomeId.STONY_SHORE;
            if (c.lip == 1) rocky = true;
            snow = c.lip != 1 && com.earthterrain.gen.core.Biomes.snowy(c.biome) && c.temp < 0.2 && c.height > 120
                    && c.slope < 0.75 + 0.6 * (0.5 + 0.5 * wn.surface.noise(x / 90.0 + 50, z / 90.0));
            if (snow && c.temp < 0.1) rocky = rocky && c.slope > 1.35;
            if (c.surfaceY < ColumnSampler.SEA_TOP + 40 && c.faceSlope > 0.9 && rf.rock(c.surfaceY) == RockField.CHALK) rocky = true;
        }

        int at(int d) {
            int y = c.surfaceY - d;
            if (c.rubble && d < 2) return colour(FallRocks.stone(wn.seed, x, y, z, com.earthterrain.gen.core.Rocks.damp(c.biome)));
            if (c.lip == 2 && d == 0) return 0x80b050;
            if (snow && d < 2) return 0xf8fcff;
            if (!rocky && d < (c.thinSoil ? 1 : 4)) return c.biome == BiomeId.DESERT ? 0xf0e4b0 : c.biome == BiomeId.BADLANDS ? 0xc87838 : d > 0 ? 0x86603c
                    : FarColumn.treeCover(c.biome) >= 0.45 ? 0x3c7a30 : 0x80b050;
            if (c.lip == 2 && d < 4) return 0x86603c;
            int r = rf.rock(y), l = rf.layer(y);
            if (r == RockField.SANDSTONE) return dry && l != Strata.STONE && d >= cover ? 0xe0c878 : 0x84847e;
            return r == RockField.CHALK ? 0xececE4 : r == RockField.BASEMENT ? 0xa87868 : r == RockField.VOLCANIC ? 0x54545c
                    : new int[]{0x7d7d7d, 0xa4a4a8, 0x55584f, 0xc8c8c0}[Math.floorMod(l, 4)];
        }
    }
}
