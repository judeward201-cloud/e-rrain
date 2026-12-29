package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.Falls;
import com.earthterrain.gen.core.GiantFalls;
import com.earthterrain.gen.core.Grid;
import com.earthterrain.gen.core.Simplex;

/**
 * The ground round a giant fall (G1.9.15.2.5) in blocks. The region maps have 32-block cells, so they blur the step of 40 to 70 blocks at its face; here
 * the ground above the lip is level with its river again. On one side of the gorge the wall has slumped to a slope a player can walk up,
 * {@link GiantFalls#PATH} per block, from the pool to an old river terrace level with the lip: the face runs out along it. The other side
 * stays a wall.
 */
final class GiantGround {
    private GiantGround() {}

    /** Rise per block of the terrace beside the river above the fall, and of the ground outside the slope and the terrace. */
    private static final double TERRACE = 0.05, OUTSIDE = 0.75;

    /**
     * The ground at a dry column.
     *
     * @param beyond distance downstream of the face (negative: above it)
     * @param h      the ground without this
     * @param bank   ground flush with the river's water on this side of the face
     * @param level  the same, but with the water's level not rounded down to a block
     * @param edge   distance from that river's edge
     */
    static double shape(Falls.Fall f, double px, double pz, double beyond, double h, double bank, double level, double edge, Simplex noise) {
        GiantFalls.Face g = f.giant();
        double along = g.along(px, pz), across = g.across(px, pz), lip = Math.floor(f.top()) - 1, drop = f.top() - f.foot();
        double run = drop / GiantFalls.PATH;
        // Low swells, so neither the slope nor the terrace is a plane; none right beside the water.
        double swell = (2.2 * noise.noise(px / 34 + 70, pz / 34 - 15) + 0.8 * noise.noise(px / 13 - 31, pz / 13 + 8)) * Grid.smoothstep(2, 16, edge);
        double terrace = lip + 1 + Math.max(0, swell) + TERRACE * edge + OUTSIDE * Math.max(0, edge - run - 24);
        if (beyond <= 0) {
            // Away from the water the river's level counts unrounded, with the swells on it: rounded it gave flat steps with ruler-straight edges.
            double base = bank + (Math.max(bank, level) - bank) * Grid.smoothstep(2, 16, edge);
            double up = Math.max(0, swell + 1.2 * Grid.smoothstep(2, 16, edge));
            terrace = Math.max(terrace, base + up + TERRACE * edge);
            // Upstream the terrace runs out into the hill in a slow curve from a winding line, not a straight ramp.
            double far = Math.max(0, -along - 62 - 22 * noise.noise(px / 45 - 210, pz / 45 + 130));
            if (across > 0) h = Math.min(h, terrace + Math.min(0.12 * far + far * far / 90, OUTSIDE * far));
            // The blurred map lies too low near the face: level ground, running out where the map has its own height again.
            double out = Math.hypot(Math.max(0, -along - 60), Math.max(0, Math.abs(across) - f.halfWidth() - run));
            return Math.max(h, Math.max(lip, bank) + Math.max(0, swell) + (across > 0 ? TERRACE * edge * 0.5 : 0) - 0.4 * out);
        }
        if (across <= 0) return h;
        double slope = Math.min(bank + GiantFalls.PATH * edge + swell, terrace);
        double past = Math.max(0, along - 1.15 * run);
        h = Math.min(h, slope + OUTSIDE * past);
        return Math.max(h, slope - 1 - OUTSIDE * Math.max(past, Math.max(0, edge - run - 30)));
    }
}
