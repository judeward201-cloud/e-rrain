package com.earthterrain.hazard.core;

/** What hail does, as plain numbers. {@code power} is 0 (none) to 1 (the strongest, {@link StormPower#hail}). */
public final class HailRules {
    private HailRules() {}

    /** Blocks around a player in which hail does damage. */
    public static final int RADIUS = 64;
    /** Hail this strong is large enough to break glass. */
    public static final double LARGE = 0.5;
    /** Share of hits that take a leaf block away; leaves don't grow back, so few. */
    static final double LEAF = 1 / 32.0;
    /** Share of hits by large hail that break glass. */
    static final double GLASS = 1 / 6.0;

    /** Columns hit per tick in the circle round one player; a column is hit about once in 3 minutes of the strongest hail. */
    public static double hits(double power) {
        return power <= 0 ? 0 : 0.8 + 3.6 * power;
    }

    /** Age of a crop after a hit: one to three stages back, never destroyed. */
    public static int age(int age, double power, double roll) {
        return Math.max(0, age - 1 - (int) (roll * (1 + 2 * power)));
    }

    public static boolean takesLeaf(double roll) {
        return roll < LEAF;
    }

    public static boolean breaksGlass(double power, double roll) {
        return power >= LARGE && roll < GLASS;
    }

    /** Chance, every 2 seconds, that a creature in the open is hit. */
    public static double hurtChance(double power) {
        return power <= 0 ? 0 : 0.1 + 0.3 * power;
    }

    /** Damage in half hearts, 0 if it would take a creature below half its health: hail hurts but does not kill. */
    public static float damage(double power, float health, float max) {
        float d = power >= LARGE ? 2 : 1;
        return health - d >= max / 2 ? d : 0;
    }
}
