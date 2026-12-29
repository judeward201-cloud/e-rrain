package com.earthterrain.gen.core;

/** Runs the whole region pipeline: terrain, oceans, climate, erosion loop, hydrology, biomes. Pure and deterministic. */
public final class RegionPipeline {
    private RegionPipeline() {}

    /** Debug switch for comparisons in GenTool; always true in game. */
    public static volatile boolean planEnabled = true;

    /**
     * Regions are eroded on a grid with this margin (blocks) and then cut to {@link GenSettings#marginCells} (G1.5.5.36): rivers and
     * ice from outside the grid are missing, and two regions that miss different ones cut different valleys on their border.
     */
    static int REACH = 1536;
    /**
     * The part that is cut off ({@link RegionMaps#ring}) is worked out roughly, no block is made from it: its ground comes from the shared
     * tiles of the air, one rock column stands for 4 x 4 cells, valley sides are soft, and rocks fall in fewer steps.
     * After the first pass the basins in it that don't drain into the rest are left out ({@link RegionMaps#idle}).
     */
    static boolean COARSE_RING = true;

    public static RegionMaps generate(WorldNoise wn, GenSettings s, int rx, int rz) {
        RegionMaps m = new RegionMaps(rx, rz, s.cellsPerRegion(), Math.max(s.marginCells(), REACH / s.cellSize()), s.cellSize());
        m.ring = COARSE_RING ? m.margin - s.marginCells() : 0;
        long t0 = System.nanoTime();
        Terrain.base(m, s, wn);
        System.arraycopy(m.height, 0, m.preHeight, 0, m.height.length);
        RockField rf = RockField.ENABLED ? new RockField(wn) : null;
        double[] rocks = rf == null ? null : RockField.columns(m, rf);
        if (rf != null) RockField.wear(m, rf, rocks);
        t0 = lap(m, "terrain", t0);
        double ext = (double) m.n * m.cellSize;
        if (planEnabled) ContinentalPlan.carve(ContinentalPlan.segmentsNear(wn::plan, m.originX, m.originZ, m.originX + ext, m.originZ + ext),
                m.height, m.n, m.originX, m.originZ, m.cellSize, rf, rocks);
        Trunk trunk = planEnabled ? Trunk.of(m, wn, rf, rocks) : null;
        t0 = lap(m, "plan", t0);

        Volcanoes.Wear wear = wn.volcanoes.wear(m);
        // An island stood higher when its streams began to cut: it sinks from pass to pass, and the sea fills the valley mouths.
        int sinks = wear == null || wear.sunk() == null ? 0 : s.erosionPasses() - 1;
        if (sinks > 0) for (int c = 0; c < wear.sunk().length; c++) m.height[c] += wear.sunk()[c];
        for (int p = 0; p < s.erosionPasses(); p++) {
            if (sinks > 0 && p > 0) for (int c = 0; c < wear.sunk().length; c++) m.height[c] -= wear.sunk()[c] / sinks;
            Erosion.pass(m, s, wn, trunk, rf, rocks, wear);
        }
        t0 = lap(m, "erosion", t0);
        Erosion.rockfall(m.height, m.rock, m.n, m.cellSize, s.rockStrength(), s.erosionPasses() == 0 ? 24 : 4, m.ring, m.idle);
        ClimateModel.run(m, s, wn);
        m.airRain = null; // only the runs above share it
        t0 = lap(m, "climate", t0);
        if (trunk != null) trunk.hold(m.height);
        Deltas.apply(m, wn);
        Drainage d = Drainage.compute(m.height, m.n, trunk, m.idle, m.work());
        if (m.delta != null) Deltas.silt(m.height, d.filled, m.delta, trunk == null ? null : trunk.segment, m.n);
        Hydrology.finish(m, s, d, trunk);
        m.workDone();
        m = m.cut(s.marginCells());
        t0 = lap(m, "hydrology", t0);
        Shelf.apply(m, wn, rf); // last: rivers, lakes and the slopes of the shore are done and stay
        t0 = lap(m, "shelf", t0);
        Biomes.assign(m);
        lap(m, "biomes", t0);
        return m;
    }

    private static long lap(RegionMaps m, String stage, long t0) {
        long now = System.nanoTime();
        m.stageMs.put(stage, (now - t0) / 1_000_000);
        return now;
    }
}
