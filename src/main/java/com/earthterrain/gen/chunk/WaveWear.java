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
 * Where waves would open a hard sea cliff (G1.7.2.1.1), at block scale: how deep they cut in at the waterline, and whether
 * that reaches through to the sea on the other side of a narrow headland. {@link Coves} and
 * {@link SeaCaves} are cut from it, and arches and stacks ({@link SeaArches}).
 *
 * <p>Waves only get in where the rock is weak: along a soft layer under a harder one ({@link Overhangs#contact}, the
 * layers the blocks show) or along a crack. Rock without layers (basement) has only cracks. Depth is the waves' strength
 * times that weakness, less in harder rock; none in sheltered bays, in soft rock (it wears back as a whole into bays,
 * {@link com.earthterrain.gen.core.Coast}) or on low shores.
 *
 * <p>Every value follows from the seed and the position alone. Not thread-safe: one per {@link ColumnSampler}.
 */
final class WaveWear {
    static final int NONE = 0, CAVE = 1, ARCH = 2, STACK = 3;

    /** What the waves meet; tests make their own coasts. */
    interface Place {
        /** Highest block of the ground, or 0 where the open sea stands over it. */
        int ground(int x, int z);
        /** Whether the map has sea here: for the far view over the water. */
        boolean farSea(int x, int z);
        /** {@link com.earthterrain.gen.core.Coast#exposure} of the map cell: the quick test for sheltered water. */
        double exposure(int x, int z);
        /** The least hardness of the rock from the waterline to the roof of an opening. */
        double hardness(int x, int z);
        /** Whether that rock is massive (basement, volcanic): it opens along cracks. */
        boolean massive(int x, int z);
        /** Biggest step from a softer layer to a harder one on it near the waterline ({@link RockField#undercut}). */
        double bedStep(int x, int z);
    }

    /** What the waves do at a block. */
    static final class Wear {
        /** Blocks the waves cut in here, 0 to {@link #DEEPEST}. */
        double depth;
        /** Strength of the waves 0..1, weakness of the rock 0..1, hardness, height of the cliff over the sea in blocks. */
        double waves, weak, hard;
        int cliff;
        /** Blocks through the headland to the sea behind along the line that gives way first (0: none within {@link #WIDEST}). */
        int width;
        /** Depth cut from both ends of that line, the way it goes (radians), and the crest of the headland on it over the sea. */
        double through, way;
        int roof;
        int kind;
        /** The block, and which way the sea lies from it (unit vector). */
        int x, z;
        double seaX, seaZ;
        /** Where the line that gives way first comes out: the most worn land block at its far end. */
        int farX, farZ;
        double farSeaX, farSeaZ;
    }

    /** Sheltered below this share of sea around: the same limit as the wave erosion on the map. */
    static final double SHELTERED = 0.25;
    /** Softest rock that holds a roof: limestone does, chalk and shale do not. */
    static final double HARD = RockField.HARDNESS[RockField.LIMESTONE] - 0.1;
    /** A shore block has the sea within this distance. */
    static final int SHORE = 6;
    /** Blocks cut into the weakest rock of hardness 1 by the strongest waves. */
    static final double DEEPEST = 40;
    /** Least depth that counts as a cave, and the widest headland looked through. */
    static final double LEAST = 7;
    static final int WIDEST = 80;
    /** Open water that gives waves their full strength (blocks). */
    static final int FETCH = 800;
    /** Share of open water around a block (straight coast 0.5) at which waves start to cut, and at which they are strongest. */
    static final double OPEN_LO = 0.25, OPEN_HI = 0.6;
    /** Cliff height from which waves cut in, and with room for a full opening under a roof (blocks). */
    static final int CLIFF_LO = 6, CLIFF_HI = 14;
    /** Top of an opening over the sea, and the least rock over it that holds. */
    static final int OPENING = 7, ROOF = 3;
    /** Under a low crest the opening stays lower; with less than this and a roof there is no arch, the rock falls. */
    static final int LOW_OPENING = 5;
    /** Worn this many times through, the roof is gone. */
    static final double FALLEN = 2;
    /** Cracks: blocks between them on average, half their width, and how far they bend. */
    static final double CRACK_SPACING = 44, CRACK_HALF = 3.5, CRACK_BEND = 45;

    private final Place place;
    private final long seed;
    private final Simplex noise;
    private final double cos, sin;

    WaveWear(Place place, long seed, Simplex noise) {
        this.place = place;
        this.seed = seed;
        this.noise = noise;
        double a = Math.PI * Simplex.hash01(seed, 7121, 1);
        cos = Math.cos(a);
        sin = Math.sin(a);
    }

    /** On the terrain of a sampler, by blocks near the shore and by the map further out. */
    WaveWear(ColumnSampler owner) {
        this(new Terrain(owner), owner.rm.seed(), owner.rm.noise().rock);
    }

    /** Highest block of the ground, 0 where it is open sea (tools and tests). */
    int ground(int x, int z) { return place.ground(x, z); }

    /** The wear at a block, or null where waves cut nothing in. */
    Wear at(int x, int z) {
        Wear w = cut(x, z);
        if (w == null || w.depth <= 0) return null;
        double[] sea = new double[2];
        int[] l = new int[4];
        seaward(x, z, sea);
        double in = Math.atan2(-sea[1], -sea[0]), best = 0;
        for (int q = -TURNS; q <= TURNS; q++) {
            double a = in + q * TURN;
            if (!across(x, z, a, l)) continue;
            Wear far = weakest(l[2], l[3], a);
            double t = w.depth + (far == null ? 0 : far.depth);
            if (t / l[0] > best) { best = t / l[0]; w.width = l[0]; w.through = t; w.way = a; w.roof = l[1]; w.farX = far == null ? l[2] : far.x; w.farZ = far == null ? l[3] : far.z; w.farSeaX = far == null ? Math.cos(a) : far.seaX; w.farSeaZ = far == null ? Math.sin(a) : far.seaZ; }
        }
        if (best >= 1) w.kind = best >= FALLEN || w.roof < LOW_OPENING + ROOF ? STACK : ARCH;
        else if (w.depth >= LEAST) w.kind = CAVE;
        return w;
    }

    /** The most worn block of the far shore beside the end of a line: an opening follows its crack, not a ruled line. */
    private Wear weakest(int x, int z, double way) {
        Wear best = null;
        for (int o = -FOLLOW; o <= FOLLOW; o += 2) {
            Wear w = cut(x - (int) Math.round(o * Math.sin(way)), z + (int) Math.round(o * Math.cos(way)));
            if (w != null && (best == null || w.depth > best.depth)) best = w;
        }
        return best;
    }

    /** Blocks to each side of the end of a line within which the crack may come out. */
    private static final int FOLLOW = 4;

    /** Lines looked along to each side of straight inland, and the angle between them. */
    private static final int TURNS = 3;
    private static final double TURN = Math.PI / 12;

    /** {width, crest over the sea} of the headland behind a shore block along its shortest line, or null when wider than {@link #WIDEST}. */
    int[] headland(int x, int z) {
        double[] sea = new double[2];
        if (!seaward(x, z, sea)) return null;
        int[] l = new int[4], best = null;
        for (int q = -TURNS; q <= TURNS; q++)
            if (across(x, z, Math.atan2(-sea[1], -sea[0]) + q * TURN, l) && (best == null || l[0] < best[0])) best = new int[]{l[0], l[1]};
        return best;
    }

    /** Goes inland from a shore block to the sea behind: {width, crest over the sea, last land block x, z}. False when there is none. */
    private boolean across(int x, int z, double way, int[] out) {
        double dx = Math.cos(way), dz = Math.sin(way);
        int crest = 0;
        out[2] = x; out[3] = z;
        for (int s = 1; s <= WIDEST; s++) {
            int px = x + (int) Math.round(s * dx), pz = z + (int) Math.round(s * dz), g = place.ground(px, pz);
            if (g != 0) { crest = Math.max(crest, g); out[2] = px; out[3] = pz; continue; }
            // Through a spike of a few blocks there is nothing left to open; a pool behind it is not the sea.
            if (s < THIN || place.ground(x + (int) Math.round((s + 6) * dx), z + (int) Math.round((s + 6) * dz)) != 0) return false;
            out[0] = s; out[1] = crest - ColumnSampler.SEA_TOP;
            return true;
        }
        return false;
    }

    /** Narrowest headland an opening is worth (blocks). */
    static final int THIN = 6;

    /** Depth from this side alone; null off the shore or out of the waves. Cheapest tests first. */
    Wear cut(int x, int z) { return cut(x, z, true); }

    /** The same; without {@code bent} only waves that come straight at the block count (the coast before its coves). */
    private Wear cut(int x, int z, boolean bent) {
        if (place.exposure(x, z) < SHELTERED) return null;
        double hard = place.hardness(x, z);
        if (hard < HARD) return null;
        double[] sea = new double[2];
        if (place.ground(x, z) == 0 || !seaward(x, z, sea)) return null;
        Wear w = new Wear();
        w.x = x; w.z = z;
        w.seaX = sea[0]; w.seaZ = sea[1];
        w.hard = hard;
        w.weak = weak(x, z);
        for (int s = 2; s <= 16; s += 2)
            w.cliff = Math.max(w.cliff, place.ground(x - (int) Math.round(s * sea[0]), z - (int) Math.round(s * sea[1])) - ColumnSampler.SEA_TOP);
        double high = Grid.smoothstep(CLIFF_LO, CLIFF_HI, w.cliff);
        if (high == 0 || w.weak == 0) return w; // sound rock: no need to look at the waves
        w.waves = Grid.clamp(((bent ? waves(x, z) : open(x, z)) - OPEN_LO) / (OPEN_HI - OPEN_LO), 0, 1);
        w.depth = DEEPEST * w.waves * w.weak * high / hard;
        return w;
    }

    /** The deepest wear of a square of blocks (every second one), or null under {@code least}: weak rock first, for that is quick to tell. {@code bent} as in {@link #cut}. */
    Wear deepest(int x0, int z0, int size, double least, boolean bent) {
        List<double[]> spots = new ArrayList<>();
        for (int z = z0; z < z0 + size; z += 2) for (int x = x0; x < x0 + size; x += 2) {
            double weak = weak(x, z);
            if (DEEPEST * weak / HARD < least) continue;
            double most = DEEPEST * weak / place.hardness(x, z);
            if (most >= least) spots.add(new double[]{most, x, z});
        }
        // A stable sort: the same block wins whoever asks.
        spots.sort((a, b) -> Double.compare(b[0], a[0]));
        Wear best = null;
        for (double[] s : spots) {
            if (best != null && s[0] <= best.depth) break;
            Wear w = cut((int) s[1], (int) s[2], bent);
            if (w != null && w.depth >= least && (best == null || w.depth > best.depth)) best = w;
        }
        return best;
    }

    /** Places in a square where the wear goes through a headland, at most a few of each kind, some blocks apart: arches first, then the furthest worn. */
    List<Wear> through(int x0, int z0, int size) {
        List<Wear> all = new ArrayList<>(), l = new ArrayList<>();
        for (int z = z0; z < z0 + size; z += 2) for (int x = x0; x < x0 + size; x += 2) {
            double weak = weak(x, z);
            if (DEEPEST * weak / HARD < SIDE || DEEPEST * weak / place.hardness(x, z) < SIDE) continue;
            Wear w = cut(x, z);
            if (w == null || w.depth < SIDE || (w = at(x, z)) == null || w.through * FOCUS < w.width || w.width == 0) continue;
            // Not worn through by itself: only a tip, struck from three sides, may have come off here.
            if (w.kind != ARCH) w.kind = STACK;
            all.add(w);
        }
        all.sort((a, b) -> a.kind != b.kind ? a.kind - b.kind : Double.compare(b.through / b.width, a.through / a.width)); // stable
        for (Wear w : all) {
            int near = 0, kind = 0;
            for (Wear o : l) { if (o.kind == w.kind) kind++; if (o.kind == w.kind && Math.hypot(o.x - w.x, o.z - w.z) < 7) near++; }
            if (near == 0 && kind < 3) l.add(w);
        }
        return l;
    }

    /** Waves turn toward the tip of a headland from both sides: behind it the rock is worn this much more. {@link SeaArches#stack} tells whether there is a tip. */
    static final double FOCUS = 1.5;

    /** Least wear at the near side of an arch or stack. */
    private static final double SIDE = 3;

    /** Whether a lake or a river's edge within {@code reach} blocks is near the block. */
    boolean waterNear(int x, int z, double reach) { return ((Terrain) place).waterNear(x, z, reach); }

    private static final double[][] AROUND = new double[16][];
    static { for (int q = 0; q < 16; q++) AROUND[q] = new double[]{Math.cos(q * Math.PI / 8), Math.sin(q * Math.PI / 8)}; }

    /** Which way the sea lies (unit vector); false when it is not within {@link #SHORE}. */
    boolean seaward(int x, int z, double[] out) {
        double sx = 0, sz = 0;
        boolean near = false;
        for (double[] d : AROUND) for (int s = 2; s <= 12; s += 2) {
            if (place.ground(x + (int) Math.round(s * d[0]), z + (int) Math.round(s * d[1])) != 0) continue;
            near |= s <= SHORE;
            sx += d[0] / s; sz += d[1] / s;
        }
        double l = Math.hypot(sx, sz);
        if (!near || l < 1e-6) return false;
        out[0] = sx / l; out[1] = sz / l;
        return true;
    }

    /** Share of the view from here that is open water, up to {@link #FETCH} blocks out. */
    double open(int x, int z) {
        double sum = 0;
        for (double[] d : AROUND) {
            // The map's coast and the blocks' differ by some blocks: start a little out.
            int s = 24;
            while (s < FETCH && place.farSea(x + (int) (s * d[0]), z + (int) (s * d[1]))) s += s < 120 ? 16 : 40;
            sum += s == 24 ? 0 : Math.min(1, (double) s / FETCH);
        }
        return sum / AROUND.length;
    }

    /**
     * Open water that sends waves here, also round a corner: waves turn toward the shallows round a headland and strike its
     * sides, and run up a cove to its head. So the view counts from any water in a straight line from the block, less the further it is.
     */
    double waves(int x, int z) {
        double best = open(x, z);
        for (double[] d : AROUND) for (int s = 8; s <= BEND; s += 4) {
            int px = x + (int) Math.round(s * d[0]), pz = z + (int) Math.round(s * d[1]);
            if (place.ground(px, pz) != 0) break;
            if (s % 16 == 0) best = Math.max(best, offshore(px, pz) * (1 - BEND_LOSS * s / BEND));
        }
        return best;
    }

    /** How far waves are followed round a corner (blocks), and the share they lose over that. */
    static final int BEND = 48;
    static final double BEND_LOSS = 0.3;
    private final Map<Long, Double> offshore = new HashMap<>();

    /** {@link #open} on a grid of 16 blocks: it changes slowly out on the water, and many blocks ask for the same water. */
    private double offshore(int x, int z) {
        int i = Math.floorDiv(x, 16), j = Math.floorDiv(z, 16);
        if (offshore.size() > 20_000) offshore.clear();
        return offshore.computeIfAbsent(((long) i << 32) ^ (j & 0xffffffffL), k -> open(i * 16 + 8, j * 16 + 8));
    }

    /** How easily the rock opens here, 0..1: along cracks in massive rock; in beds along a soft layer, most where a crack crosses it. */
    double weak(int x, int z) {
        double crack = crack(x, z);
        double bed = Grid.smoothstep(0, 0.6, place.bedStep(x, z));
        return place.massive(x, z) ? Math.max(crack, bed * (0.2 + 0.8 * crack)) : bed * (0.2 + 0.8 * crack);
    }

    /**
     * Cracks in the rock, 0..1: two sets of long, gently bending lines that cross at 70 degrees, unevenly spaced. Most are
     * tight; a few are open, and each closes and opens again along its length.
     */
    double crack(int x, int z) {
        double wx = x + CRACK_BEND * noise.noise(x / 340.0 + 500, z / 340.0), wz = z + CRACK_BEND * noise.noise(x / 340.0, z / 340.0 - 500);
        double u = wx * cos + wz * sin, v = wz * cos - wx * sin;
        return Math.max(set(u, v, 1), set(u * 0.342 + v * 0.940, v * 0.342 - u * 0.940, 2));
    }

    /** Which way the cracks run that lie nearest to a direction (radians): a rib between two of them runs so too. */
    double crackWay(double way) {
        double first = Math.atan2(sin, cos) + Math.PI / 2, best = 0, off = 9;
        for (int k = 0; k < 4; k++) {
            double a = first + (k % 2) * Math.toRadians(70) + (k / 2) * Math.PI, o = Math.abs(Math.IEEEremainder(a - way, 2 * Math.PI));
            if (o < off) { off = o; best = a; }
        }
        return best;
    }

    private double set(double across, double along, int id) {
        double best = 0;
        int k0 = (int) Math.floor(across / CRACK_SPACING);
        for (int k = k0 - 1; k <= k0 + 1; k++) {
            double d = Math.abs(across - (k + 0.1 + 0.8 * Simplex.hash01(seed, k, 71210 + id)) * CRACK_SPACING);
            if (d >= CRACK_HALF) continue;
            double r = Simplex.hash01(seed, k, 71220 + id);
            double open = r * r * Grid.smoothstep(-0.4, 0.4, noise.noise(along / 190.0 + 37.7 * k, 91.3 * id + 0.5));
            best = Math.max(best, open * (1 - d / CRACK_HALF * d / CRACK_HALF));
        }
        return best;
    }

    /** The real terrain. Ground is worked out for every second block, when asked for, and kept in tiles. */
    private static final class Terrain implements Place {
        private static final int TILE = 32, STEP = 2, M = TILE / STEP, KEEP = 512, AHEAD = 48;
        private static final short UNKNOWN = Short.MIN_VALUE;
        private final ColumnSampler owner, probe;
        private final RockField rocks;
        private final Map<Long, short[]> tiles = new HashMap<>();
        private final ColumnSampler.Column c = new ColumnSampler.Column();
        /** Square the probe has its rivers for. */
        private int rx0 = 1, rz0, rx1, rz1;

        Terrain(ColumnSampler owner) {
            this.owner = owner;
            probe = new ColumnSampler(owner.rm);
            probe.coves = owner.coves;
            rocks = new RockField(owner.rm.noise());
        }

        @Override public int ground(int x, int z) {
            int tx = Math.floorDiv(x, TILE), tz = Math.floorDiv(z, TILE);
            long key = ((long) tx << 32) ^ (tz & 0xffffffffL);
            short[] t = tiles.get(key);
            if (t == null) {
                if (tiles.size() >= KEEP) tiles.clear();
                tiles.put(key, t = new short[M * M]);
                Arrays.fill(t, UNKNOWN);
            }
            int i = Math.floorMod(x, TILE) / STEP, j = Math.floorMod(z, TILE) / STEP;
            short g = t[j * M + i];
            if (g == UNKNOWN) {
                sample(tx * TILE + i * STEP, tz * TILE + j * STEP);
                boolean sea = c.surfaceY < ColumnSampler.SEA_TOP && c.waterTop == ColumnSampler.SEA_TOP && !c.river && !c.lake;
                t[j * M + i] = g = (short) (sea ? 0 : Math.max(c.surfaceY, c.waterTop));
            }
            return g;
        }

        private void sample(int x, int z) {
            if (rx0 > rx1 || x < rx0 || x > rx1 || z < rz0 || z > rz1) {
                int tx = Math.floorDiv(x, TILE) * TILE, tz = Math.floorDiv(z, TILE) * TILE;
                rx0 = tx - AHEAD; rz0 = tz - AHEAD; rx1 = tx + TILE + AHEAD; rz1 = tz + TILE + AHEAD;
                probe.prepareRivers(rx0, rz0, rx1, rz1);
            }
            probe.sampleCore(x, z, c);
        }

        boolean waterNear(int x, int z, double reach) {
            sample(x, z);
            return c.nearLake || c.lake || c.river || probe.riverDistance() < reach;
        }

        @Override public boolean farSea(int x, int z) { return owner.bareGround(x, z) <= 0; }

        @Override public double exposure(int x, int z) { return owner.exposure(x, z); }

        @Override public double hardness(int x, int z) {
            rocks.column(x, z);
            return Math.min(rocks.hardness(0), rocks.hardness(OPENING + ROOF));
        }

        @Override public boolean massive(int x, int z) {
            rocks.column(x, z);
            int r = rocks.rock(ColumnSampler.SEA_TOP + 1);
            return r == RockField.BASEMENT || r == RockField.VOLCANIC;
        }

        @Override public double bedStep(int x, int z) {
            rocks.column(x, z);
            int y = ColumnSampler.SEA_TOP, at = Overhangs.contact(rocks, y - 1, y + OPENING, y + 3);
            return at == Integer.MIN_VALUE ? 0 : rocks.undercut(at);
        }
    }
}
