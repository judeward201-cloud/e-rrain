package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.Grid;
import com.earthterrain.gen.core.RockField;
import com.earthterrain.gen.core.Simplex;

/**
 * White chalk cliffs on a few open coasts (G1.7.2.1.11, user 2026-12-23: "sea cliff seen in places like old harry"). Chalk is soft, but whole: it has no weak layers, so the
 * waves cut it back as a sheer wall from top to bottom, and the downs behind end at the brink. So here the land beside the sea keeps the height of a level old
 * surface right up to the edge, where the map's 32-block cells have a low slope.
 *
 * <p>Wherever the bed at the waterline is chalk, more of it lies above, and the open sea strikes it: that is well under 1 % of all shore, in a few stretches of some hundred
 * blocks. Where the bed dips the cliffs get lower with its top and end. Joints cut it into small coves one after another ({@link Coves}); what is left further out is a
 * headland, blocks and stacks ({@link ChalkHeads}). The region maps don't change; {@link ColumnSampler} keeps it off rivers, lakes and deltas as it does {@link SeaCliffs}.
 */
final class ChalkCoast {
    private ChalkCoast() {}

    /** Tools and tests switch it off to compare. */
    static volatile boolean ENABLED = true;

    /** Lowest and highest top of the cliffs over the sea (blocks). */
    static final double LOW = 28, HIGH = 46;
    /** Chalk under the waterline from which the cliff rises, and from which it is whole; the same for chalk over it. */
    private static final double UNDER_LO = 0, UNDER_HI = 5, OVER_LO = 12, OVER_HI = 24;

    /**
     * Height over the sea of the level top here, before sea, rivers and lakes are looked at; 0 where there is no chalk cliff. {@code rocks} must stand at the
     * column; {@code buf} holds two values.
     */
    static double top(Simplex noise, RockField rocks, int x, int z, double[] buf) {
        double bare = rocks.chalk(0, buf);
        if (bare <= 0 || buf[0] <= UNDER_LO || buf[1] <= OVER_LO) return 0;
        double high = Grid.lerp(LOW, HIGH - 0.9, Grid.smoothstep(-0.6, 0.6, noise.noise(x / 700.0 + 340, z / 700.0 - 75)));
        // Never higher than the chalk itself, or another rock would show at the brink.
        high = Math.min(high, buf[1] - 3) + 0.9 * noise.noise(x / 45.0, z / 45.0 + 410);
        return high * bare * Grid.smoothstep(UNDER_LO, UNDER_HI, buf[0]) * Grid.smoothstep(OVER_LO, OVER_HI, buf[1]);
    }

    /**
     * Share of the height by the smooth ground {@code g} over the sea, on ground that rises {@code rise} per block: a sheer face two or three blocks wide, some two blocks
     * from the waterline. It goes by the distance, not the height: a flat shore has its cliff at the water too, not far behind it or nowhere.
     */
    static double face(double g, double rise) {
        double lo = Math.min(0.2, 2 * rise);
        return Grid.smoothstep(lo, lo + Grid.clamp(2.2 * rise, 0.01, 1.5), g);
    }

    /** How open the joints of the chalk are, 0 to 1: they stand closer and more evenly than the cracks of hard rock, so there is a weak place every few dozen blocks. */
    static double joint(Simplex noise, WaveWear wear, int x, int z) {
        return Grid.clamp(0.5 + 0.55 * noise.noise(x / 24.0 - 710, z / 24.0 + 130) + 0.4 * wear.crack(x, z), 0, 1);
    }
}
