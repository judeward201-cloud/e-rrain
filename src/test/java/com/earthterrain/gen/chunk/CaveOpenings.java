package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.Simplex;
import com.earthterrain.gen.underground.CaveEntrances;
import com.earthterrain.gen.underground.CaveRiver;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.ProtoChunk;

/**
 * Cave openings and the water rule in real blocks, without the game (G1.6.1.7): makes chunks before and after digging ({@link HeadlessChunks}) and
 * finds where what was dug meets the open sky, by what dug it, how large the cave behind is, and whether anything dug comes too close to a
 * river, lake or the sea. gradlew runBiomeAudit -PauditMain=com.earthterrain.gen.chunk.CaveOpenings --args="..." with<br>
 * "scan seed squares": that many squares of 256 blocks spread over 16 x 16 km;<br>
 * "area seed x0 z0 x1 z1": every square that touches the rectangle;<br>
 * "at seed x z": the entrance nearest to a place, how much of it was dug, and a cut through it.
 */
public final class CaveOpenings {
    static final int MOUTH = 0, SINKHOLE = 1, RIVER = 2, CARVER = 3;
    static final String[] KIND = {"mouth", "sinkhole", "river sinkhole", "carver opening"};
    /** Chunks of a square, and of the margin round it. */
    private static final int N = 16, M = 1, W = 16 * (N + 2 * M);
    /** Blocks looked at below the lowest ground, and most blocks followed into a cave. */
    private static final int DEEP = 110, MOST = 60000;
    /** Columns from which an opening counts. */
    static final int LEAST = 3;

    /** An opening: columns where it meets the sky, its middle, blocks of open cave behind it (up to {@link #MOST}) and how far down that goes. */
    record Opening(int kind, int columns, int x, int y, int z, int volume, int down) {}

    /** {@code leaks}: dug blocks touching surface water; {@code close}: columns of surface water with less than 8 blocks to what is dug within 7 blocks beside it. */
    record Result(List<Opening> openings, int leaks, int close, int fewest, String worst) {}

    private static final byte SOLID = 1, WATER = 2, DUG = 4;

    /** Blocks of a square with its margin: SOLID and WATER as filled, DUG where something was taken out since. */
    static final class Blocks {
        int x0, z0, lo, h;
        byte[] at;
        int[] top = new int[W * W]; // highest block that is not air, after digging

        int i(int x, int y, int z) { return (y * W + z) * W + x; }
        boolean open(int x, int y, int z) { byte b = at[i(x, y, z)]; return b == 0 || (b & DUG) != 0; }
    }

    /** Chunks from (cx, cz) with their margin. */
    static Blocks make(HeadlessChunks hc, int cx, int cz) {
        int n = N + 2 * M;
        ProtoChunk[] c = new ProtoChunk[n * n];
        int[][] low = new int[n * n][];
        byte[][] was = new byte[n * n][];
        // As filled first: tops and bottoms differ per chunk, so each keeps its own range until all are known.
        IntStream.range(0, n * n).parallel().forEach(i -> {
            ProtoChunk p = c[i] = hc.fill(cx - M + i % n, cz - M + i / n);
            var floor = p.getOrCreateHeightmapUnprimed(net.minecraft.world.level.levelgen.Heightmap.Types.OCEAN_FLOOR_WG);
            var sky = p.getOrCreateHeightmapUnprimed(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE_WG);
            int a = Integer.MAX_VALUE, b = Integer.MIN_VALUE;
            for (int q = 0; q < 256; q++) { a = Math.min(a, floor.getFirstAvailable(q & 15, q >> 4)); b = Math.max(b, sky.getFirstAvailable(q & 15, q >> 4)); }
            low[i] = new int[] {Math.max(p.getMinBuildHeight(), a - DEEP), b + 1};
        });
        Blocks o = new Blocks();
        o.x0 = 16 * (cx - M); o.z0 = 16 * (cz - M); o.lo = Integer.MAX_VALUE;
        int hi = Integer.MIN_VALUE;
        for (int[] l : low) { o.lo = Math.min(o.lo, l[0]); hi = Math.max(hi, l[1]); }
        o.h = hi - o.lo + 1;
        o.at = new byte[W * W * o.h];
        IntStream.range(0, n * n).parallel().forEach(i -> {
            read(c[i], o, 16 * (i % n), 16 * (i / n), false);
            hc.carve(c[i]);
            read(c[i], o, 16 * (i % n), 16 * (i / n), true);
            c[i] = null;
        });
        return o;
    }

