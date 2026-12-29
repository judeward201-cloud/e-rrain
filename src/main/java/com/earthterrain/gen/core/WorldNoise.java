package com.earthterrain.gen.core;

/** One independent noise per purpose, all derived from the world seed. Immutable. */
public final class WorldNoise {
    public final long seed;
    public final Simplex warpA, warpB, continents, mountainMask, broad, ridges, ranges, detail, rock, sun, pressure;
    public final Simplex fineDetail, strata, surface;
    /** Ocean geography: very large basins, mid-ocean ridges, trenches. */
    public final Simplex basins, oceanRidges, trenches;
    /** G1.9.3 rolling hills: hill shapes and where hill country lies. */
    public final Simplex hills, hillMask;
    /** G1.9.4 plateaus: which ground level a place is on, and how high and steep the steps are. */
    public final Simplex levels, levelShape;
    /** G1.9.7 bumps, ledges and boulder patches. */
    public final Simplex smallRelief;
    /** G1.9.10 stage 0: the tectonic plates. */
    public final Plates plates;
    /** G4.1.1 the volcanoes on them. */
    public final Volcanoes volcanoes;
    /** G1.9.15.3 the deltas at the mouths of big rivers. */
    public final Deltas deltas;
    /** G1.4.12 the air over the world, the same for every region. */
    final AirTiles air;
    /** +1 deflect right, -1 deflect left. */
    public final int coriolisSign;
    final GenSettings settings;
    private final java.util.concurrent.ConcurrentHashMap<Long, ContinentalPlan> plans = new java.util.concurrent.ConcurrentHashMap<>();

    /** Continental plan tile, built once and cached (deterministic). */
    public ContinentalPlan plan(int tx, int tz) {
        return plans.computeIfAbsent(((long) tx << 32) ^ (tz & 0xFFFFFFFFL), k -> ContinentalPlan.build(this, settings, tx, tz));
    }

    public WorldNoise(long seed, GenSettings s) {
        this.seed = seed;
        this.settings = s;
        warpA = n(seed, 1);
        warpB = n(seed, 2);
        continents = n(seed, 3);
        mountainMask = n(seed, 4);
        broad = n(seed, 5);
        ridges = n(seed, 6);
        ranges = n(seed, 7);
        detail = n(seed, 8);
        rock = n(seed, 9);
        sun = n(seed, 10);
        pressure = n(seed, 11);
        fineDetail = n(seed, 12);
        strata = n(seed, 13);
        surface = n(seed, 14);
        basins = n(seed, 15);
        oceanRidges = n(seed, 16);
        trenches = n(seed, 18);
        hills = n(seed, 19);
        hillMask = n(seed, 20);
        levels = n(seed, 21);
        levelShape = n(seed, 22);
        smallRelief = n(seed, 197);
        plates = new Plates(seed);
        volcanoes = new Volcanoes(this);
        deltas = new Deltas(this);
        air = new AirTiles(this, s);
        coriolisSign = s.coriolisSpin() != 0 ? s.coriolisSpin() : ((Simplex.mix(seed ^ 0xC0F10L) & 1) == 0 ? 1 : -1);
    }

    private static Simplex n(long seed, long purpose) {
        return new Simplex(Simplex.mix(seed * 31 + purpose * 0x632BE59BD9B4E019L));
    }
}
