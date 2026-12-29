package com.earthterrain.gen.core;

/** Stage 1: the base heightmap. */
public final class Terrain {
    private Terrain() {}

    /**
     * Expected maximum of the raw mountain term across the infinite world. The mountain term is divided by this
     * instead of the per-region maximum so heights are consistent between regions (measured with GenTool).
     */
    public static final double MOUNTAIN_NORM = 0.57;

    public static void base(RegionMaps m, GenSettings s, WorldNoise wn) {
        int n = m.n, cs = m.cellSize;
        int extra = 0;
        for (int c = cs; c < 32; c *= 2) extra++;
        int octaves = extra;
        // The outer ring, which no block is made from, reads the shared ground of the air between its cells.
        int ring = m.ring;
        int gi = Math.floorDiv(m.originX, AirTiles.CELL) - 1, gj = Math.floorDiv(m.originZ, AirTiles.CELL) - 1, g = n * cs / AirTiles.CELL + 4;
        float[] coarse = ring == 0 ? null : wn.air.ground(gi, gj, g);
        Helpers.rows(n, j -> {
            for (int i = 0; i < n; i++) {
                double bx = m.originX + (i + 0.5) * cs, bz = m.originZ + (j + 0.5) * cs;
                if (i < ring || j < ring || i >= n - ring || j >= n - ring) {
                    m.height[j * n + i] = (float) Grid.sample(coarse, g, bx / AirTiles.CELL - 0.5 - gi, bz / AirTiles.CELL - 0.5 - gj);
                    m.rock[j * n + i] = 1;
                    continue;
                }
                m.height[j * n + i] = (float) heightAt(wn, s, bx, bz, octaves);
                m.rock[j * n + i] = (float) (0.7 + 0.6 * (0.5 + 0.5 * wn.rock.noise(bx / 8192 * 40, bz / 8192 * 40)));
            }
        });
    }

    /** Ground before erosion, the volcanoes on it included. */
    public static double heightAt(WorldNoise wn, GenSettings s, double bx, double bz, int extraOctaves) {
        return wn.volcanoes.grow(bx, bz, ground(wn, s, bx, bz, extraOctaves));
    }

    /** The ground the volcanoes grow on. */
    static double ground(WorldNoise wn, GenSettings s, double bx, double bz, int extraOctaves) {
        double u = bx / 8192, v = bz / 8192;
        double wx = u + 0.22 * wn.warpA.fbm(u * 2, v * 2, 3);
        double wy = v + 0.22 * wn.warpB.fbm(u * 2 + 5.2, v * 2 + 1.3, 3);
        double c = continent(wn, s, u, v, wx, wy);
        double land = Grid.smoothstep(-0.02, 0.18, c);
        double det = wn.detail.fbm(u * 9, v * 9, 4 + extraOctaves);
        if (land <= 0) return oceanFloor(wn, u, v, -c, det); // out at sea the plates raise nothing
        double rx = 0.5 * (u + wx), ry = 0.5 * (v + wy); // half the warp: ranges bend, but stay long
        RangeField.Belt b = RangeField.at(wn, rx, ry);
        double mm = b.foothill() * land;
        double h = c < 0 ? oceanFloor(wn, u, v, -c, det) : c * 150 + det * 9;
        if (mm > 0) h += mm * det * 45 + mm * wn.ridges.ridged(u * 26, v * 26, 3 + extraOctaves) * 70;
        if (c > 0) {
            Level p = plateaus(wn, b, u, v, c);
            h += p.height() + (1 - PLATEAU_FLAT * p.on()) * hills(wn, b, u, v, c, extraOctaves);
        }
        return h + mountainTerm(wn, s, b, wx, wy, rx, ry, shoreRise(wn, s, b, u, v, c, land)) / MOUNTAIN_NORM * s.maxMountainHeight();
    }

