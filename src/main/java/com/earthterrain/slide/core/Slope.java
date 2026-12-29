package com.earthterrain.slide.core;

import com.earthterrain.gen.core.Grid;

/**
 * One map cell as a layer that may slide off its slope (G4.3.1): the usual sum of soil mechanics for a long even slope. What holds is roots and
 * clay ({@code sticks}) and friction; what pulls is the weight along the slope; water in the ground lifts part of the weight off the friction.
 *
 * @param kind   what would slide
 * @param thick  blocks of it, straight down
 * @param slope  rise per block of the plane it slides on
 * @param rub    friction (rise per block at which it just holds when dry and loose)
 * @param sticks cohesion over weight, in blocks: a wall this high would stand by it alone, more or less
 * @param wet    share of its thickness full of water in usual weather, 0..1
 * @param gather how many times as much water arrives here as falls on it: slopes drain into hollows
 * @param usual  mm of rain the ground holds in usual weather here
 * @param downX  which way it goes, unit vector
 */
public record Slope(Kind kind, double thick, double slope, double rub, double sticks, double wet, double gather, double usual, double downX, double downZ) {
    public enum Kind {
        /** Flat or bare: nothing there that could slide. */
        NONE,
        /** Soil and weathered rock on firmer rock. */
        SOIL,
        /** Loose ash of a volcano. */
        ASH,
        /** Whole beds of rock on a soft bed that dips the same way as the slope. */
        BEDS
    }

    static final Slope NOTHING = new Slope(Kind.NONE, 0, 0, 1, 1, 0, 1, 0, 0, 0);

    /** Weight of water against that of wet soil; share of the ground water can fill and leave again. */
    static final double WATER = 0.5, PORES = 0.12;
    /** How far the push must pass the one that just starts a slope moving before it comes down: shorter jolts only shift it a little. */
    static final double SHAKES_LOOSE = 2.6;

    /** Safety: what holds over what pulls. Under 1 it comes down. {@code push}: sideways push of a quake as a share of gravity. */
    public double safety(double wetNow, double push) {
        if (kind == Kind.NONE) return 99;
        double c2 = 1 / (1 + slope * slope), sc = slope * c2;
        double holds = sticks / thick + Math.max(0, c2 * (1 - WATER * wetNow) - push * sc) * rub;
        return holds / (sc + push * c2);
    }

    /** Stability in usual weather, as the spec counts it: under 0 it fails. */
    public double stability() {
        return safety(wet, 0) - 1;
    }

    /** Share of the thickness full of water when the ground holds this many mm of rain ({@link SoilWater}). */
    public double wetWith(double mm) {
        if (kind == Kind.NONE) return 0;
        return Grid.clamp(wet + (mm - usual) / 1000 * gather / (PORES * thick), 0, 1);
    }

    /** Whether it comes down with so much water in the ground and such a push. */
    public boolean fails(double mm, double push) {
        return kind != Kind.NONE && safety(wetWith(mm), push / SHAKES_LOOSE) < 1;
    }

    /** mm of rain on top of the usual that bring it down, or infinity if no rain can. */
    public double rainToFail() {
        if (kind == Kind.NONE || safety(1, 0) >= 1) return Double.POSITIVE_INFINITY;
        double lo = wet, hi = 1;
        for (int k = 0; k < 30; k++) {
            double mid = (lo + hi) / 2;
            if (safety(mid, 0) >= 1) lo = mid; else hi = mid;
        }
        return Math.max(0, hi - wet) * PORES * thick * 1000 / gather;
    }

    /** Sideways push (share of gravity) that brings it down in usual weather. */
    public double pushToFail() {
        if (kind == Kind.NONE) return Double.POSITIVE_INFINITY;
        double lo = 0, hi = 5;
        for (int k = 0; k < 30; k++) {
            double mid = (lo + hi) / 2;
            if (safety(wet, mid) >= 1) lo = mid; else hi = mid;
        }
        return hi * SHAKES_LOOSE;
    }

    /**
     * How likely it slides at all, 0..1, for the map: 1 where an ordinary wet week or a light quake would do, 0 where neither the worst rain nor
     * a strong quake is enough. Thin skins count for less: they are no danger to anyone.
     */
    public double risk() {
        if (kind == Kind.NONE) return 0;
        double rain = 1 - Grid.smoothstep(60, 600, rainToFail()), quake = 1 - Grid.smoothstep(0.15, 0.75, pushToFail());
        return (1 - (1 - 0.85 * rain) * (1 - 0.5 * quake)) * Grid.smoothstep(0.3, 2, thick);
    }
}
