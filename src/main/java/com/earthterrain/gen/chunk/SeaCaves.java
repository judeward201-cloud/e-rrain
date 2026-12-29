package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.Grid;
import com.earthterrain.gen.core.RegionSource;
import com.earthterrain.gen.core.Simplex;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Sea caves (G1.7.2.1.2): where {@link WaveWear} is deep enough at the foot of a hard sea cliff, the waves have cut in along
 * the weak line in the rock, as many blocks behind the cliff face as the wear is deep. Sea water stands on the floor and
 * solid rock is the roof, so the height map (and with it far terrain, trees and structures) keeps the cliff's top.
 *
 * <p>In front of the cave the low foot of the cliff is taken away down to the sea floor, else a slope of a few blocks would
 * close the mouth: those columns become sea in the height map. Everything else of a cave is a gap under a roof
 * ({@link ColumnSampler.Column#seaCave}). All floors lie under the sea's level and every column of a cave hangs together with the
 * sea, so its water neither flows nor drains.
 *
 * <p>Each cell of a world grid has at most one cave, worked out once from the seed and the position alone, on the ground with
 * coves but without overhangs; lips that touch a cave are left out ({@link Overhangs}). Where the wear goes through a headland
 * the cell has an arch or a stack instead ({@link SeaArches}), kept and cut the same way, and caves keep away.
 */
final class SeaCaves {
    /** Tools and tests switch it off to compare. */
    static volatile boolean ENABLED = true;

    static final int CELL = 32;
    private static final int TILE = 16, AROUND = 2;
    /** Longest cave behind the cliff's face, longest foot of a cliff taken away before it, and furthest block from the spot. */
    static final int LONGEST = 34, FOOT = 12, REACH = 58;
    /** Air over the sea in the lowest cave, and rock left between a cave's end and open air. */
    private static final int LOWEST = 3, BEHIND = 4;
    /** Distance from rivers and lakes, and of a cave from an arch or stack; rock left between those. */
    private static final double RIVER = 40, KEPT = 28;
    private static final int WALL = 3, PIER = 5;
    /** Value of {@link Cave#roof} where there is none (sky), and where the cave has no column. */
    static final int OPEN = Integer.MAX_VALUE, NONE = Integer.MIN_VALUE;

    /**
     * A cave, arch or stack ({@link WaveWear#CAVE} ...): the worn spot, its wear, and per column of a square from (x0, z0) with side {@code n} the lowest block of the roof
     * ({@link #OPEN}, {@link #NONE}) and the top of the floor. A stack is all {@link #OPEN}: {@code floor} is its ground, dry or under the sea.
     */
    record Cave(int kind, int x, int z, double wear, int length, int x0, int z0, int n, int[] roof, int[] floor) {
        int at(int px, int pz) {
            int i = px - x0, j = pz - z0;
            return i < 0 || j < 0 || i >= n || j >= n ? -1 : j * n + i;
        }

        boolean has(int px, int pz) {
            int k = at(px, pz);
            return k >= 0 && roof[k] != NONE;
        }
    }

    private static final Cave NO = new Cave(WaveWear.NONE, 0, 0, 0, 0, 0, 0, 0, null, null);
    private static final Cave[] EMPTY = {};
    private static final Map<RegionSource, Map<Long, Cave>> FOUND = Collections.synchronizedMap(new WeakHashMap<>());

    final RegionSource rm;
    private final Map<Long, Cave> found;
    private final Map<Long, Cave[]> tiles = new HashMap<>();
    private long lastKey;
    private Cave[] lastTile;
    /** Made when a cell is new: most samplers never need them. */
    private ColumnSampler ground;
    private WaveWear wear;
    private final ColumnSampler.Column c = new ColumnSampler.Column();

    SeaCaves(RegionSource rm) {
        this.rm = rm;
        old = new OldCoast(rm);
        found = FOUND.computeIfAbsent(rm, k -> new ConcurrentHashMap<>());
    }

    /** What is left of the old coast stands over all this; everything here keeps away from it. */
    final OldCoast old;

    /** Cuts the caves out of a dry column of the plain ground; false when none is here. */
    boolean apply(int x, int z, ColumnSampler.Column out) {
        for (Cave v : near(Math.floorDiv(x, TILE), Math.floorDiv(z, TILE))) {
            int k = v.at(x, z);
            if (k < 0 || v.roof[k] == NONE) continue;
            if (v.roof[k] == OPEN) {
                int was = out.surfaceY;
                out.surfaceY = v.floor[k];
                out.height = out.surfaceY - 63;
                out.nearSea = false;
                out.stack = v.kind == WaveWear.STACK;
                if (out.surfaceY < ColumnSampler.SEA_TOP) { out.waterTop = ColumnSampler.SEA_TOP; out.toSea(); }
                else if (v.floor[k] < was) { out.ledge = true; out.faceSlope = Math.max(out.faceSlope, 2.5); } // worn: bare rock
            } else {
                out.seaCave = true;
                out.arch = v.kind == WaveWear.ARCH;
                out.roofLo = v.roof[k];
                out.floorY = v.floor[k];
            }
            return true;
        }
        return false;
    }

    /** Ground a cave, arch or stack leaves under the open sea in this column; MIN_VALUE where it leaves dry ground, a roof or nothing. */
    int seaFloor(int x, int z) {
        for (Cave v : near(Math.floorDiv(x, TILE), Math.floorDiv(z, TILE))) {
            int k = v.at(x, z);
            if (k >= 0 && v.roof[k] != NONE) return v.roof[k] == OPEN && v.floor[k] < ColumnSampler.SEA_TOP ? v.floor[k] : Integer.MIN_VALUE;
        }
        return Integer.MIN_VALUE;
    }

    /** Whether this or the old coast may have columns in a tile. */
    boolean any(int tx, int tz) { return near(tx, tz).length > 0 || old.near(tx, tz).length > 0; }

    /** Whether a cave, or what is left of the old coast, has this column. */
    boolean has(int x, int z) {
        for (Cave v : near(Math.floorDiv(x, TILE), Math.floorDiv(z, TILE))) if (v.has(x, z)) return true;
        return old.has(x, z);
    }

    /** Caves that may have columns in a tile of 16 blocks. */
    Cave[] near(int tx, int tz) {
        long key = key(tx, tz);
        if (lastTile != null && key == lastKey) return lastTile;
        Cave[] t = tiles.get(key);
        if (t == null) {
            if (tiles.size() >= 1024) tiles.clear();
            List<Cave> l = null;
            int i0 = Math.floorDiv(tx * TILE, CELL), j0 = Math.floorDiv(tz * TILE, CELL);
            for (int j = j0 - AROUND; j <= j0 + AROUND; j++) for (int i = i0 - AROUND; i <= i0 + AROUND; i++) {
                Cave v = cave(i, j);
                if (v == null || v.x0 > tx * TILE + TILE - 1 || v.z0 > tz * TILE + TILE - 1 || v.x0 + v.n <= tx * TILE || v.z0 + v.n <= tz * TILE) continue;
                if (l == null) l = new ArrayList<>();
                l.add(v);
            }
            tiles.put(key, t = l == null ? EMPTY : l.toArray(EMPTY));
        }
        lastKey = key;
        return lastTile = t;
    }

    /** The cave whose spot lies in a cell, or null: none, or it would meet a more worn one or a place kept for an arch. */
    Cave cave(int i, int j) {
        Cave v = spot(i, j);
        if (v == NO) return null;
        for (int b = -3; b <= 3; b++) for (int a = -3; a <= 3; a++) {
            if (a == 0 && b == 0) continue;
            Cave o = spot(i + a, j + b);
            if (o == NO) continue;
            if (v.kind == WaveWear.CAVE && o.kind != WaveWear.CAVE && Math.hypot(o.x - v.x, o.z - v.z) < KEPT) return null;
            if (before(o, v) && meet(v, o, v.kind == WaveWear.CAVE && o.kind == WaveWear.CAVE ? WALL : PIER)) return null;
        }
        return v;
    }

    /** Which of two that meet is cut: arches, the rarest, before stacks before caves, then the more worn. */
    private static boolean before(Cave a, Cave b) {
        int p = a.kind == WaveWear.ARCH ? 2 : a.kind == WaveWear.STACK ? 1 : 0, q = b.kind == WaveWear.ARCH ? 2 : b.kind == WaveWear.STACK ? 1 : 0;
        if (p != q) return p > q;
        return a.wear != b.wear ? a.wear > b.wear : a.x != b.x ? a.x > b.x : a.z > b.z;
    }

    /** Whether two come closer than {@code r} blocks of rock. */
    private static boolean meet(Cave a, Cave b, int r) {
        if (a.x0 - r >= b.x0 + b.n || b.x0 - r >= a.x0 + a.n || a.z0 - r >= b.z0 + b.n || b.z0 - r >= a.z0 + a.n) return false;
        for (int k = 0; k < a.roof.length; k++) {
            if (a.roof[k] == NONE) continue;
            for (int dz = -r; dz <= r; dz++) for (int dx = -r; dx <= r; dx++) if (b.has(a.x0 + k % a.n + dx, a.z0 + k / a.n + dz)) return true;
        }
        return false;
    }

    private Cave spot(int i, int j) {
        long key = key(i, j);
        Cave v = found.get(key);
        if (v == null) {
            if (found.size() > 100_000) found.clear();
            found.put(key, v = find(i * CELL, j * CELL));
        }
        return v;
    }

    private Cave find(int x0, int z0) {
        if (ground == null) ground = new ColumnSampler(rm);
        // The map first, as for coves: most cells are inland, out at sea or sheltered.
        double g = ground.bareGround(x0 + CELL / 2, z0 + CELL / 2);
        if (g < -45 || g > 90 || ground.exposure(x0 + CELL / 2, z0 + CELL / 2) < WaveWear.SHELTERED) return NO;
        if (wear == null) wear = new WaveWear(ground);
        for (WaveWear.Wear t : wear.through(x0, z0, CELL)) {
            if (waterNear(t)) continue;
            Cave v = t.kind == WaveWear.ARCH ? arches.arch(t) : null;
            if (v == null) v = arches.stack(t); // no roof holds here
            // Its columns must be found from their own tiles.
            if (v != null && v.x0 >= x0 - MARGIN && v.z0 >= z0 - MARGIN && v.x0 + v.n <= x0 + CELL + MARGIN && v.z0 + v.n <= z0 + CELL + MARGIN && !old.touches(v.x0, v.z0, v.n, v.roof, PIER)) return v;
        }
        WaveWear.Wear w = wear.deepest(x0, z0, CELL, WaveWear.LEAST, true);
        if (w == null || (w = wear.at(w.x, w.z)) == null) return NO;
        if (w.kind != WaveWear.CAVE || waterNear(w)) return NO;
        Cave v = shape(w);
        return v != NO && old.touches(v.x0, v.z0, v.n, v.roof, WALL) ? NO : v;
    }

    private boolean waterNear(WaveWear.Wear w) {
        for (int q = -1; q < 8; q++) {
            double r = q < 0 ? 0 : 30, a = q * Math.PI / 4;
            if (wear.waterNear((int) (w.x + r * Math.cos(a)), (int) (w.z + r * Math.sin(a)), RIVER)) return true;
        }
        return false;
    }

    /** Furthest an arch or stack reaches out of its cell, so that {@link #near} finds it. */
    private static final int MARGIN = 48;
    private final SeaArches arches = new SeaArches(this);

    /** Blocks between the points of a cave's middle line, turns it may take at each, and the most it may turn from straight inland. */
    private static final int STEP = 2, OUT = 10;
    private static final double BEND = Math.toRadians(12), MOST = Math.toRadians(50);

    private Cave shape(WaveWear.Wear w) {
        int most = (OUT + FOOT + LONGEST + BEHIND) / STEP + 1;
        double[] px = new double[most], pz = new double[most];
        double in = Math.atan2(-w.seaZ, -w.seaX), way = in;
        // Out to the sea straight, inland from the spot along the weakest rock.
        for (int k = 0; k < most; k++) {
            int s = k * STEP - OUT;
            if (s <= 0) { px[k] = w.x + s * Math.cos(in); pz[k] = w.z + s * Math.sin(in); continue; }
            double best = -1, to = way;
            for (int q = 0; q < 5; q++) {
                double a = way + (q % 2 == 0 ? 1 : -1) * ((q + 1) / 2) * BEND, v = 0;
                if (Math.abs(a - in) > MOST) continue;
                for (int d = 2; d <= 6; d += 2) v += wear.weak((int) Math.round(px[k - 1] + d * Math.cos(a)), (int) Math.round(pz[k - 1] + d * Math.sin(a)));
                if (v > best + 0.05) { best = v; to = a; }
            }
            way = to;
            px[k] = px[k - 1] + STEP * Math.cos(way);
            pz[k] = pz[k - 1] + STEP * Math.sin(way);
        }
        double size = Grid.smoothstep(WaveWear.LEAST, 18, w.depth), half = 2.6 + 2.4 * size;
        int high = LOWEST + 2 + (int) Math.round((WaveWear.OPENING - LOWEST - 2) * size), roof = WaveWear.ROOF + (int) (half / 2);
        // The face: where the ground first stands high enough for the full mouth. No cave in a long low slope.
        int face = -1, sea = -1;
        for (int k = 0; k < most && k * STEP <= OUT + FOOT; k++) {
            int y = top(px[k], pz[k]);
            if (y == 0) sea = k;
            if (y >= ColumnSampler.SEA_TOP + high + roof) { face = k; break; }
        }
        if (face < 0 || sea < 0 || (face - sea) * STEP > FOOT) return NO;
        // As long as the wear is deep, while there is rock over it and behind it.
        int want = (int) Math.round(Math.min(LONGEST, w.depth)), ends = face;
        for (int k = face; k < most && (k - face) * STEP <= want + BEHIND; k++) {
            double dx = k > 0 ? (px[k] - px[k - 1]) / STEP : 0, dz = k > 0 ? (pz[k] - pz[k - 1]) / STEP : 0, o = k == face ? 0 : half + 2;
            int low = Math.min(top(px[k], pz[k]), Math.min(top(px[k] - o * dz, pz[k] + o * dx), top(px[k] + o * dz, pz[k] - o * dx)));
            if (low < ColumnSampler.SEA_TOP + LOWEST + roof) break;
            ends = k;
        }
        int length = Math.min(want, (ends - face) * STEP - BEHIND);
        if (length < WaveWear.LEAST - 1) return NO;
        return cut(w, px, pz, sea, face, length, half, high, roof);
    }

    /** Works out the columns: the opening's roof and floor from the middle line, then only what the sea reaches and the rock holds. */
    private Cave cut(WaveWear.Wear w, double[] px, double[] pz, int sea, int face, int length, double half, int high, int thick) {
        int last = Math.min(px.length - 1, face + (length + STEP - 1) / STEP), m = (int) half + 3;
        double loX = 1e9, loZ = 1e9, hiX = -1e9, hiZ = -1e9;
        for (int k = sea; k <= last; k++) { loX = Math.min(loX, px[k]); hiX = Math.max(hiX, px[k]); loZ = Math.min(loZ, pz[k]); hiZ = Math.max(hiZ, pz[k]); }
        int x0 = (int) Math.floor(loX) - m, z0 = (int) Math.floor(loZ) - m, n = (int) Math.ceil(Math.max(hiX - loX, hiZ - loZ)) + 2 * m + 1;
        int[] roof = new int[n * n], floor = new int[n * n], tops = new int[n * n];
        Arrays.fill(roof, NONE);
        Arrays.fill(tops, NONE);
        Simplex noise = rm.noise().rock;
        for (int i = 0; i < n * n; i++) {
            int x = x0 + i % n, z = z0 + i / n;
            double best = Double.MAX_VALUE, s = 0;
            for (int k = sea; k < last; k++) {
                double dx = px[k + 1] - px[k], dz = pz[k + 1] - pz[k];
                double t = Grid.clamp(((x - px[k]) * dx + (z - pz[k]) * dz) / (dx * dx + dz * dz), 0, 1), d = Math.hypot(px[k] + t * dx - x, pz[k] + t * dz - z);
                if (d < best) { best = d; s = (k + t - face) * STEP; }
            }
            // Narrower and lower inward; a little uneven, with a wider hall here and there.
            double inward = Grid.clamp(s / length, 0, 1), wide = half * (1 - 0.45 * inward) * (1 + 0.18 * noise.noise(x / 11.0 + 70, z / 11.0)) + 0.5 * noise.noise(x / 4.0, z / 4.0 + 130);
            if (best >= wide) continue;
            double across = Math.sqrt(1 - best * best / (wide * wide));
            int over = (int) Math.round(high * (1 - 0.4 * inward) * (0.35 + 0.65 * across) + 0.7 * noise.noise(x / 5.0 - 40, z / 5.0));
            ground.sampleGround(x, z, c);
            if (c.waterTop != Integer.MIN_VALUE) continue; // the sea itself
            tops[i] = c.surfaceY;
            floor[i] = ColumnSampler.SEA_TOP - 1 - (int) Math.round(2.4 * across * (1 - 0.6 * inward));
            int lo = ColumnSampler.SEA_TOP + 1 + Math.max(2, over);
            if (s >= 0) lo = Math.min(lo, c.surfaceY - thick + 1); // under low ground the roof comes down
            if (c.surfaceY - lo + 1 >= thick) { if (lo > ColumnSampler.SEA_TOP + 2) roof[i] = lo; }
            else if (s < 0) roof[i] = OPEN;
        }
        hold(roof, tops, x0, z0, n);
        int open = reach(roof, x0, z0, n), roofed = 0;
        for (int r : roof) if (r != NONE && r != OPEN) roofed++;
        return open == 0 || roofed < 25 ? NO : new Cave(WaveWear.CAVE, w.x, w.z, w.depth, length, x0, z0, n, roof, floor);
    }

    /** Roof that hangs on nothing falls: it holds beside solid ground, or beside roof that holds and shares a height with it. */
    void hold(int[] roof, int[] tops, int x0, int z0, int n) {
        boolean[] held = new boolean[n * n];
        int[] queue = new int[n * n];
        int count = 0;
        for (int i = 0; i < n * n; i++) {
            if (roof[i] == NONE || roof[i] == OPEN) continue;
            for (int q = 0; q < 4 && !held[i]; q++) {
                int b = beside(i, q, n);
                if (b < 0 || roof[b] != NONE) continue;
                if (tops[b] == NONE) { ground.sampleGround(x0 + b % n, z0 + b / n, c); tops[b] = c.surfaceY; }
                held[i] = tops[b] >= roof[i];
            }
            if (held[i]) queue[count++] = i;
        }
        for (int k = 0; k < count; k++) for (int q = 0; q < 4; q++) {
            int i = queue[k], b = beside(i, q, n);
            if (b < 0 || held[b] || roof[b] == NONE || roof[b] == OPEN || Math.max(roof[i], roof[b]) > Math.min(tops[i], tops[b])) continue;
            held[b] = true;
            queue[count++] = b;
        }
        for (int i = 0; i < n * n; i++) if (roof[i] != NONE && roof[i] != OPEN && !held[i]) roof[i] = OPEN;
    }

    /** Leaves only the columns joined to the sea outside; returns how many touch it. */
    int reach(int[] roof, int x0, int z0, int n) {
        boolean[] wet = new boolean[n * n];
        int[] queue = new int[n * n];
        int count = 0;
        for (int i = 0; i < n * n; i++) {
            if (roof[i] == NONE) continue;
            for (int q = 0; q < 4 && !wet[i]; q++) {
                int b = beside(i, q, n);
                if (b < 0 || roof[b] != NONE) continue;
                ground.sampleGround(x0 + b % n, z0 + b / n, c);
                wet[i] = c.waterTop == ColumnSampler.SEA_TOP && !c.river && !c.lake;
            }
            if (wet[i]) queue[count++] = i;
        }
        int touch = count;
        for (int k = 0; k < count; k++) for (int q = 0; q < 4; q++) {
            int b = beside(queue[k], q, n);
            if (b < 0 || wet[b] || roof[b] == NONE) continue;
            wet[b] = true;
            queue[count++] = b;
        }
        for (int i = 0; i < n * n; i++) if (!wet[i]) roof[i] = NONE;
        return touch;
    }

    static int beside(int i, int q, int n) {
        int x = i % n + (q == 0 ? 1 : q == 1 ? -1 : 0), z = i / n + (q == 2 ? 1 : q == 3 ? -1 : 0);
        return x < 0 || z < 0 || x >= n || z >= n ? -1 : z * n + x;
    }

    /** Top of the ground, 0 in the sea. */
    int top(double x, double z) {
        ground.sampleGround((int) Math.round(x), (int) Math.round(z), c);
        return c.waterTop != Integer.MIN_VALUE ? 0 : c.surfaceY;
    }

    private static long key(int i, int j) { return ((long) i << 32) ^ (j & 0xffffffffL); }
}