    /**
     * Mountain term (unnormalised): high ridged peaks in a range's core, a broad rise across its foothill band.
     * The ridged peaks are sampled in coordinates turned to the range's strike and stretched along it, so
     * crests run with the range instead of forming round blobs.
     */
    static double mountainTerm(WorldNoise wn, GenSettings s, RangeField.Belt b, double wx, double wy, double rx, double ry, Rise rise) {
        if (b.foothill() <= 0 || rise.foot() <= 0) return 0;
        double broad = Grid.smoothstep(-0.35, 0.55, wn.broad.fbm(wx * 2.2, wy * 2.2, 4));
        double core = b.core();
        double rg = core > 0 ? Math.pow(alignedRidges(wn, rx, ry), s.peakSharpness()) : 0; // the foothills have no peaks
        double peaks = core * (0.18 * broad + 0.82 * rg * (0.55 + 0.45 * broad));
        double f = b.foothill();
        double foothills = FOOTHILL_RISE * Math.pow(f, 1.6) * (0.6 + 0.4 * broad);
        peaks *= rise.peaks();
        foothills *= rise.foot();
        return Math.max(peaks, foothills) + 0.25 * Math.min(peaks, foothills);
    }

    /** How much of a range's foothills and of its peaks stands at a point (0..1): less near the sea. */
    record Rise(double foot, double peaks) {}

    /**
     * Ranges at the sea get their foothills first (G1.9.37). {@code land} alone lets foothills and peaks come up together,
     * all of it within a few hundred blocks where the continent value climbs fast. So both are held back by the distance to
     * the sea, the peaks for longer. In places ({@link #SHORE_WALLS}) nothing is held back: steep coasts, and
     * on more of the cold ones, where ice cut fjords ({@link Fjords} needs the walls and the ice from high ground).
     * At the waterline nothing changes, so the coast stays where it is.
     */
    static Rise shoreRise(WorldNoise wn, GenSettings s, RangeField.Belt b, double u, double v, double c, double land) {
        if (b.foothill() <= 0 || land <= SHORE_START || c >= SHORE_INLAND) return new Rise(land, land);
        double z = s.sunZoneSize() / 8192.0, cold = 1 - Grid.smoothstep(0.38, 0.52, ClimateModel.sun(wn, s, u / z, v / z));
        double walls = SHORE_WALLS - SHORE_COLD * cold;
        double free = Math.max(Grid.smoothstep(0.6 * SHORE_INLAND, SHORE_INLAND, c),
                Grid.smoothstep(walls, walls + 0.2, wn.levelShape.noise(u * 1.1 - 61.3, v * 1.1 + 17.9)));
        if (free >= 1) return new Rise(land, land);
        double d = seaDistance(wn, s, u, v, c);
        double foot = SHORE_START + (1 - SHORE_START) * Grid.smoothstep(0, SHORE_FOOT, d);
        double peaks = SHORE_START + (1 - SHORE_START) * Grid.smoothstep(SHORE_PEAK_FROM, SHORE_PEAK, d);
        return new Rise(Math.min(land, foot + (1 - foot) * free), Math.min(land, peaks + (1 - peaks) * free));
    }

    /**
     * Blocks to the sea, estimated: the continent value on a ring round the point, and where the straight line to each point of
     * it passes zero. Far more than the ring's radius when there is no sea about. Smooth, unlike the value over its own gradient.
     */
    static double seaDistance(WorldNoise wn, GenSettings s, double u, double v, double c) {
        if (c <= 0) return 0;
        double low = c, r = SHORE_RING / 8192, far = c * (1 - SHORE_RING / (Math.max(SHORE_FOOT, SHORE_PEAK) + 1));
        for (int k = 0; k < 8; k++) {
            double a = u + r * RING[k], e = v + r * RING[(k + 6) % 8];
            // Only a value under the lowest so far counts, and none at all that puts the sea past the last distance anyone asks for:
            // most points are left before all their noise is worked out (G5.2.11).
            double limit = Math.min(low, far) - s.landAmount() + SEA_BIAS + 1e-9;
            double basin = BASIN_STRENGTH * wn.basins.fbm(a * BASIN_FREQ, e * BASIN_FREQ, 4);
            if (basin - CONTINENT_DETAIL * Simplex.MOST > limit) continue;
            double x = a + 0.22 * wn.warpA.fbm(a * 2, e * 2, 3), y = e + 0.22 * wn.warpB.fbm(a * 2 + 5.2, e * 2 + 1.3, 3);
            double detail = wn.continents.fbmBelow(x * 1.4, y * 1.4, 5, (limit - basin) / CONTINENT_DETAIL);
            low = Math.min(low, CONTINENT_DETAIL * detail + s.landAmount() - SEA_BIAS + basin);
        }
        return low >= c ? 1e9 : SHORE_RING * c / (c - low);
    }

