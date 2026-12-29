package com.earthterrain.volcano.core;

import com.earthterrain.gen.core.Volcanoes.Volcano;

/**
 * Whether a volcano can still erupt (G4.1.1). It follows the age the ground shows: smooth cones with an open crater are active,
 * cones cut by gullies are dead.
 */
public enum Activity {
    /** Erupts now and then. */
    ACTIVE,
    /** Worn a little; erupts, but far more rarely. */
    SLEEPING,
    /** Never erupts again. */
    DEAD;

    /** Ages at which a volcano falls asleep (from here on streams cut it as fast as other land) and dies. */
    public static final double SLEEPS = 0.35, DIES = 0.6;

    public static Activity of(Volcano v) {
        if (v.flat() || v.age() >= DIES) return DEAD; // the sea planed it off long ago, or gullies cut it
        return v.age() < SLEEPS ? ACTIVE : SLEEPING;
    }
}
