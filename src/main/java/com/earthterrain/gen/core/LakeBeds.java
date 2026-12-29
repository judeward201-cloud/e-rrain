package com.earthterrain.gen.core;

/**
 * How deep a lake is by its width (G1.9.32). Erosion silts hollows up, so lakes 450 blocks wide were 1-5 deep. The bed is
 * lowered by the distance to the nearest ground that is no lake: shallow margins, then a gradual slope, so wide lakes get
 * deep in their middle and ponds stay as they are. Only the drawn bed changes: not the maps, levels, shores or biomes.
 */
public final class LakeBeds {
    private LakeBeds() {}

    /** Debug switch for comparisons. */
    public static volatile boolean ENABLED = true;
    /** Blocks from the centre of the nearest cell that is no lake to where the bed starts to fall (the drawn shore lies in this band). */
    static final double MARGIN = 20;
    /** Deepest bed, how fast it is approached, and the width of the shallow edge where the slope builds up (blocks). */
    static final double DEEPEST = 45, REACH = 260, EDGE = 20;
    /** Cells searched for the shore; further out the bed is almost level. */
    static final int SEARCH = 24;
    /** Most blocks the bed is lowered per block the ground lies under the shoreline: islands and shoals keep gentle shores. */
    static final double SHOAL = 3;

    /** Most blocks per block the bed is lowered away from a river that crosses or passes the lake at another level. */
    public static final double SIDE = 0.4;

    /** Is the map cell (global coordinates) a lake? */
    public interface Cells {
        boolean lake(int gi, int gj);
    }

    /** Blocks from a lake cell to the nearest cell that is no lake, centre to centre; 0 for such a cell itself. */
    public static float shore(Cells cells, int gi, int gj, int cellSize) {
        if (!cells.lake(gi, gj)) return 0;
        int best = SEARCH * SEARCH;
        for (int k = 1; k * k < best; k++) {
            for (int t = -k; t <= k; t++) {
                int d = k * k + t * t;
                if (d < best && (!cells.lake(gi + t, gj - k) || !cells.lake(gi + t, gj + k) || !cells.lake(gi - k, gj + t) || !cells.lake(gi + k, gj + t))) best = d;
            }
        }
        return (float) (Math.sqrt(best) * cellSize);
    }

    /** Depth of the bed this far from the shore ({@link #shore}). */
    public static double depth(double shore) {
        double t = shore - MARGIN;
        return t <= 0 ? 0 : DEEPEST * (1 - Math.exp(-t * t / (t + EDGE) / REACH));
    }

    /** New depth of a column that was {@code old} deep ({@code ground}: below the shoreline, 0 where it would be dry, without river channels, which can run through an island), at a distance from the shore; {@code rough} and {@code bays} are noise, -1 to 1. */
    public static double deepen(double old, double ground, double shore, double rough, double bays) {
        double d = depth(shore * (1 + 0.15 * bays)) * (1 + 0.2 * rough);
        d = Math.min(d, SHOAL * Math.max(0, ground));
        return Math.sqrt(old * old + d * d);
    }
}