    /** cos of the eight directions; the sine is the entry two back. */
    private static final double[] RING = {1, Math.sqrt(0.5), 0, -Math.sqrt(0.5), -1, -Math.sqrt(0.5), 0, Math.sqrt(0.5)};
    /**
     * Blocks from the sea where the foothills stand in full, where the peaks begin and where they do; share of the range that
     * stands at the waterline already; continent value from which nothing is held back; noise value from which a coast keeps its walls, and how
     * much lower that is where it is cold enough for fjords.
     */
    public static double SHORE_FOOT = 1200, SHORE_PEAK_FROM = 150, SHORE_PEAK = 1500, SHORE_START = 0.04, SHORE_INLAND = 0.5, SHORE_WALLS = 0.5, SHORE_COLD = 0.9;
    static final double SHORE_RING = 1000;

    /**
     * Rolling hills (G1.9.3): rounded relief of about 20-120 blocks in patches of hill country between the plains
     * and the ranges, and across the outer foothill band of every range. Only raises the ground (never below the
     * plain) and fades out toward the coast, so beaches stay low and no land drops below sea level.
     */
    static double hills(WorldNoise wn, RangeField.Belt b, double u, double v, double c, int extraOctaves) {
        double patch = Grid.smoothstep(HILL_PATCH_LO, HILL_PATCH_LO + 0.55, wn.hillMask.fbm(u * HILL_PATCH_FREQ, v * HILL_PATCH_FREQ, 3));
        double foot = Grid.smoothstep(0.05, 0.5, b.foothill() * (1 - b.core()));
        double hilly = Math.max(patch, 0.85 * foot);
        if (hilly <= 0) return 0;
        double coast = Grid.smoothstep(0.03, 0.3, c);
        double relief = hilly * (HILL_MIN + (HILL_MAX - HILL_MIN) * hilly);
        double shape = 0.5 + 0.5 * wn.hills.fbm(u * HILL_FREQ, v * HILL_FREQ, 3 + Math.min(extraOctaves, 2));
        return relief * shape * shape * (3 - 2 * shape) * coast; // smoothstep of the shape: rounded tops, wide floors
    }

    /** Hill relief range (blocks), hill wavelength (per 8192 blocks), hill-country patch frequency and threshold. */
    public static double HILL_MIN = 20, HILL_MAX = 120, HILL_FREQ = 5.0, HILL_PATCH_FREQ = 1.1, HILL_PATCH_LO = -0.15;

    /** Plateau uplift at a point: height added (blocks), and how fully it stands on a raised level (0..1). */
    record Level(double height, double on) {
        static final Level NONE = new Level(0, 0);
    }

    /**
     * Ground levels (G1.9.4): the lowlands stand at up to four levels, the plain and {@link #PLATEAU_EDGES} raised
     * ones, with a broad step (escarpment) between two levels and flat ground on each. A slow "level" noise that
     * leans upward inland decides the level; every edge value it passes adds one step. The distance to the edge is
     * the noise difference over its gradient, so a step is equally steep along its whole length however slowly the
     * noise changes there, except where the ramp noise widens it into a long slope: those are the ways up.
     * Step heights vary slowly, so levels differ from place to place. Nothing is raised near the coast, where the
     * level is pushed below the first edge (a real inland step, not a slope down to the beach), or close to the ranges.
     */
    static Level plateaus(WorldNoise wn, RangeField.Belt b, double u, double v, double c) {
        double fade = 1 - Grid.smoothstep(0.25, 0.7, b.foothill());
        if (fade <= 0) return Level.NONE;
        double t = levelNoise(wn, u, v) + levelLean(c);
        if (t < PLATEAU_EDGES[0] - 0.4) return Level.NONE;
        double e = 48 / 8192.0;
        double gx = (levelNoise(wn, u + e, v) + levelLean(continentAt(wn, u + e, v)) - t) / 48;
        double gz = (levelNoise(wn, u, v + e) + levelLean(continentAt(wn, u, v + e)) - t) / 48;
        double grad = Math.sqrt(gx * gx + gz * gz + PLATEAU_MIN_GRAD * PLATEAU_MIN_GRAD);
        double ramp = Grid.smoothstep(0.15, 0.6, wn.levelShape.noise(u * 3.1, v * 3.1));
        double half = STEP_HALF + (RAMP_HALF - STEP_HALF) * ramp;
        double h = 0, on = 0;
        for (int k = 0; k < PLATEAU_EDGES.length; k++) {
            double s = Grid.smoothstep(-half, half, (t - PLATEAU_EDGES[k]) / grad);
            if (s <= 0) break;
            double size = 0.5 + 0.5 * wn.levelShape.noise(u * 0.45 + 40 + 13.7 * k, v * 0.45 - 25);
            h += s * (STEP_MIN + (STEP_MAX - STEP_MIN) * size);
            if (k == 0) on = s;
        }
        return new Level(h * fade, on * fade);
    }

