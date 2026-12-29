package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.Grid;
import com.earthterrain.gen.core.Simplex;
import com.earthterrain.gen.core.RegionSource;
import com.earthterrain.gen.core.RockField;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Small coves that waves cut into hard sea cliffs (G1.7.2.1.6): where {@link WaveWear} finds a weak spot worn deep enough,
 * the ground is taken away from the sea inland, further the more wear there is. What stays between two coves is a narrow,
 * high headland, which is what sea arches need later.
 *
 * <p>The wear is read from the ground <em>without</em> coves ({@link ColumnSampler#coves} off), else this would call itself.
 * Each cell of a world grid gives at most one cove, from the seed and the position alone, so chunks and regions agree.
 * Coves only ever lower ground, and are open to the sea at their mouth, so they hold no water back.
 */
final class Coves {
    /** Tools and tests switch it off to compare. */
    static volatile boolean ENABLED = true;

    static final int CELL = 32;
    /** Cells looked at around a tile: a cove shapes no ground further than this from its mouth. */
    private static final int AROUND = 3, TILE = 16;
    /** Length at the least wear that opens a cove and at {@link #MOST}, the wear from which it grows no more. */
    static final double SHORTEST = 11, LONGEST = 40, MOST = 16;
    /** Least wear that opens a cove: less than a cave needs, for a cove is worn back over a long time. */
    static final double LEAST = 4;
    /** Of two mouths closer than this only the more worn one opens. */
    static final double APART = 22;
    /** Distance from a river's edge that a cove keeps. */
    static final double RIVER = 90;
    /** Highest ground (blocks over the sea) at the head: waves clear no more fallen rock than that. */
    static final double HIGHEST = 90;
    /** Widest reach of a cove's walls from its middle line. */
    static final double WALL = 50;
    private static final int STEPS = 6;
    private static final Cove NONE = new Cove(0, 0, 0, 0, 0, null, null);
    private static final Cove[] EMPTY = {};
    /** Found coves, shared by all samplers of a world: a sampler lives for one chunk only. */
    private static final Map<RegionSource, Map<Long, Cove>> FOUND = Collections.synchronizedMap(new WeakHashMap<>());

    /** A cove: mouth, wear, half width at the mouth, rise of its walls per block, and its middle line from the sea inland. */
    record Cove(int x, int z, double wear, double half, double steep, double[] px, double[] pz) {}

    private final ColumnSampler plain;
    private final WaveWear wear;
    private final Simplex noise;
    private final long seed;
    private final Map<Long, Cove> found;
    private final Map<Long, Cove[]> tiles = new HashMap<>();
    private long lastKey;
    private Cove[] lastTile;
    /** Rise per block of the wall {@link #cut} last returned. */
    double steep;

    Coves(RegionSource rm) {
        plain = new ColumnSampler(rm);
        plain.coves = false;
        wear = new WaveWear(plain);
        noise = rm.noise().rock;
        seed = rm.seed();
        found = FOUND.computeIfAbsent(rm, k -> new ConcurrentHashMap<>());
    }

    /** Height of the ground (over the sea) as the coves leave it, at most {@code h}. */
    double cut(int x, int z, double h) {
        Cove[] near = near(Math.floorDiv(x, TILE), Math.floorDiv(z, TILE));
        double low = h;
        for (Cove c : near) {
            double g = height(c, x, z, noise);
            if (g < low) { low = g; steep = c.steep; }
        }
        return low;
    }

    /** Ground of one cove at a block: floor under the sea at the mouth, a small beach at the head where the waves are weaker, steep walls round it. */
    static double height(Cove c, int x, int z, Simplex noise) {
        double best = Double.MAX_VALUE, along = 0;
        for (int k = 0; k < STEPS; k++) {
            double dx = c.px[k + 1] - c.px[k], dz = c.pz[k + 1] - c.pz[k];
            double t = Grid.clamp(((x - c.px[k]) * dx + (z - c.pz[k]) * dz) / (dx * dx + dz * dz), 0, 1);
            double s = (k + t) / STEPS;
            // Narrower toward the round head.
            double d = Math.hypot(c.px[k] + t * dx - x, c.pz[k] + t * dz - z) - c.half * (1 - 0.4 * s);
            if (d < best) { best = d; along = s; }
        }
        if (best > WALL) return Double.MAX_VALUE;
        // Uneven walls: buttresses and clefts, rather than a drawn curve.
        best += 2.2 * noise.noise(x / 17.0 + 31, z / 17.0) + 0.9 * noise.noise(x / 6.0, z / 6.0 - 77);
        // Strong waves carry the shingle off: then the sea stands at the foot of the cliff at the head, where a cave can open.
        double floor = -4.5 + (5.3 - 2.3 * Grid.smoothstep(6, 10, c.wear)) * Grid.smoothstep(0.55, 1, along);
        if (best <= 0) return floor;
        // Steeper further up, so high cliffs are not laid back far inland.
        return floor + best * c.steep + 0.05 * best * best;
    }

    Cove[] near(int tx, int tz) {
        long key = key(tx, tz);
        if (lastTile != null && key == lastKey) return lastTile;
        Cove[] t = tiles.get(key);
        if (t == null) {
            if (tiles.size() >= 1024) tiles.clear();
            List<Cove> l = null;
            int i0 = Math.floorDiv(tx * TILE, CELL), j0 = Math.floorDiv(tz * TILE, CELL);
            for (int j = j0 - AROUND; j <= j0 + AROUND; j++) for (int i = i0 - AROUND; i <= i0 + AROUND; i++) {
                Cove c = cove(i, j);
                if (c == null) continue;
                if (l == null) l = new ArrayList<>();
                l.add(c);
            }
            tiles.put(key, t = l == null ? EMPTY : l.toArray(EMPTY));
        }
        lastKey = key;
        return lastTile = t;
    }

    /** The cove that starts in a cell, or null: none, or a more worn one opens right beside it. */
    Cove cove(int i, int j) {
        Cove c = spot(i, j);
        if (c == NONE) return null;
        for (int b = -1; b <= 1; b++) for (int a = -1; a <= 1; a++) {
            if (a == 0 && b == 0) continue;
            Cove o = spot(i + a, j + b);
            if (o == NONE || Math.hypot(o.x - c.x, o.z - c.z) >= (o.steep == SHEER && c.steep == SHEER ? CHALK_APART : APART)) continue;
            if (o.wear > c.wear || o.wear == c.wear && (o.x > c.x || o.x == c.x && o.z > c.z)) return null;
        }
        return c;
    }

    /** Length from the wear. It grows fastest at little wear, where most coves are, so that those differ too (G1.7.2.1.8). */
    static double length(double wear) {
        return SHORTEST + (LONGEST - SHORTEST) * Math.pow(Grid.clamp((wear - LEAST) / (MOST - LEAST), 0, 1), 0.9);
    }

    private Cove spot(int i, int j) {
        long key = key(i, j);
        Cove c = found.get(key);
        if (c == null) {
            if (found.size() > 100_000) found.clear();
            found.put(key, c = find(i * CELL, j * CELL));
        }
        return c;
    }

    private Cove find(int x0, int z0) {
        Cove c = hard(x0, z0);
        return c == NONE && ChalkCoast.ENABLED ? chalk(x0, z0) : c;
    }

    /** Of two chalk coves the mouths stand at least this far apart. */
    static final double CHALK_APART = 36;
    /** Rise per block of the walls round a chalk cove. */
    private static final double SHEER = 14;

    /**
     * A cove in the chalk cliffs ({@link ChalkCoast}, G1.7.2.1.11), where a joint is most open: round, about as wide as long, with sheer walls. There is one nearly every
     * {@link #CHALK_APART} blocks. Its {@code wear} stays under any in hard rock, so it gives way to those.
     */
    private Cove chalk(int x0, int z0) {
        double mid = plain.bareGround(x0 + CELL / 2, z0 + CELL / 2);
        if (mid < -45 || mid > 60 || plain.exposure(x0 + CELL / 2, z0 + CELL / 2) < WaveWear.SHELTERED) return NONE;
        if (rocks == null) rocks = new RockField(plain.rm.noise());
        double best = 0;
        int bx = 0, bz = 0;
        double[] sea = new double[2], buf = new double[2];
        for (int z = z0; z < z0 + CELL; z += 4) for (int x = x0; x < x0 + CELL; x += 4) {
            rocks.column(x, z);
            if (ChalkCoast.top(noise, rocks, x, z, buf) < 14) continue;
            double v = ChalkCoast.joint(noise, wear, x, z);
            if (v <= best || wear.ground(x, z) == 0 || !wear.seaward(x, z, sea)) continue;
            if (wear.ground(x - (int) Math.round(14 * sea[0]), z - (int) Math.round(14 * sea[1])) < ColumnSampler.SEA_TOP + 12) continue;
            v *= Grid.smoothstep(WaveWear.OPEN_LO, 0.45, wear.open(x, z));
            if (v > best) { best = v; bx = x; bz = z; }
        }
        if (best < 0.25) return NONE;
        wear.seaward(bx, bz, sea);
        return shape(bx, bz, 3.9 * best, 11 + 20 * Grid.smoothstep(0.25, 0.95, best), 0.52, 4, SHEER, sea);
    }

    private RockField rocks;

    private Cove hard(int x0, int z0) {
        // The map first: most cells are inland, out at sea or sheltered.
        double g = plain.bareGround(x0 + CELL / 2, z0 + CELL / 2);
        if (g < -45 || g > 60 || plain.exposure(x0 + CELL / 2, z0 + CELL / 2) < WaveWear.SHELTERED) return NONE;
        WaveWear.Wear w = wear.deepest(x0, z0, CELL, LEAST, false);
        if (w == null) return NONE;
        return shape(w.x, w.z, w.depth, length(w.depth), 0.28, 4, 2 + Grid.clamp((w.hard - 0.9) / 0.45, 0, 1), new double[] {w.seaX, w.seaZ});
    }

    /** The cove that goes inland from a shore block, or {@link #NONE} where the ground is too high or fresh water near. Its half width is {@code least} and a share {@code wide} of its length. */
    private Cove shape(int x, int z, double depth, double length, double wide, double least, double steep, double[] sea) {
        double half = least + wide * length;
        double ux = -sea[0], uz = -sea[1], bend = 0.35 * length * (2 * Simplex.hash01(seed, x * 31 + z, 72160) - 1);
        double[] px = new double[STEPS + 1], pz = new double[STEPS + 1];
        for (int k = 0; k <= STEPS; k++) {
            // From a little out in the sea, so that the mouth is open.
            double s = -10 + (length - half * 0.6 + 10) * k / STEPS, o = bend * Math.max(0, s) * Math.max(0, s) / (length * length);
            px[k] = x + s * ux - o * uz;
            pz[k] = z + s * uz + o * ux;
        }
        double hx = px[STEPS], hz = pz[STEPS];
        if (plain.bareGround(hx, hz) > HIGHEST) return NONE;
        for (int q = -1; q < 8; q++) {
            double r = q < 0 ? 0 : 40, a = q * Math.PI / 4;
            if (wear.waterNear((int) (hx + r * Math.cos(a)), (int) (hz + r * Math.sin(a)), RIVER)) return NONE;
        }
        return new Cove(x, z, depth, half, steep, px, pz);
    }

    private static long key(int i, int j) { return ((long) i << 32) ^ (j & 0xffffffffL); }
}
