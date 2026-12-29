package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.Falls;
import com.earthterrain.gen.core.Grid;
import com.earthterrain.gen.core.RockField;
import com.earthterrain.gen.core.Rocks;
import com.earthterrain.gen.core.Simplex;

/**
 * The rock round a waterfall, worn by it (G1.9.15.2.8). {@link ColumnSampler} draws a fall as the ground above it and the
 * ground below it, meeting in one sheer face. Here the face gets its shape. For every height between the two grounds
 * {@link #out} says how far the rock stands forward of that face or has worn back from it:
 * <ul>
 *   <li>hard layers ({@link RockField#blockHardness}, the ones the blocks show) stand out as ledges, soft ones are worn back;
 *       rock without layers breaks along joints into blocks;</li>
 *   <li>buttresses stand forward beside the water, and the face leans back towards its rim, which is worn round;</li>
 *   <li>what fell off lies against the foot as rubble, higher under a taller face, with single blocks round the pool.</li>
 * </ul>
 * A hard layer reaches out over a much softer one: air under it, as under {@link Overhangs}. Which places stand forward is
 * read along the face, not across it, so rock further out always has rock behind it.
 * All of it grows with the height of the face at that place, so it fades out by itself where the two grounds meet at the sides.
 * Nothing is moved where the water runs or right beside it: the fall stays one straight drop and no bank is opened.
 */
final class FallRocks {
    /** Tools and tests switch it off to compare. */
    static volatile boolean ENABLED = true;

    /** Farthest (blocks) from the plain face that rock stands forward or is worn back. */
    static final double FORWARD = 13, BACK = 8;
    /** Distance from the edge of the water above within which its bank is left alone, and from which the rock is fully worn. */
    static final double BANK = 2, FREE = 6;

    private final Simplex noise;
    private final long seed;

    FallRocks(Simplex noise, long seed) {
        this.noise = noise;
        this.seed = seed;
    }

    /** Whether the face can reach a column this far downstream of the plain one. */
    static boolean reaches(double beyond) {
        return beyond < FORWARD && beyond > -BACK;
    }

    /** Mean width of the blocks the joints cut, and how nearly a block's whole width follows its middle. */
    private static final int JOINT = 4;
    private static final double WHOLE = 0.8;
    /** Middle of the joint block a column belongs to, and that block's own random number. */
    private double sx, sz, own, own2;

    private void site(double x, double z) {
        int i0 = (int) Math.floor(x / JOINT), j0 = (int) Math.floor(z / JOINT);
        double least = Double.MAX_VALUE;
        for (int j = j0 - 1; j <= j0 + 1; j++) for (int i = i0 - 1; i <= i0 + 1; i++) {
            double px = JOINT * (i + Simplex.hash01(seed ^ 0xFA01, i, j)), pz = JOINT * (j + Simplex.hash01(seed ^ 0xFA02, i, j));
            double d = Math.abs(px - x) + Math.abs(pz - z);
            if (d >= least) continue;
            least = d; sx = px; sz = pz; own = Simplex.hash01(seed ^ 0xFA03, i, j); own2 = Simplex.hash01(seed ^ 0xFA04, i, j);
        }
    }

    private double drop, free, buttress, joint, rim, shelf, mean;
    private int lo;

