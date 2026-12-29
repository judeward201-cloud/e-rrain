package com.earthterrain.gen.core;

/**
 * Folded rock layers (G1.9.2). Every block has a bed level: its height plus how far the layers were pushed down there.
 * The rock is read from a fixed sequence of beds of uneven thickness at that level, so the layers stay whole sheets
 * that tilt and fold.
 * <ul>
 *   <li><b>Folds run along the ranges.</b> Their phase is the {@link RangeField} axis noise, whose contour lines follow
 *       the range, so no angle has to be blended and the folds bend with the range without seams.</li>
 *   <li>Fold height follows the local wavelength, so limbs dip about as steeply everywhere.</li>
 *   <li>Folds lean away from the range's axis: one limb is steeper than the other.</li>
 *   <li>Away from the ranges the folds flatten out to nearly level beds.</li>
 * </ul>
 * One instance per chunk (per-column state); results depend only on the seed and the position.
 * The plate stage (G1.9.10) can feed this by replacing {@link RangeField}.
 */
public final class Strata {
    public static final int STONE = 0, ANDESITE = 1, TUFF = 2, CALCITE = 3;

    /** {rock, thickness} from the bottom up, repeated. A bit over half is stone. */
    private static final int[][] BEDS = {
            {STONE, 16}, {ANDESITE, 9}, {STONE, 10}, {TUFF, 7}, {STONE, 8}, {CALCITE, 4}, {STONE, 14},
            {ANDESITE, 13}, {TUFF, 5}, {STONE, 10}, {CALCITE, 4}, {TUFF, 8}, {ANDESITE, 9}, {STONE, 12}};
    private static final byte[] ROCK;

    static {
        int total = 0;
        for (int[] b : BEDS) total += b[1];
        ROCK = new byte[total];
        int k = 0;
        for (int[] b : BEDS) for (int i = 0; i < b[1]; i++) ROCK[k++] = (byte) b[0];
    }

    /** Folds per unit of axis noise: typical wavelength a few hundred blocks. */
    static final double FOLDS = 26;
    /** Steepest limb as rise over run before leaning (1 = 45 degrees), and the tallest fold (half height, blocks). */
    static final double LIMB = 1.0, MAX_AMP = 80;
    /** How far fold planes lean from upright. LIMB * LEAN must stay below 1 or beds would cross themselves. */
    static final double LEAN = 0.5;
    /** Share of the folding left far from any range. */
    static final double FLAT = 0.12;
    /** The range fields are smooth over kilometres: read them on a world-aligned lattice and interpolate. */
    private static final int CELL = RockField.LATTICE;
    private static final int NODE = 4;

    private final WorldNoise wn;
    private final Lattice lattice = new Lattice(CELL, NODE, this::node);
    private final double[] v = new double[NODE];

    // Per-column state.
    private double phase, perBlock, amp, shift;

    public Strata(WorldNoise wn) {
        this.wn = wn;
    }

    /** {axis noise, its gradient per block, fold strength 0..1, lean -1..1}. */
    private void node(int x, int z, double[] out) {
        double[] p = RangeField.beltCoords(wn, x, z), px = RangeField.beltCoords(wn, x + 32, z), pz = RangeField.beltCoords(wn, x, z + 32);
        double n = RangeField.axisNoise(wn, p[0], p[1]);
        double gx = RangeField.axisNoise(wn, px[0], px[1]) - n, gz = RangeField.axisNoise(wn, pz[0], pz[1]) - n;
        out[0] = n;
        out[1] = Math.sqrt(gx * gx + gz * gz) / 32;
        out[2] = FLAT + (1 - FLAT) * Grid.smoothstep(0, 0.4, RangeField.at(wn, p[0], p[1]).foothill());
        out[3] = Math.max(-1, Math.min(1, n / 0.08));
    }

    /** As {@link #columnAt} from values already known: the axis noise here and 32 blocks east and south, and the belt's foothill. */
    void columnFrom(int x, int z, double n, double nx, double nz, double foothill) {
        double gx = nx - n, gz = nz - n;
        set(x, z, n, Math.sqrt(gx * gx + gz * gz) / 32, FLAT + (1 - FLAT) * Grid.smoothstep(0, 0.4, foothill), Math.max(-1, Math.min(1, n / 0.08)));
    }

    /** Sets the column the next {@link #rock} calls are for. */
    public void column(int x, int z) {
        lattice.at(x, z, v);
        set(x, z, v[0], v[1], v[2], v[3]);
    }

    /** As {@link #column} for a single column (a map cell): no lattice. */
    void columnAt(int x, int z) {
        node(x, z, v);
        set(x, z, v[0], v[1], v[2], v[3]);
    }

    private void set(int x, int z, double axis, double grad, double strength, double lean) {
        double k = 2 * Math.PI * FOLDS * grad; // radians per block across the range
        amp = strength * LIMB / Math.max(k, LIMB / MAX_AMP);
        // Fold spacing wanders, also along the range, so folds start, merge and die out.
        phase = 2 * Math.PI * FOLDS * axis + 2.2 * wn.strata.noise(x / 1100.0, z / 1100.0);
        // Upright where amp is capped: there k is small, so amp * perBlock stays below LIMB * LEAN.
        perBlock = k * LEAN * lean;
        // The whole stack tilts over a few km, small folds ride on the big ones, and beds are a little uneven.
        shift = strength * (110 * wn.strata.noise(x / 1900.0 + 40, z / 1900.0) + 0.16 * amp * Math.sin(phase * 4.3 + 1))
                + 10 * wn.strata.noise(x / 420.0, z / 420.0 + 90) + 1.5 * wn.strata.noise(x / 31.0, z / 31.0);
    }

    /** The current column's values, to come back to it with {@link #load} without working them out again. */
    void save(double[] buf, int at) {
        buf[at] = phase; buf[at + 1] = perBlock; buf[at + 2] = amp; buf[at + 3] = shift;
    }

    void load(double[] buf, int at) {
        phase = buf[at]; perBlock = buf[at + 1]; amp = buf[at + 2]; shift = buf[at + 3];
    }

    /** Level of the block at height y in the unfolded stack of beds; always rises with y. */
    public double level(double y) {
        return y + shift + amp * Math.sin(phase + perBlock * y);
    }

    /** Rock index of the block at height y in the current column. */
    public int rock(int y) {
        return layer(level(y));
    }

    /** Rock index of the layer at a bed level. */
    static int layer(double level) {
        return ROCK[Math.floorMod((int) Math.floor(level), ROCK.length)];
    }
}
