package com.earthterrain.volcano.core;

import com.earthterrain.gen.core.Grid;
import com.earthterrain.volcano.core.EruptionClock.Eruption;

/**
 * How near to the surface magma has come (G4.1.1.20, .22, .24): 0 deep down, 1 as it breaks out. Every warning follows from this one number, so they always come in
 * their real order: small quakes, steam, a crater lake that changes, dead trees, ash. If the pressure falls again ({@link Chamber#push}), they go back the same way.
 */
public final class Restless {
    /** From where on steam comes up, single blasts of steam, trees die, ash. */
    public static final double STEAMS = 0.3, BLASTS = 0.5, KILLS = 0.6, ASH = 0.8;
    /** Where the last push is when its eruption's {@link EruptionClock.Stage#SMOKE smoke} begins. */
    static final double SMOKES = 0.45;

    private Restless() {}

    /** Of an eruption at a day, or 0 before its smoke. */
    public static double of(Eruption e, double day) {
        if (e == null) return 0;
        return switch (e.stage(day)) {
            case QUIET -> 0;
            case SMOKE -> Grid.lerp(SMOKES, ASH, share(day, e.smoke(), e.rumbling()));
            case RUMBLING -> Grid.lerp(ASH, 1, share(day, e.rumbling(), e.start()));
            case ERUPTION -> 1;
            case COOLING -> 1 - share(day, e.end(), e.cold());
        };
    }

    static double share(double day, double from, double to) {
        return Grid.clamp((day - from) / (to - from), 0, 1);
    }

    // ---- the crater lake ----

    /** Most blocks a crater lake sinks. */
    public static final int SINKS = 3;

    /** Blocks the crater lake has sunk. */
    public static int sunk(double restless) {
        return restless >= 0.78 ? 3 : restless >= 0.65 ? 2 : restless >= 0.5 ? 1 : 0;
    }

    /** How much of the lake's own colour is gone, 0..1. */
    public static double cloudy(double restless) {
        return 0.9 * Grid.clamp((restless - 0.32) / 0.2, 0, 1);
    }

    /** The colour of a crater lake whose water would be {@code water}: mud stirred up makes it grey, then gas from below milky green. */
    public static int water(int water, double restless) {
        double c = cloudy(restless), green = Grid.clamp((restless - 0.52) / 0.2, 0, 1);
        int out = 0;
        for (int s = 16; s >= 0; s -= 8) {
            double to = Grid.lerp(0x8D9490 >> s & 255, 0xA5E6BE >> s & 255, green);
            out |= (int) Math.round(Grid.lerp(water >> s & 255, to, c)) << s;
        }
        return out;
    }

    /** How much steam lies on the lake, 0..1. */
    public static double lakeSteam(double restless) {
        return Grid.clamp((restless - STEAMS) / 0.45, 0, 1);
    }

    // ---- trees ----

    /** Share of the leaves in a bad hollow that have died, 0..1. */
    public static double dead(double restless) {
        return Grid.clamp((restless - KILLS) / 0.3, 0, 1);
    }
}