    /**
     * Shapes a column.
     *
     * @param beyond distance downstream of the plain face (negative: above it)
     * @param lo     top of the ground or water below the fall in this column, {@code hi} of the ground above it
     * @param edge   distance from the edge of the water above the fall
     * @param rocks  set to this column
     * @return the new top of the ground, from lo to hi; {@link #rubble} says whether it is loose rock
     */
    int top(int x, int z, Falls.Fall f, double beyond, int lo, int hi, double edge, RockField rocks) {
        rubble = false;
        this.lo = lo;
        drop = hi - lo;
        free = Grid.smoothstep(BANK, FREE, edge);
        if (drop < 2 || free == 0) return beyond > 0 ? lo : hi;
        double face = face(x, z, f, beyond);
        mean = 0;
        for (int y = lo + 1; y <= hi; y++) mean += rocks.blockHardness(y);
        mean /= drop;
        int top = lo;
        for (int y = hi; y > lo && top == lo; y--) if (face < out(y, rocks)) top = y;
        double heap = heap(x, z, beyond);
        if (lo + heap > top) {
            top = Math.min(hi, lo + (int) Math.round(heap));
            rubble = top > lo;
        }
        roof = floor = Integer.MIN_VALUE;
        if (rubble || free < 1 || top <= lo) return top;
        // The lowest height from which rock reaches up to the top without a break, and the rock under the air below it.
        int y = top;
        while (y > lo + 1 && face < out(y - 1, rocks)) y--;
        int below = Math.max(lo, lo + (int) Math.round(heap)), k = y - 1;
        while (k > below && face >= out(k, rocks)) k--;
        k = Math.max(k, below);
        if (top - y >= 1 && y - k > 2 && held(x, z, f, beyond, (top + y) / 2, k + 1, rocks)) { roof = y; floor = k; }
        return top;
    }

    /** Sets what the block of rock at a place is like; returns how far downstream of the plain face it counts as lying. */
    private double face(double x, double z, Falls.Fall f, double beyond) {
        // Joints cut the rock into blocks a few wide, which stand or have gone as a whole.
        site(x + 0.5, z + 0.5);
        double size = Math.min(1, drop / 7), at = f.beyond(sx, sz);
        sx -= at * f.ux(); sz -= at * f.uz();
        buttress = size * (2 + Math.min(3, 0.12 * drop)) * noise.noise(sx / 11 + 310, sz / 11 - 77);
        joint = 2.4 * size * (own - 0.5);
        rim = size * (2.5 + 2 * noise.noise(sx / 9 - 50, sz / 9 + 21));
        shelf = 0.25 + 0.5 * own2;
        return beyond + WHOLE * (at - f.beyond(x + 0.5, z + 0.5));
    }

    /**
     * Whether a ledge at height y hangs on the face: going back from it block by block there is rock at that height, until
     * there is rock under it too (at height {@code under}). Where not, the hollow is left filled.
     */
    private boolean held(int x, int z, Falls.Fall f, double beyond, int y, int under, RockField rocks) {
        double px = x, pz = z, back = beyond - f.beyond(x + 0.5, z + 0.5);
        for (int k = 0; k < 8; k++) {
            // One block at a time, along x or z.
            double ox = x - (k + 1) * f.ux(), oz = z - (k + 1) * f.uz();
            for (int way = 0; way < 2; way++) {
                double nx = way == 0 ? Math.round(ox) : px, nz = way == 0 ? pz : Math.round(oz);
                if (nx == px && nz == pz) continue;
                px = nx; pz = nz;
                double at = face(px, pz, f, f.beyond(px + 0.5, pz + 0.5) + back) + 0.5;
                if (at >= out(y, rocks)) return false;
                if (at < out(under, rocks)) return true;
            }
        }
        return false;
    }

    boolean rubble;
    /** Lowest block of a ledge over open air and the ground under it, or MIN_VALUE for none. */
    int roof, floor;

    /** Whether {@link #gorge} last found bare rock. */
    boolean bare;

    /** How far the rock at height y stands forward of the plain face; negative: worn back. */
    private double out(int y, RockField rocks) {
        double t = (y - lo) / drop;
        double beds = 6 * Grid.clamp(rocks.blockHardness(y) - mean, -0.5, 0.5) * Math.min(1, drop / 7);
        // Each block has broken off at a height of its own; under it the rock still stands.
        double lean = Math.min(6, 0.35 * drop) * (0.7 - t) + (t < shelf ? 1 : -1) * Math.min(1.8, 0.13 * drop);
        return Grid.clamp(free * (lean + buttress + joint + beds - rim * Grid.smoothstep(0.65, 1, t)), -BACK, FORWARD);
    }

