package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.Grid;
import com.earthterrain.gen.core.RockField;
import com.earthterrain.gen.core.Simplex;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Rock that juts out over the ground below it (G1.9.8, G1.9.35): hard layers over softer ones that have worn back, a notch
 * at the waterline of sea cliffs, and turf over the outer banks of river bends.
 *
 * <p>Where lips are follows from the simulation, not from chance: a rock lip needs a hard layer lying right on a softer
 * one ({@link RockField#undercut}, the same layers the blocks show) where that contact comes out of a steep bare slope.
 * Its underside is the contact, it tilts with the bed, and it reaches further the bigger the difference in hardness, the
 * steeper the ground and the more erosion wore off there. Rock without layers (basement) has none.
 *
 * <p>The ground itself is a height map whose steepest faces are 1 to 2 blocks per block, so there is hardly a face to cut
 * under. Instead <em>lips</em> stand out of steep ground: each has a root column in the slope and reaches outward from it.
 * The ground under a lip is not touched, so no hole can open and no water moves. A lip grows from its root block by block
 * ({@link #grow}): every column of it shares a height with one beside it, nearer the root, and the root stands on the
 * ground. Water columns stop it.
 *
 * <p>Each cell of a world grid looks for the contact inside it and puts its root on it, so the lips of neighbouring cells
 * join into one ledge along the slope, and chunks agree whatever order they are made in.
 */
final class Overhangs {
    /** Tools and tests switch it off to compare. */
    static volatile boolean ENABLED = true;

    static final int CELL = 8, REACH = 10, W = 2 * REACH + 1;
    private static final int TILE = 16;
    private static final int NONE = Integer.MIN_VALUE;
    static final int LEDGE = 0, SEA = 1, BANK = 2;

    /** A lip: lowest and highest block per column of the square of {@link #REACH} blocks around the root. */
    static final class Lip {
        int x, z, rock, kind;
        final int[] lo = new int[W * W], hi = new int[W * W];
    }

    /** Map slope under which there are no rock lips, and the slope of the blocks themselves (over 5 blocks) they need. */
    private static final double MAP_SLOPE = 0.8, FACE = 1.05, SEA_FACE = 0.8;
    /** How surely the ground round the root is bare rock ({@link SlopeCover#rockChance}, in forests also {@link SlopeCover#crag}): slopes with soil get no rock lips. */
    private static final double BARE = 0.25;
    /** Smallest step in hardness that weathers into an overhang, and the one that gives the longest. */
    static final double STEP = 0.3, STEP_FULL = 1.1;
    /** Beds dipping more than this (blocks per block) stand too steep to roof anything. */
    private static final double DIP = 0.7;
    /** Erosion (blocks worn off) with which lips reach their full length. */
    private static final double WORN = 80;
    /** Open sea around (share) from which waves cut a notch: a straight coast has near 0.5, a headland more. */
    private static final double WAVES = 0.45;
    /** How sharply a river must bend to undercut its outer bank ({@link ColumnSampler#outerBank}), and for the longest turf. */
    private static final double BEND = 0.5, BEND_FULL = 0.8;
    /** Half the length of a lip along the slope: more than half a cell, so neighbours join. */
    private static final double ALONG = 6.5;
    /** How far a root may lie from the middle of its cell. */
    private static final double MOVE = 0.75 * CELL;

    private final ColumnSampler owner;
    private ColumnSampler probe;
    private RockField rocks;
    private final Map<Long, Lip[]> tiles = new HashMap<>();
    /** Lips by cell, {@link #NO_LIP} for none: neighbouring tiles share them (G5.2.8). */
    private final Map<Long, Lip> cells = new HashMap<>();
    private static final Lip NO_LIP = new Lip();
    /** The lip looked for last lies outside the tile's reach: not worked out, another tile may need it. */
    private boolean beyond;
    private long lastKey;
    private Lip[] lastTile;
    private static final Lip[] EMPTY = {};
    private final ColumnSampler.Column c = new ColumnSampler.Column();

    Overhangs(ColumnSampler owner) {
        this.owner = owner;
    }

    /** Adds the lips over a dry column to it; needs the owner's river segments around the column. */
    void apply(int x, int z, ColumnSampler.Column out) {
        int lo = Integer.MAX_VALUE, hi = NONE;
        boolean turf = true;
        for (Lip l : lips(Math.floorDiv(x, TILE), Math.floorDiv(z, TILE))) {
            int dx = x - l.x + REACH, dz = z - l.z + REACH;
            if (dx < 0 || dz < 0 || dx >= W || dz >= W) continue;
            int i = dz * W + dx;
            if (l.hi[i] <= out.surfaceY) continue; // inside the ground here
            lo = Math.min(lo, l.lo[i]);
            hi = Math.max(hi, l.hi[i]);
            turf &= l.kind == BANK;
        }
        if (hi == NONE) return;
        // A slit of one block is filled: the block stands on the ground.
        if (lo > out.surfaceY + 2) { out.roofLo = lo; out.floorY = out.surfaceY; }
        out.lip = turf ? 2 : 1;
        if (!turf) out.faceSlope = Math.max(out.faceSlope, 2.5); // bare rock, no trees from afar
        out.surfaceY = hi;
        out.height = Math.max(out.height, hi - 63);
    }

    /** Whether a lip stands over, in or on the ground of this column, its root included. */
    boolean covers(int x, int z) {
        for (Lip l : lips(Math.floorDiv(x, TILE), Math.floorDiv(z, TILE))) {
            int dx = x - l.x + REACH, dz = z - l.z + REACH;
            if (dx >= 0 && dz >= 0 && dx < W && dz < W && l.hi[dz * W + dx] != NONE) return true;
        }
        return false;
    }

    Lip[] lips(int tx, int tz) {
        long key = ((long) tx << 32) ^ (tz & 0xffffffffL);
        if (lastTile != null && key == lastKey) return lastTile;
        Lip[] t = tiles.get(key);
        if (t == null) {
            if (tiles.size() >= owner.lipTiles) tiles.clear();
            tiles.put(key, t = find(tx * TILE, tz * TILE));
        }
        lastKey = key;
        return lastTile = t;
    }

    private Lip[] find(int x0, int z0) {
        List<Lip> l = null;
        boolean ready = false, river = owner.riverWithin(x0 + TILE / 2.0, z0 + TILE / 2.0, (TILE / 2.0 + REACH + MOVE) * 1.5);
        int far = REACH + (int) Math.ceil(MOVE);
        for (int j = Math.floorDiv(z0 - far, CELL); j <= Math.floorDiv(z0 + TILE - 1 + far, CELL); j++) {
            for (int i = Math.floorDiv(x0 - far, CELL); i <= Math.floorDiv(x0 + TILE - 1 + far, CELL); i++) {
                long key = ((long) i << 32) ^ (j & 0xffffffffL);
                Lip lip = cells.get(key);
                if (lip == null) {
                    int x = i * CELL + CELL / 2, z = j * CELL + CELL / 2;
                    double[] bank = river ? bankRoot(x, z) : null;
                    // The walls of a gorge stand at bends too: rock where the bank is too high for turf.
                    boolean steep = fit(x, z, owner.mapSlope(x, z));
                    beyond = false;
                    if (bank != null || steep) {
                        if (probe == null) { probe = new ColumnSampler(owner.rm); probe.kept = owner.kept; }
                        if (!ready) { probe.riversFor(owner, x0, z0, x0 + TILE - 1, z0 + TILE - 1, 4 * REACH); ready = true; }
                        if (bank != null) lip = bankLip(bank);
                        // A notch where waves reach the foot of the cliff, else (and higher up) the layers of its rock as anywhere.
                        if (lip == null && steep) lip = rockLip(x, z, x0, z0, true);
                        if (lip == null && steep) lip = rockLip(x, z, x0, z0, false);
                    }
                    if (beyond) continue;
                    if (lip == null || SeaCaves.ENABLED && onCave(lip)) lip = NO_LIP;
                    if (cells.size() >= 8 * owner.lipTiles) cells.clear();
                    cells.put(key, lip);
                }
                if (lip == NO_LIP || lip.x < x0 - REACH || lip.x >= x0 + TILE + REACH || lip.z < z0 - REACH || lip.z >= z0 + TILE + REACH) continue;
                if (l == null) l = new ArrayList<>();
                l.add(lip);
            }
        }
        return l == null ? EMPTY : l.toArray(EMPTY);
    }

    /** Whether a lip has a column in a sea cave: the rock it grows from may be gone there. */
    private boolean onCave(Lip l) {
        for (int i = 0; i < W * W; i++) if (l.hi[i] != NONE && owner.seaCaves().has(l.x + i % W - REACH, l.z + i / W - REACH)) return true;
        return false;
    }

    /** What the map alone tells about a cell, before any column is worked out (that is the slow part). */
    private boolean fit(int x, int z, double slope) {
        if (slope < MAP_SLOPE) return false;
        int y = 63 + (int) owner.bareGround(x, z);
        if (y < ColumnSampler.SEA_TOP + 30 && owner.exposure(x, z) > WAVES) return true;
        // Soil-covered whatever the beds do to the slope (they steepen it by half at most, as a rule).
        // Forests have bare cliffs on hard rock long before that (G1.9.29); the blocks tell.
        var biome = owner.biomeAt(x, z);
        if (!SlopeCover.forested(biome) && SlopeCover.rockChance(biome, 1.5 * slope) < BARE) return false;
        if (rocks == null) rocks = owner.rocks();
        rocks.column(x, z);
        // Fine detail moves the ground up to about this far from the smooth map; basement has no layers at all.
        return contact(rocks, y - 25, y + 25, y) != NONE;
    }

    /** Ground height and water before banks are raised and strips filled beside water: several times faster there. */
    private int ground(int x, int z) {
        probe.sampleCore(x, z, c);
        return c.surfaceY;
    }

    private static final double[][] AROUND = {{1, 0}, {0.707, 0.707}, {0, 1}, {-0.707, 0.707}, {-1, 0}, {-0.707, -0.707}, {0, -1}, {0.707, -0.707}};

    /** Set by {@link #fall}: direction the blocks fall in, how steeply (over 5 blocks), the lowest ground there, water near. */
    private int fallTo, lowest;
    private double steepness;
    private boolean waterNear;

    /** Which way the blocks fall, from the blocks themselves (gullies and benches turn it from the map's slope). */
    private void fall(int x, int z, int y) {
        fallTo = -1; lowest = y; waterNear = false;
        for (int q = 0; q < 8; q++) {
            int g = ground(x + (int) Math.round(5 * AROUND[q][0]), z + (int) Math.round(5 * AROUND[q][1]));
            if (c.waterTop > g) g = c.waterTop;
            waterNear |= c.nearLake || c.waterTop != NONE;
            if (g < lowest) { lowest = g; fallTo = q; }
        }
        steepness = (y - lowest) / 5.0;
    }

    /**
     * Height of the lowest block of the hard layer that overhangs most between lo and hi in the current rock column (the
     * nearest to {@code y} of equals), or NONE when no layer there lies on a clearly softer one.
     */
    static int contact(RockField rocks, int lo, int hi, int y) {
        int at = NONE;
        double best = STEP - 1e-9, under = rocks.blockHardness(lo - 1);
        for (int k = lo; k <= hi; k++) {
            double h = rocks.blockHardness(k), d = h - under;
            if (d > best + 1e-9 || d > best - 1e-9 && at != NONE && Math.abs(k - y) < Math.abs(at - y)) { best = d; at = k; }
            under = h;
        }
        return at;
    }

    /** How far a layer reaches out over the one that wore back under it: {@code step} in hardness, slope, blocks worn off. */
    static double reach(double step, double slope, double worn) {
        if (step < STEP || slope < FACE) return 0;
        double hard = Grid.clamp((step - STEP) / (STEP_FULL - STEP), 0, 1);
        return (2 + 4.5 * hard) * (0.7 + 0.3 * Grid.smoothstep(FACE, 1.8, slope)) * (0.6 + 0.4 * Grid.smoothstep(0, WORN, worn));
    }

    /** {@code sea}: the notch at the waterline; otherwise a hard layer over a softer one. */
    private Lip rockLip(int cx, int cz, int x0, int z0, boolean sea) {
        int x = cx, z = cz, y = ground(x, z);
        if (c.waterTop > y || y < ColumnSampler.SEA_TOP + 1) return null;
        if (sea && (y > ColumnSampler.SEA_TOP + 12 || owner.exposure(x, z) <= WAVES)) return null;
        if (!sea && !bare(BARE / 4)) return null; // soil all round, not just here
        if (rocks == null) rocks = owner.rocks();
        rocks.column(x, z);
        int span = (int) (1.5 * MOVE), base = sea ? NONE : contact(rocks, y - span - 2, y + span, y);
        if (!sea && base == NONE) return null;
        fall(x, z, y);
        if (fallTo < 0) return null;
        double s = Math.max(0.8, steepness);
        // Down or up the slope to where the ground is a lip's thickness above the contact (or the notch over the waves).
        for (int step = 0; ; step++) {
            int want = sea ? ColumnSampler.SEA_TOP + 5 : base + 2;
            if (Math.abs(y - want) <= 1 || !sea && y > want && y <= want + 2) break;
            if (step == 3) return null;
            double go = (y - want) / s;
            x += (int) Math.round(go * AROUND[fallTo][0]);
            z += (int) Math.round(go * AROUND[fallTo][1]);
            if (Math.max(Math.abs(x - cx), Math.abs(z - cz)) > MOVE) return null; // another cell's
            y = ground(x, z);
            if (c.waterTop > y) return null;
            if (!sea) {
                rocks.column(x, z);
                base = contact(rocks, y - span, y + span, y);
                if (base == NONE) return null;
            }
        }
        if (!sea && !bare(BARE)) return null;
        if (c.chalk) return null; // whole chalk has no layer to weather back
        boolean lake = c.nearLake || probe.riverDistance() <= 2 * REACH;
        // Not for a notch: whether there is one decides about the ledge, and all tiles must agree on that.
        beyond = !sea && (x < x0 - REACH || x >= x0 + TILE + REACH || z < z0 - REACH || z >= z0 + TILE + REACH);
        if (beyond) return null;
        if (x != cx || z != cz) fall(x, z, y);
        if (fallTo < 0 || steepness < (sea ? SEA_FACE : FACE)) return null;
        boolean wet = waterNear || lake || lowest <= ColumnSampler.SEA_TOP + 8;
        rocks.column(x, z);
        Lip l = new Lip();
        l.x = x; l.z = z; l.rock = rocks.rock(y);
        // The same bed lies higher or lower beside the root: the lip tilts with it.
        double tx = 0, tz = 0, out;
        int thick;
        if (sea) {
            if (lowest > ColumnSampler.SEA_TOP + 1) return null;
            l.kind = SEA;
            base = ColumnSampler.SEA_TOP + 3;
            thick = y - base + 1;
            out = 1.5 + 6 * (owner.exposure(x, z) - WAVES) / rocks.hardness(y - 63);
        } else {
            l.kind = LEDGE;
            thick = y - base + 1;
            out = reach(rocks.undercut(base), steepness, owner.wornOff(x, z));
            if (out == 0) return null;
            double level = rocks.bedLevel(base);
            rocks.column(x + 4, z);
            tx = (level - rocks.bedLevel(base)) / 4;
            rocks.column(x, z + 4);
            tz = (level - rocks.bedLevel(base)) / 4;
            if (tx * tx + tz * tz > DIP * DIP) return null;
        }
        // Reach is counted from where the lip leaves the slope; at most 8 blocks over open ground.
        out = Math.min(out + 0.8 * thick / steepness, 8);
        grow(l, y, thick, tx, tz, AROUND[fallTo][0], AROUND[fallTo][1], out, ALONG, l.rock == RockField.VOLCANIC, wet);
        return l;
    }

    /** Whether the column sampled last shows bare rock. */
    private boolean bare(double least) {
        return c.ledge || SlopeCover.rockChance(c.biome, c.faceSlope) >= least || c.crag >= least && SlopeCover.forested(c.biome);
    }

    /**
     * The root of a cut bank in the cell round (cx, cz): {x, z, direction away from the river x, z, distance from its edge,
     * bend, half-width}, or null.
     */
    private double[] bankRoot(int cx, int cz) {
        int x = cx, z = cz;
        double[] b = owner.outerBank(x + 0.5, z + 0.5);
        for (int q = 0; b == null && q < 8; q++) {
            x = cx + (int) Math.round(4 * AROUND[q][0]);
            z = cz + (int) Math.round(4 * AROUND[q][1]);
            b = owner.outerBank(x + 0.5, z + 0.5);
        }
        return b == null || b[3] < BEND ? null : new double[] {x, z, b[0], b[1], b[2], b[3], b[4]};
    }

    /** Turf and soil over the undercut outer bank of a river bend: further out the sharper it bends and the more water it carries. */
    private Lip bankLip(double[] bank) {
        int x = (int) bank[0], z = (int) bank[1], y = ground(x, z);
        if (c.waterTop > y || c.nearLake) return null;
        int water = probe.riverTop(), top = Math.min(y, water + 4);
        if (top < water + 4 || y > water + 7) return null;
        double cut = Grid.smoothstep(BEND, BEND_FULL, bank[5]) * (0.6 + 0.4 * Grid.smoothstep(3.5, 9, bank[6]));
        Lip l = new Lip();
        l.x = x; l.z = z; l.rock = -1; l.kind = BANK;
        grow(l, top, 1 + (top - water - 2) / 2, 0, 0, -bank[2], -bank[3], bank[4] + 0.8 + 2 * cut, ALONG, false, true);
        return l;
    }

    /**
     * Spreads the lip from its root over its outline, tilted by {@code tx, tz} blocks per block. A column joins only beside
     * one that has joined and shares a height with it, so nothing floats. {@code wet}: water may be near, stop at it.
     * It stops at chalk cliffs too ({@link ChalkCoast}): they show no lips, so what lay beyond would hang in the air.
     */
    private void grow(Lip l, int top, int thick, double tx, double tz, double dx, double dz, double out, double along, boolean blocky, boolean wet) {
        Arrays.fill(l.lo, Integer.MAX_VALUE);
        Arrays.fill(l.hi, NONE);
        int[] queue = new int[W * W];
        int n = 1, root = REACH * W + REACH;
        queue[0] = root;
        l.lo[root] = top - thick + 1;
        l.hi[root] = top;
        Simplex edge = owner.rm.noise().smallRelief;
        boolean[] seen = new boolean[W * W], last = new boolean[W * W];
        seen[root] = true;
        boolean chalk = ChalkCoast.ENABLED && owner.seaAround(l.x, l.z) > 0;
        for (int k = 0; k < n; k++) {
            int at = queue[k], ax = at % W, az = at / W;
            if (last[at]) continue;
            for (int q = 0; q < 4; q++) {
                int bx = ax + (q == 0 ? 1 : q == 1 ? -1 : 0), bz = az + (q == 2 ? 1 : q == 3 ? -1 : 0), b = bz * W + bx;
                if (bx < 0 || bz < 0 || bx >= W || bz >= W || seen[b]) continue;
                int rx = bx - REACH, rz = bz - REACH;
                double p = rx * dx + rz * dz, a = rz * dx - rx * dz;
                double fp = Math.abs(p) / (p > 0 ? out : 3), fa = Math.abs(a) / along;
                double f = blocky ? Math.max(Math.max(fp, fa), 0.75 * (fp + fa)) : Math.sqrt(fp * fp + fa * fa);
                f += 0.16 * edge.noise((l.x + rx) / 3.7, (l.z + rz) / 3.7 + 90);
                if (f > 1) continue;
                // Thinner toward the edge from below; the edge is worn a little from above.
                int tilt = (int) Math.round(tx * rx + tz * rz);
                int lo = top + tilt - thick + 1 + (int) ((blocky ? 0.3 : 0.6) * thick * f * f), hi = top + tilt - (f > 0.82 && thick > 1 ? 1 : 0);
                // Turf is one block thick over the undercut bank: there are only 2 to 3 blocks of room over the water.
                if (l.kind == BANK) { hi = top; lo = f > 0.45 ? top : top - thick + 1; }
                lo = Math.min(lo, hi);
                if (Math.max(lo, l.lo[at]) > Math.min(hi, l.hi[at])) continue;
                seen[b] = true;
                if (wet || chalk) ground(l.x + rx, l.z + rz);
                if (chalk && c.chalk) continue;
                if (wet) {
                    if (c.waterTop > c.surfaceY) continue;
                    // Flush with the water: {@link ColumnSampler#sampleGround} may yet fill it as a strip. Nothing hangs on it.
                    last[b] = c.surfaceY <= Math.max(ColumnSampler.SEA_TOP, probe.waterNear()) + 1;
                    // No wall straight over a river's or a lake's water (it may lie lower here than at the root, and a block lower again beside it on a steep stream); sea cliffs have theirs.
                    if (l.kind != SEA && hi > probe.waterNear() + (l.kind == BANK ? 4 : 3) && (last[b] || probe.riverDistance() <= 2)) continue;
                }
                l.lo[b] = lo;
                l.hi[b] = hi;
                queue[n++] = b;
            }
        }
    }
}