    /** Pushes the level up inland and far below the first edge near the coast (continent value c). */
    private static double levelLean(double c) {
        return PLATEAU_LEAN * (Math.min(c, 0.6) - 0.3) - (1 - Grid.smoothstep(0.05, 0.5, c));
    }

    /** Continent value from unwarped coordinates (region units). */
    private static double continentAt(WorldNoise wn, double u, double v) {
        double wx = u + 0.22 * wn.warpA.fbm(u * 2, v * 2, 3);
        double wy = v + 0.22 * wn.warpB.fbm(u * 2 + 5.2, v * 2 + 1.3, 3);
        return continent(wn, wn.settings, u, v, wx, wy);
    }

    private static double levelNoise(WorldNoise wn, double u, double v) {
        return wn.levels.fbm(u * PLATEAU_FREQ, v * PLATEAU_FREQ, 4);
    }

    /** Level-noise values where a step lies, its frequency (per 8192 blocks) and how much it leans upward inland. */
    static final double[] PLATEAU_EDGES = {-0.16, 0.06, 0.28};
    static final double PLATEAU_FREQ = 0.9, PLATEAU_LEAN = 0.4;
    /** Step height range, half width of a steep step and of a ramp (blocks), all at least this steep in noise per block. */
    public static double STEP_MIN = 35, STEP_MAX = 85;
    static final double STEP_HALF = 56, RAMP_HALF = 320, PLATEAU_MIN_GRAD = 8e-5;
    /** Share of the rolling-hill relief taken off on raised levels, so their tops read as tableland. */
    static final double PLATEAU_FLAT = 0.6;

    /** Cell size (region units) over which one strike is used for the crest rotation. */
    static final double STRIKE_CELL = 0.35;

    /**
     * Ridged noise whose crests run along the local range strike. A strike that changes with position cannot be
     * applied as one global rotation (far from the origin a tiny turn moves the coordinates a long way, which
     * shreds the noise into speckle), so the strike is taken at the centres of a coarse grid, the noise is
     * turned about each centre, and the four nearest cells are blended.
     */
    static double alignedRidges(WorldNoise wn, double wx, double wy) {
        double gx = wx / STRIKE_CELL - 0.5, gy = wy / STRIKE_CELL - 0.5;
        int x0 = (int) Math.floor(gx), y0 = (int) Math.floor(gy);
        double tx = Grid.smoothstep(0, 1, gx - x0), ty = Grid.smoothstep(0, 1, gy - y0);
        double sum = 0;
        for (int dy = 0; dy < 2; dy++) for (int dx = 0; dx < 2; dx++) {
            double w = (dx == 0 ? 1 - tx : tx) * (dy == 0 ? 1 - ty : ty);
            if (w <= 0) continue;
            double cx = (x0 + dx + 0.5) * STRIKE_CELL, cy = (y0 + dy + 0.5) * STRIKE_CELL;
            Plates.Strike st = wn.plates.cellStrike(x0 + dx, y0 + dy, STRIKE_CELL);
            double ca = st.cos(), sa = st.sin(), ox = wx - cx, oy = wy - cy;
            double along = ox * ca + oy * sa, across = -ox * sa + oy * ca;
            sum += w * wn.ranges.ridged((cx + along / RANGE_STRETCH) * 2.6, (cy + across * 1.15) * 2.6, 6);
        }
        return sum;
    }

    /** How much range crests are stretched along the range's strike; foothill rise as a share of the peak term. */
    public static double RANGE_STRETCH = 2.2, FOOTHILL_RISE = 0.3;