    /** Height of the rubble against the face, and of single blocks that rolled a little further. */
    private double heap(int x, int z, double beyond) {
        if (beyond < 0) return 0;
        double most = Math.min(9, 0.36 * drop) * (0.6 + 0.6 * noise.noise(x / 13.0 + 90, z / 13.0 + 140));
        double h = most - 0.85 * beyond + 1.2 * (Simplex.hash01(seed ^ 0xB10C, x >> 1, z >> 1) - 0.5);
        return Math.max(free * h, free < 0.9 ? 0 : block(x, z, Math.min(2.6, 0.8 + 0.09 * drop)));
    }

    /** A fallen block, in some cells of a grid: top above the ground at a column, 0 for none. */
    double block(int x, int z, double big) {
        int c = 7, i0 = Math.floorDiv(x, c), j0 = Math.floorDiv(z, c);
        double best = 0;
        for (int j = j0 - 1; j <= j0 + 1; j++) for (int i = i0 - 1; i <= i0 + 1; i++) {
            if (Simplex.hash01(seed ^ 0xFA12, i, j) > 0.45) continue;
            double r = big * (0.55 + 0.45 * Simplex.hash01(seed ^ 0xFA13, i, j));
            double dx = x + 0.5 - (i + Simplex.hash01(seed ^ 0xFA14, i, j)) * c, dz = z + 0.5 - (j + Simplex.hash01(seed ^ 0xFA15, i, j)) * c;
            double turn = 1.57 * Simplex.hash01(seed ^ 0xFA16, i, j), u = Math.abs(dx * Math.cos(turn) + dz * Math.sin(turn)), v = Math.abs(dz * Math.cos(turn) - dx * Math.sin(turn));
            double d = Math.max(Math.max(u, 1.25 * v), 0.72 * (u + v)) / r;
            if (d < 1) best = Math.max(best, Math.max(1, r * (1.5 - 0.6 * d)));
        }
        return best;
    }

    /** Loose rock: cobble and stone, mossy in damp forests. */
    static Rocks.Stone stone(long seed, int x, int y, int z, boolean damp) {
        double h = Simplex.hash01(seed ^ 0xFA18 + y * 31L, x >> 1, z >> 1);
        return h < 0.3 ? Rocks.Stone.STONE : h < 0.45 ? Rocks.Stone.ANDESITE : damp && h > 0.65 ? Rocks.Stone.MOSSY_COBBLESTONE : Rocks.Stone.COBBLESTONE;
    }

    /**
     * How far (blocks) the side of the gorge below a fall is raised or lowered: broken ledges in the rock the stream has just laid bare.
     *
     * @param h    the smooth side there, above the sea
     * @param edge distance from the water
     */
    double gorge(int x, int z, Falls.Fall f, double beyond, double h, double edge, RockField rocks) {
        double drop = f.top() - f.foot();
        double near = 1 - Grid.smoothstep(0.5 * drop + 4, 1.5 * drop + 12, beyond);
        double s = near * Grid.smoothstep(2, 7, edge) * (1 - Grid.smoothstep(drop, 1.6 * drop + 4, h - f.foot())) * Math.min(1, drop / 12);
        if (s <= 0) return 0;
        site(x + 0.5, z + 0.5);
        double bed = rocks.blockHardness(63 + (int) Math.floor(h)) - rocks.hardness(h);
        double add = 2.4 * noise.noise(sx / 14 - 200, sz / 14 + 33) + 2 * Grid.clamp(bed, -0.4, 0.4) + 1.2 * (own - 0.5) - 0.5;
        // Rock comes through the soil in patches: the rest of the side stays as it was, a little uneven.
        bare = s * add > 0.7;
        return bare ? 1.4 * s * add : 0.4 * s * add;
    }
}