    private static void read(ProtoChunk c, Blocks o, int bx, int bz, boolean after) {
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            int top = -1;
            for (int y = o.h - 1; y >= 0; y--) {
                int wy = y + o.lo;
                LevelChunkSection s = c.getSection(c.getSectionIndex(wy));
                if (s.hasOnlyAir()) continue;
                BlockState b = s.getBlockState(x, wy & 15, z);
                int i = o.i(bx + x, y, bz + z);
                if (!after) o.at[i] = b.isAir() ? 0 : b.getFluidState().isEmpty() ? SOLID : WATER;
                else if (o.at[i] == SOLID && (b.isAir() || !b.getFluidState().isEmpty())) o.at[i] |= DUG;
                if (top < 0 && !b.isAir()) top = y;
            }
            if (after) o.top[(bz + z) * W + bx + x] = top;
        }
    }

    private static final int[] SX = {1, -1, 0, 0}, SZ = {0, 0, 1, -1};

    static Result look(HeadlessChunks hc, Blocks o) {
        // Dug blocks that see the sky, themselves or through the block beside them, per column the highest.
        int[] mouth = new int[W * W], dug = new int[W * W];
        for (int k = 0; k < W * W; k++) {
            int x = k % W, z = k / W;
            mouth[k] = dug[k] = -1;
            for (int y = o.h - 1; y >= 0; y--) {
                if ((o.at[o.i(x, y, z)] & DUG) == 0) continue;
                if (dug[k] < 0) dug[k] = y;
                boolean sky = y > o.top[k];
                for (int d = 0; d < 4 && !sky; d++) {
                    int a = x + SX[d], b = z + SZ[d];
                    sky = a >= 0 && b >= 0 && a < W && b < W && y > o.top[b * W + a];
                }
                if (sky) { mouth[k] = y; break; }
            }
        }
        List<Opening> out = new ArrayList<>();
        boolean[] seen = new boolean[W * W];
        int[] queue = new int[W * W];
        for (int k = 0; k < W * W; k++) {
            if (mouth[k] < 0 || seen[k]) continue;
            int n = 0;
            queue[n++] = k; seen[k] = true;
            long sx = 0, sz = 0;
            for (int q = 0; q < n; q++) {
                int x = queue[q] % W, z = queue[q] / W;
                sx += x; sz += z;
                for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
                    int a = x + dx, b = z + dz;
                    if (a < 0 || b < 0 || a >= W || b >= W || seen[b * W + a] || mouth[b * W + a] < 0) continue;
                    seen[b * W + a] = true;
                    queue[n++] = b * W + a;
                }
            }
            int mx = (int) (sx / n), mz = (int) (sz / n);
            if (n < LEAST || mx < 16 * M || mz < 16 * M || mx >= W - 16 * M || mz >= W - 16 * M) continue;
            // The block of it nearest to its middle, and what dug it.
            int best = queue[0], kinds[] = new int[4];
            for (int q = 0; q < n; q++) {
                int c = queue[q];
                if (Math.hypot(c % W - mx, c / W - mz) < Math.hypot(best % W - mx, best / W - mz)) best = c;
                kinds[kind(hc, o.x0 + c % W, o.lo + mouth[c], o.z0 + c / W)]++;
            }
            int kind = 0;
            for (int j = 1; j < 4; j++) if (kinds[j] > kinds[kind]) kind = j;
            int[] v = behind(o, queue, n, mouth);
            out.add(new Opening(kind, n, o.x0 + best % W, o.lo + mouth[best], o.z0 + best / W, v[0], v[1]));
        }
        int leaks = 0, close = 0, fewest = Integer.MAX_VALUE;
        String worst = "";
        for (int z = 16 * M; z < W - 16 * M; z++) for (int x = 16 * M; x < W - 16 * M; x++) {
            int bed = -1;
            for (int y = o.h - 2; y > 0; y--) {
                if (o.at[o.i(x, y, z)] != WATER) continue;
                if (bed < 0 || o.at[o.i(x, y - 1, z)] != WATER) bed = y - 1;
                for (int d = 0; d < 5; d++) {
                    int j = d == 4 ? o.i(x, y - 1, z) : o.i(x + SX[d], y, z + SZ[d]);
                    if ((o.at[j] & DUG) != 0) leaks++;
                }
            }
            if (bed < 0) continue;
            int left = Integer.MAX_VALUE;
            for (int dz = -7; dz <= 7; dz++) for (int dx = -7; dx <= 7; dx++) {
                int g = dug[(z + dz) * W + x + dx];
                if (g >= 0) left = Math.min(left, bed - g);
            }
            if (left < 8) close++;
            if (left < fewest) { fewest = left; worst = (o.x0 + x) + " " + (o.lo + bed) + " " + (o.z0 + z); }
        }
        return new Result(out, leaks, close, fewest, worst);
    }

    private static int kind(HeadlessChunks hc, int x, int y, int z) {
        for (CaveEntrances.Entrance e : hc.generator().caveEntrances().near(x & -16, z & -16)) if (CaveEntrances.inside(e, x, y, z)) return e.kind() == 1 ? MOUTH : SINKHOLE;
        CaveRiver r = hc.generator().caveRivers().near(x & -16, z & -16);
        return r != null && Math.abs(x - r.headX) <= 10 && Math.abs(z - r.headZ) <= 10 ? RIVER : CARVER;
    }

    /** Dug blocks that hang together with an opening, and how far below it the lowest lies. */
    private static int[] behind(Blocks o, int[] columns, int n, int[] mouth) {
        java.util.BitSet seen = new java.util.BitSet();
        java.util.ArrayDeque<Integer> q = new java.util.ArrayDeque<>();
        int from = 0, low = Integer.MAX_VALUE, count = 0;
        for (int k = 0; k < n; k++) {
            int c = columns[k], i = o.i(c % W, mouth[c], c / W);
            seen.set(i); q.add(i);
            from = Math.max(from, mouth[c]);
        }
        while (!q.isEmpty() && count < MOST) {
            int i = q.poll(), x = i % W, z = i / W % W, y = i / (W * W);
            count++;
            low = Math.min(low, y);
            for (int d = 0; d < 6; d++) {
                int a = x + (d < 4 ? SX[d] : 0), b = z + (d < 4 ? SZ[d] : 0), e = y + (d == 4 ? 1 : d == 5 ? -1 : 0);
                if (a < 0 || b < 0 || e < 0 || a >= W || b >= W || e >= o.h) continue;
                int j = o.i(a, e, b);
                if ((o.at[j] & DUG) != 0 && !seen.get(j)) { seen.set(j); q.add(j); }
            }
        }
        return new int[] {count, from - low};
    }

    public static void main(String[] a) {
        long seed = Long.parseLong(a[1]);
        HeadlessChunks hc = new HeadlessChunks(seed, Path.of("build/slopeview-" + seed));
        if (a[0].equals("at")) { at(hc, Integer.parseInt(a[2]), Integer.parseInt(a[3])); return; }
        List<int[]> squares = new ArrayList<>();
        if (a[0].equals("scan")) {
            for (int k = 0; squares.size() < Integer.parseInt(a[2]); k++) squares.add(new int[] {(int) (Simplex.hash01(seed, k, 11) * 1024 - 512), (int) (Simplex.hash01(seed, k, 12) * 1024 - 512)});
        } else {
            int s = 16 * N;
            for (int z = Math.floorDiv(Integer.parseInt(a[3]), s); z <= Math.floorDiv(Integer.parseInt(a[5]), s); z++)
                for (int x = Math.floorDiv(Integer.parseInt(a[2]), s); x <= Math.floorDiv(Integer.parseInt(a[4]), s); x++) squares.add(new int[] {x * N, z * N});
        }
        report(hc, squares);
    }

    static List<Result> report(HeadlessChunks hc, List<int[]> squares) {
        List<Result> all = new ArrayList<>();
        List<Opening> found = new ArrayList<>();
        int leaks = 0, close = 0, fewest = Integer.MAX_VALUE;
        String worst = "";
        for (int[] s : squares) {
            Result r = look(hc, make(hc, s[0], s[1]));
            all.add(r);
            found.addAll(r.openings);
            leaks += r.leaks; close += r.close;
            if (r.fewest < fewest) { fewest = r.fewest; worst = r.worst; }
        }
        double km2 = squares.size() * 0.065536;
        System.out.printf("seed %d, %.1f km2: %.0f openings per km2; water rule: %d dug blocks touch surface water, %d water columns with less than 8 blocks to a cave; fewest %d at %s%n",
                hc.seed, km2, found.size() / km2, leaks, close, fewest, worst);
        for (int k = 0; k < 4; k++) {
            int kind = k;
            List<Opening> l = new ArrayList<>(found.stream().filter(o -> o.kind == kind).toList());
            l.sort((p, q) -> q.columns - p.columns);
            System.out.printf("  %-15s %4d (%.1f per km2), blind (under 60 blocks behind) %d, 20+ down %d; largest %s%n", KIND[k], l.size(), l.size() / km2,
                    l.stream().filter(o -> o.volume < 60).count(), l.stream().filter(o -> o.down >= 20).count(),
                    l.stream().limit(4).map(o -> o.x + " " + o.y + " " + o.z + " (" + o.columns + " columns, " + o.volume + " blocks, " + o.down + " down)").toList());
        }
        return all;
    }

    /** The place asked for: its ground and the water within 24 blocks, which keeps entrances away. */
    private static void ground(int x, int z) {
        ColumnSampler cs = new ColumnSampler(com.earthterrain.gen.region.RegionManager.get(com.earthterrain.gen.core.GenSettings.DEFAULT));
        ColumnSampler.Column c = new ColumnSampler.Column();
        String wet = "none";
        double near = 1e9;
        for (int dz = -24; dz <= 24; dz++) for (int dx = -24; dx <= 24; dx++) {
            cs.sample(x + dx, z + dz, c);
            if (c.waterTop > c.surfaceY && Math.hypot(dx, dz) < near) { near = Math.hypot(dx, dz); wet = (x + dx) + " " + c.waterTop + " " + (z + dz); }
        }
        cs.sample(x, z, c);
        System.out.println("ground at " + x + " " + z + ": " + c.surfaceY + ", " + c.biome + ", slope " + (float) c.slope + ", nearest water within 24: " + wet);
    }

    /** One entrance: how much of its tubes was dug, the openings round it, and a cut through its middle towards its end. */
    private static void at(HeadlessChunks hc, int x, int z) {
        CaveEntrances.Entrance e = hc.generator().caveEntrances().nearest(x, z, 24);
        System.out.println("nearest: " + e);
        ground(x, z);
        Blocks o = make(hc, (e.x() >> 4) - N / 2, (e.z() >> 4) - N / 2);
        int in = 0, dug = 0, rock = 0;
        for (int k = 0; k < o.at.length; k++) {
            int bx = o.x0 + k % W, bz = o.z0 + k / W % W, by = o.lo + k / (W * W);
            if (Math.abs(bx - e.x()) > 96 || Math.abs(bz - e.z()) > 96 || !CaveEntrances.inside(e, bx, by, bz)) continue;
            in++;
            if ((o.at[k] & DUG) != 0) dug++; else if (o.at[k] == SOLID) rock++;
        }
        System.out.printf("tubes hold %d blocks: %d dug, %d left as rock, the rest was air before%n", in, dug, rock);
        for (Opening p : look(hc, o).openings) if (Math.hypot(p.x - e.x(), p.z - e.z()) < 48) System.out.println("  " + KIND[p.kind] + " " + p);
        var t = e.tubes().get(0);
        double dx = t.bx() - t.ax(), dz = t.bz() - t.az(), l = Math.hypot(dx, dz);
        if (l < 0.5) { dx = 1; dz = 0; l = 1; }
        System.out.println("cut from 16 before to 47 behind, # rock, . air, o dug, ~ water:");
        for (int y = e.y() + 12; y >= e.y() - 40; y--) {
            StringBuilder s = new StringBuilder(String.format("%5d ", y));
            for (int d = -16; d < 48; d++) {
                int bx = (int) Math.round(e.x() + dx / l * d) - o.x0, bz = (int) Math.round(e.z() + dz / l * d) - o.z0, by = y - o.lo;
                byte b = by < 0 ? SOLID : by >= o.h ? 0 : o.at[o.i(bx, by, bz)];
                s.append((b & DUG) != 0 ? 'o' : b == SOLID ? '#' : b == WATER ? '~' : '.');
            }
            System.out.println(s);
        }
    }
}