    /**
     * Continent value: below 0 is sea. The spec's continents (~6,000-block features) plus very large basins
     * (~40,000 blocks), which make whole oceans and massive seas instead of only scattered bays.
     */
    static double continent(WorldNoise wn, GenSettings s, double u, double v, double wx, double wy) {
        return CONTINENT_DETAIL * wn.continents.fbm(wx * 1.4, wy * 1.4, 5) + s.landAmount() - SEA_BIAS
                + BASIN_STRENGTH * wn.basins.fbm(u * BASIN_FREQ, v * BASIN_FREQ, 4);
    }

    public static double BASIN_STRENGTH = 1.3, BASIN_FREQ = 0.12, CONTINENT_DETAIL = 0.55, SEA_BIAS = 0.15;

    /**
     * Sea floor (blocks below sea level, negative) from how far "into" the sea a point is (d = -continent value).
     * Shelf to about -35, continental slope to about -150, deep basin floor to about -190, with mid-ocean ridges
     * and rare trenches to about -290; underwater volcanoes and islands grow on it ({@link Volcanoes}). Kept shallower than the
     * spec's -420 on purpose: the world is already very tall.
     */
    static double oceanFloor(WorldNoise wn, double u, double v, double d, double det) {
        double floor;
        if (d < 0.05) floor = -35 * Grid.smoothstep(0, 0.05, d) - d * 100;            // shelf
        else if (d < 0.13) floor = -40 - 110 * Grid.smoothstep(0.05, 0.13, d);         // continental slope
        else floor = -150 - 40 * Grid.smoothstep(0.13, 0.45, d);                       // abyssal plain
        double deep = Grid.smoothstep(0.08, 0.2, d);
        // Mid-ocean ridges: long rises along ridged-noise crests, only in deep water.
        if (deep > 0) floor += deep * 120 * Grid.smoothstep(0.72, 0.95, wn.oceanRidges.ridged(u * 0.9, v * 0.9, 4));
        // Trenches: narrow, along continental slopes.
        if (d > 0.06 && d < 0.5) {
            double tr = 1 - Math.abs(wn.trenches.noise(u * 0.7, v * 0.7));
            floor -= 100 * Grid.smoothstep(0.965, 1, tr) * Grid.smoothstep(0.06, 0.12, d) * (1 - Grid.smoothstep(0.3, 0.5, d));
        }
        return floor + det * 8;
    }

    /** The rolling-hill term alone at a block position (for tests and tools). */
    public static double hillsAt(WorldNoise wn, double bx, double bz) {
        double u = bx / 8192, v = bz / 8192;
        double wx = u + 0.22 * wn.warpA.fbm(u * 2, v * 2, 3);
        double wy = v + 0.22 * wn.warpB.fbm(u * 2 + 5.2, v * 2 + 1.3, 3);
        double c = continent(wn, wn.settings, u, v, wx, wy);
        return c > 0 ? hills(wn, RangeField.at(wn, 0.5 * (u + wx), 0.5 * (v + wy)), u, v, c, 0) : 0;
    }

    /** The plateau uplift alone at a block position (for tests and tools). */
    public static double plateauAt(WorldNoise wn, double bx, double bz) {
        double u = bx / 8192, v = bz / 8192;
        double wx = u + 0.22 * wn.warpA.fbm(u * 2, v * 2, 3);
        double wy = v + 0.22 * wn.warpB.fbm(u * 2 + 5.2, v * 2 + 1.3, 3);
        double c = continent(wn, wn.settings, u, v, wx, wy);
        return c > 0 ? plateaus(wn, RangeField.at(wn, 0.5 * (u + wx), 0.5 * (v + wy)), u, v, c).height() : 0;
    }

    /** Raw (unnormalised) mountain term, for measuring MOUNTAIN_NORM. */
    public static double rawMountain(WorldNoise wn, GenSettings s, double bx, double bz) {
        double u = bx / 8192, v = bz / 8192;
        double wx = u + 0.22 * wn.warpA.fbm(u * 2, v * 2, 3);
        double wy = v + 0.22 * wn.warpB.fbm(u * 2 + 5.2, v * 2 + 1.3, 3);
        double c = continent(wn, s, u, v, wx, wy), land = Grid.smoothstep(-0.02, 0.18, c);
        double rx = 0.5 * (u + wx), ry = 0.5 * (v + wy);
        RangeField.Belt b = RangeField.at(wn, rx, ry);
        return mountainTerm(wn, s, b, wx, wy, rx, ry, shoreRise(wn, s, b, u, v, c, land));
    }
}
