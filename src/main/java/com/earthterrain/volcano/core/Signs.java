package com.earthterrain.volcano.core;

import com.earthterrain.gen.core.Grid;
import com.earthterrain.volcano.core.EruptionClock.Eruption;
import com.earthterrain.volcano.core.EruptionClock.Stage;

/**
 * What can be seen and felt of a volcano at a moment, each 0..1: how much smoke, how dark it is (steam is pale, ash dark), how hard it rumbles, and
 * {@link Restless how near the magma is}, from which the others follow until the outbreak. Only that jumps.
 */
public record Signs(double smoke, double dark, double rumble, double restless) {
    public static final Signs NONE = new Signs(0, 0, 0, 0);

    public boolean none() {
        return smoke <= 0 && rumble <= 0 && restless <= 0;
    }

    public static Signs of(Eruption e, double day) {
        return of(e, day, 0);
    }

    /** @param push {@link EruptionClock#push}: magma on its way before the smoke, or stuck */
    public static Signs of(Eruption e, double day, double push) {
        Stage stage = e == null ? Stage.QUIET : e.stage(day);
        if (stage == Stage.ERUPTION) {
            double t = Restless.share(day, e.start(), e.end());
            return new Signs(1 - 0.5 * t * t, 1 - 0.4 * t, 1 - 0.5 * t, 1);
        }
        if (stage == Stage.COOLING) {
            double t = Restless.share(day, e.end(), e.cold());
            return new Signs(0.5 * (1 - t), 0.6 * (1 - t), 0.5 * Math.max(0, 1 - 3 * t), 1 - t);
        }
        return before(Math.max(push, Restless.of(e, day)));
    }

    /** The warnings: quakes from the first stirring on, then pale steam, ash last. */
    static Signs before(double r) {
        if (r <= 0) return NONE;
        double smoke = r < Restless.STEAMS ? 0 : r < Restless.BLASTS ? along(r, Restless.STEAMS, Restless.BLASTS, 0, 0.12)
                : r < Restless.ASH ? along(r, Restless.BLASTS, Restless.ASH, 0.12, 0.3) : along(r, Restless.ASH, 1, 0.3, 0.5);
        double dark = r < Restless.ASH ? 0.05 : along(r, Restless.ASH, 1, 0.05, 0.55);
        double rumble = r < Restless.BLASTS ? along(r, 0, Restless.BLASTS, 0.004, 0.1) : r < Restless.ASH ? along(r, Restless.BLASTS, Restless.ASH, 0.1, 0.25)
                : along(r, Restless.ASH, 1, 0.25, 0.7);
        return new Signs(smoke, dark, rumble, r);
    }

    private static double along(double r, double from, double to, double a, double b) {
        return Grid.lerp(a, b, (r - from) / (to - from));
    }
}
