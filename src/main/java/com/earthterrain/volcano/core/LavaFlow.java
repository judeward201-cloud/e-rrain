package com.earthterrain.volcano.core;

import com.earthterrain.gen.core.Simplex;
import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * The lava of one eruption running over the land (G4.1.1). It comes out in portions that each walk downhill from the vent over
 * the lava already there. Lava is stiff: on new ground a portion first lays a coat as thick as the lava is stiff, so it gets
 * used up at the front and the flow grows longer, and wider where portions wander. In a hollow it rises until it finds a way out.
 *
 * <p>Small streams it fills and crosses ({@link Ground#water}). On the bank of other water lava hardens into a low crust. Behind it the flow runs on beside the river; what finds no other way
 * spills over the crust and is lost in the water. Walls are never entered or buried. The result depends on vent, volume and ground only, not on
 * how the work is cut into steps.
 *
 * <p>Lava cools from its edges: a column is molten, then crusted, then rock, the sooner the nearer to the edge ({@link #heat}). Lava that runs over it
 * keeps it hot. The state can be written and read again, so a flow goes on after a restart.
 */
public final class LavaFlow {
    /** Coat of runny (shield) and stiff (steep) lava, blocks. */
    public static final int RUNNY = 2, STIFF = 4;
    /** Deepest lava over the ground (blocks); a flow shut in this deep ends. */
    static final int DEEPEST = 24;
    /** Blocks of lava in a portion. */
    static final int PORTION = 96;
    /** How strongly portions wander, blocks of height. */
    private static final double WANDER = 1.2;
    /** Blocks lost in the water where lava first touches it. */
    private static final int CHILL = 2;
    /** Blocks over its coat to which lava rises behind the crust of a bank before it spills into the water. */
    private static final int BANK = 3;
    /** Column visits a step may take for each block of its budget: a long walk over old lava lays nothing but costs time. */
    private static final int WALK = 64;
    /** Portions in a row that could lay nothing before the flow gives up. */
    private static final int STUCK = 32;
    /** Ticks a column at the edge stays molten; more for each block to the edge, up to {@link #INSIDE}, and for each block of depth, up to 8. It is crusted for twice as long again. */
    private static final int COOLS = 600, INWARD = 900, INSIDE = 3, THICK = 200;
    /** No lava is hot longer than this many ticks after the last that ran over it. */
    public static final int COLD = 3 * 13 * (COOLS + INSIDE * INWARD + 8 * THICK) / 10 + 1;
    /** What a column of lava looks like. */
    public static final int ROCK = 0, CRUST = 1, MOLTEN = 2;

    /** Gets each block as it is laid: always on top of the ground or of older lava of this flow. */
    public interface Sink {
        void lay(int x, int y, int z);
    }

    private static final int TILE = 16;
    private static final int[] DX = {1, 0, -1, 0, 1, -1, -1, 1}, DZ = {0, 1, 0, -1, 1, 1, -1, -1};

    /** Lava per column of a chunk. */
    private static final class Tile {
        final byte[] depth = new byte[TILE * TILE];
        /** Y of the ground under the lava; tick at which lava last came by. */
        final short[] base = new short[TILE * TILE];
        final int[] hot = new int[TILE * TILE];
        /** Touched water. */
        final java.util.BitSet quenched = new java.util.BitSet();
    }

    private final Ground ground;
    private final int ventX, ventZ, coat, volume;
    private final long seed;
    private final Map<Long, Tile> tiles = new HashMap<>();
    private long lastKey = Long.MIN_VALUE;
    private Tile last;

    private int left, laid, lost, portion, stuck;
    /** Tick of the step under way. */
    private int now;
    /** The portion on its way: where, what is left of it, columns it has been to. */
    private int px, pz, load;
    private final Set<Long> been = new HashSet<>();
    private boolean waiting, resting, ended, laidAny;

    public LavaFlow(Ground ground, int ventX, int ventZ, int volume, boolean runny, long seed) {
        this.ground = ground;
        this.ventX = ventX;
        this.ventZ = ventZ;
        this.volume = volume;
        this.coat = runny ? RUNNY : STIFF;
        this.seed = seed;
        left = volume;
    }

    /**
     * Lets lava run until {@code budget} blocks are laid, all that has come out ({@code out} blocks so far, see
     * {@link EruptionClock.Eruption#out}) is used, or the walk gets too long for one step. {@code now}: ticks since the eruption began. Returns the blocks laid.
     */
    public int step(int budget, int out, int now, Sink sink) {
        this.now = now;
        waiting = resting = false;
        int before = laid;
        long walk = (long) budget * WALK;
        while (!ended && laid - before < budget && walk-- > 0) {
            if (load == 0 && !next(out)) break;
            if (!move(sink)) break;
        }
        return laid - before;
    }

    /** Sends the next portion off from the vent, if enough lava has come out. */
    private boolean next(int out) {
        if (portion > 0) stuck = laidAny ? 0 : stuck + 1;
        if (left == 0 || stuck >= STUCK) { ended = true; return false; }
        int size = Math.min(PORTION, left);
        if (volume - left + size > Math.min(out, volume)) { portion = 0; resting = true; return false; }
        Ground.Kind k = kind(ventX, ventZ);
        if (k == Ground.Kind.UNKNOWN) { waiting = true; portion = 0; return false; }
        if (k != Ground.Kind.OPEN) { ended = true; return false; }
        load = size;
        left -= size;
        portion = (volume - left) / PORTION + 1;
        px = ventX;
        pz = ventZ;
        been.clear();
        laidAny = false;
        return true;
    }

    /** One block laid, or one column further. False: the land ahead is not loaded. */
    private boolean move(Sink sink) {
        // Before anything changes: all neighbours must be known, or the outcome would depend on what is loaded.
        for (int d = 0; d < 8; d++) if (kind(px + DX[d], pz + DZ[d]) == Ground.Kind.UNKNOWN) { waiting = true; return false; }
        int here = depth(px, pz), base = base(px, pz);
        if (here < coat) { lay(sink, base); return true; }
        tile(px, pz).hot[cell(px, pz)] = now;
        int top = base + here, best = -1;
        boolean spill = quenched(px, pz); // on a crust with nowhere to go but the water
        double most = Double.NEGATIVE_INFINITY;
        for (int d = 0; d < 8; d++) {
            int x = px + DX[d], z = pz + DZ[d];
            Ground.Kind k = kind(x, z);
            if (k == Ground.Kind.WALL) continue;
            // Not through the gap between two walls or two waters that touch at their corners.
            if (d > 3 && kind(x, pz) != Ground.Kind.OPEN && kind(px, z) != Ground.Kind.OPEN) continue;
            if (k == Ground.Kind.WATER) {
                if (d > 3 || quenched(px, pz)) continue;
                // The bank gets a crust, and a little lava breaks up in the water.
                tile(px, pz).quenched.set(cell(px, pz));
                int chilled = Math.min(CHILL, load);
                lost += chilled;
                load -= chilled;
                return true;
            }
            if (quenched(x, z)) {
                spill |= base(x, z) + depth(x, z) <= top;
                continue;
            }
            int to = base(x, z) + Math.max(coat, depth(x, z));
            if (to > top || been.contains(pack(x, z))) continue;
            double drop = (top - to) / (d > 3 ? Math.sqrt(2) : 1) + WANDER * Simplex.hash01(seed + portion, x, z);
            if (drop > most) { most = drop; best = d; }
        }
        been.add(pack(px, pz));
        if (best >= 0) {
            px += DX[best];
            pz += DZ[best];
            return true;
        }
        if (spill && (quenched(px, pz) || here >= coat + BANK)) { // over the crust into the water, rather than a heap on the bank
            lost += load;
            load = 0;
            laidAny = true; // it still runs
            return true;
        }
        // Nowhere new: it piles up here, and then beside it where the lava stands lower, so a pool rises level.
        if (here < DEEPEST) { lay(sink, base); top++; }
        int low = top;
        double luck = -1;
        for (int d = 0; d < 4; d++) {
            int x = px + DX[d], z = pz + DZ[d];
            if (kind(x, z) != Ground.Kind.OPEN || quenched(x, z)) continue;
            int to = base(x, z) + depth(x, z);
            double r = Simplex.hash01(seed + laid, x, z);
            if (to < low || to == low && to < top && r > luck) { low = to; luck = r; best = d; }
        }
        if (best >= 0) {
            px += DX[best];
            pz += DZ[best];
        } else if (here >= DEEPEST) {
            lost += load; // no room: it stays in the mountain
            load = 0;
        }
        return true;
    }

    private void lay(Sink sink, int base) {
        if (depth(px, pz) == 0) {
            // What hardens in a stream is gone, but one block runs on over it.
            int sunk = Math.min(ground.water(px, pz), load - 1);
            lost += sunk;
            load -= sunk;
        }
        Tile t = tile(px, pz);
        int c = cell(px, pz);
        t.base[c] = (short) base;
        t.depth[c]++;
        t.hot[c] = now;
        load--;
        laid++;
        laidAny = true;
        sink.lay(px, base + t.depth[c], pz);
    }

    private boolean quenched(int x, int z) {
        Tile t = known(x, z);
        return t != null && t.quenched.get(cell(x, z));
    }

    /** Blocks of lava on a column. */
    public int depth(int x, int z) {
        Tile t = known(x, z);
        return t == null ? 0 : t.depth[cell(x, z)];
    }

    /** The ground without lava; what lava lies on stays as it was when the first came. */
    private Ground.Kind kind(int x, int z) {
        return depth(x, z) > 0 ? Ground.Kind.OPEN : ground.kind(x, z);
    }

    private int base(int x, int z) {
        Tile t = known(x, z);
        int c = cell(x, z);
        return t != null && t.depth[c] > 0 ? t.base[c] : ground.height(x, z);
    }

    /** The ground under a column with lava turned out to be at another height, as when its land was not loaded yet. */
    public void rebase(int x, int z, int y) {
        Tile t = known(x, z);
        if (t != null && t.depth[cell(x, z)] > 0) t.base[cell(x, z)] = (short) y;
    }

    /** {@link #MOLTEN}, {@link #CRUST} or {@link #ROCK}: hard at once at water, else from the edge inward some time after the last lava came by. */
    public int heat(int x, int z, long now) {
        Tile t = known(x, z);
        int c = cell(x, z);
        if (t == null || t.depth[c] == 0 || t.quenched.get(c)) return ROCK;
        double age = (now - t.hot[c]) / (0.7 + 0.6 * Simplex.hash01(seed ^ 0x434F4F4CL, x, z));
        int depth = Math.min(8, t.depth[c]);
        if (age >= 3 * (COOLS + INSIDE * INWARD + depth * THICK)) return ROCK;
        int in = 0;
        while (in < INSIDE && depth(x + in + 1, z) > 0 && depth(x - in - 1, z) > 0 && depth(x, z + in + 1) > 0 && depth(x, z - in - 1) > 0) in++;
        double stays = COOLS + in * INWARD + depth * THICK;
        return age < stays ? MOLTEN : age < 3 * stays ? CRUST : ROCK;
    }

    /** The chunks with lava, by {@link PyroFlow#key}. */
    public Set<Long> chunks() {
        return tiles.keySet();
    }

    /** Forgets the lava of a chunk; only once {@link #ended}. */
    public void drop(long chunk) {
        tiles.remove(chunk);
        last = null;
        lastKey = Long.MIN_VALUE;
    }

    /** No more comes out of the mountain; what is out runs to its end. */
    public void stop() {
        left = 0;
    }

    public void write(DataOutput o) throws IOException {
        for (int v : new int[]{left, laid, lost, portion, stuck, px, pz, load, been.size()}) o.writeInt(v);
        for (long b : been) o.writeLong(b);
        o.writeBoolean(ended);
        o.writeBoolean(laidAny);
        o.writeInt(tiles.size());
        for (Map.Entry<Long, Tile> e : tiles.entrySet()) {
            Tile t = e.getValue();
            o.writeLong(e.getKey());
            for (int c = 0; c < t.depth.length; c++) {
                o.writeByte(t.quenched.get(c) ? -t.depth[c] : t.depth[c]);
                if (t.depth[c] == 0) continue;
                o.writeShort(t.base[c]);
                o.writeInt(t.hot[c]);
            }
        }
    }

    /** Puts back what {@link #write} wrote of a flow made with the same arguments. */
    public void read(DataInput in) throws IOException {
        left = in.readInt(); laid = in.readInt(); lost = in.readInt(); portion = in.readInt(); stuck = in.readInt();
        px = in.readInt(); pz = in.readInt(); load = in.readInt();
        been.clear();
        for (int n = in.readInt(); n > 0; n--) been.add(in.readLong());
        ended = in.readBoolean();
        laidAny = in.readBoolean();
        tiles.clear();
        last = null;
        lastKey = Long.MIN_VALUE;
        for (int n = in.readInt(); n > 0; n--) {
            Tile t = new Tile();
            tiles.put(in.readLong(), t);
            for (int c = 0; c < t.depth.length; c++) {
                int d = in.readByte();
                if (d == 0) continue;
                t.depth[c] = (byte) Math.abs(d);
                if (d < 0) t.quenched.set(c);
                t.base[c] = in.readShort();
                t.hot[c] = in.readInt();
            }
        }
    }

    /** Blocks laid so far; blocks lost in water or for want of room; blocks still in the mountain or on their way. */
    public int laid() { return laid; }
    public int lost() { return lost; }
    public int left() { return left + load; }

    /** Whether nothing more will come. */
    public boolean ended() { return ended; }

    /** Whether the last step stopped at land that is not loaded. */
    public boolean waiting() { return waiting; }

    /** Whether the last step used all that had come out by then, rather than its budget. */
    public boolean resting() { return resting; }

    private Tile known(int x, int z) {
        long key = PyroFlow.key(x >> 4, z >> 4);
        if (key != lastKey || last == null) { lastKey = key; last = tiles.get(key); }
        return last;
    }

    private Tile tile(int x, int z) {
        Tile t = known(x, z);
        if (t == null) tiles.put(lastKey, t = last = new Tile());
        return t;
    }

    private static int cell(int x, int z) {
        return (z & 15) * TILE + (x & 15);
    }

    private static long pack(int x, int z) {
        return (long) x << 32 | z & 0xFFFFFFFFL;
    }
}
