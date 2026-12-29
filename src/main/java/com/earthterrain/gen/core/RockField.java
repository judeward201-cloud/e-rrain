package com.earthterrain.gen.core;

/**
 * Which rock lies where and how hard it is (G1.9.9). One function of seed and position that erosion, the blocks and the
 * ores read, so a cliff is a cliff because of the rock you see in it.
 * <ul>
 *   <li><b>Basement</b> (granite, diorite): hard, shows in range cores and where the crust is old.</li>
 *   <li><b>Beds</b> (shale, sandstone, limestone, chalk): whole formations 60-95 blocks thick at {@link Strata}'s folded
 *       level, soft and hard in turn: flat in the lowlands, tilted and folded along ranges.</li>
 *   <li><b>Volcanic</b> (basalt, andesite, tuff): hard patches where the setting is volcanic.</li>
 * </ul>
 * The large-scale input is a {@link Setting}; a plate map (G1.9.10) supplies the same four values.
 */
public final class RockField {
    public static final int SHALE = 0, SANDSTONE = 1, LIMESTONE = 2, VOLCANIC = 3, BASEMENT = 4, CHALK = 5;
    /** 1 erodes as the ground did before rock types. */
    public static final double[] HARDNESS = {0.5, 1.6, 1.1, 1.5, 1.35, 0.85};

    private static final double SOFTEST = 0.5, HARDEST = 1.6;

    /** Range core and foothill band, age of the crust (0 young, under deep sediment .. 1 old, bare shield), volcanism. All 0..1. */
    public record Setting(double core, double foothill, double crust, double volcanic) {}

    /** {rock, thickness} from the bottom up, repeated. */
    private static final int[][] BEDS = {{SHALE, 95}, {SANDSTONE, 60}, {SHALE, 70}, {LIMESTONE, 85}, {SHALE, 60}, {CHALK, 80}, {SANDSTONE, 75}};
    private static final int TOTAL;
    /** The bed at each whole level (0..TOTAL-1), and the level each bed starts at. */
    private static final byte[] BED_AT;
    private static final int[] BED_FROM = new int[BEDS.length];
    static {
        int t = 0;
        for (int k = 0; k < BEDS.length; k++) { BED_FROM[k] = t; t += BEDS[k][1]; }
        TOTAL = t;
        BED_AT = new byte[TOTAL];
        for (int k = 0; k < BEDS.length; k++) java.util.Arrays.fill(BED_AT, BED_FROM[k], BED_FROM[k] + BEDS[k][1], (byte) k);
    }
    /** Blocks over which one bed's hardness turns into the next. */
    private static final double CONTACT = 6;

    /** Debug switch for comparisons (GenTool --rocks 0: no rock types); always true in game. */
    public static volatile boolean ENABLED = true;

    private final WorldNoise wn;
    private final Strata strata;
    /** Cell of the lattice here and of the one in {@link Strata}. */
    static final int LATTICE = 16;
    /** Basement, volcanic and dip are smooth over hundreds of blocks: read on a lattice in the chunk fill. */
    private final Lattice lattice = new Lattice(LATTICE, 3, this::node);
    private final double[] v = new double[3];
    private double basement, volcanic, dip, jag;

    public RockField(WorldNoise wn) {
        this.wn = wn;
        strata = new Strata(wn);
    }

    /** What the plate map will give; until then crust age and volcanism are slow noises. */
    static Setting setting(WorldNoise wn, double bx, double bz) {
        double[] p = RangeField.beltCoords(wn, bx, bz);
        return setting(wn, p, RangeField.at(wn, p[0], p[1]));
    }

    private static Setting setting(WorldNoise wn, double[] p, RangeField.Belt b) {
        double crust = 0.5 + 0.5 * wn.rock.fbm(p[0] * 0.55 + 210, p[1] * 0.55 - 70, 2);
        double flank = Grid.smoothstep(0.1, 0.4, b.foothill()) * (1 - Grid.smoothstep(0.1, 0.5, b.core()));
        return new Setting(b.core(), b.foothill(), crust, flank * Grid.smoothstep(0.1, 0.5, wn.rock.noise(p[0] * 0.8 - 90, p[1] * 0.8 + 35)));
    }

    /** The whole stack of beds lies higher in one place and lower in another (blocks, over this many blocks), so each bed surfaces somewhere. */
    private static final double DIP = 420, DIP_SCALE = 11000;

    /** Whether the last column set was {@link #column} of (lastX, lastZ): several rules ask for a block's rock one after another (G5.2.12). */
    private boolean known;
    private int lastX, lastZ;

    /** Sets the column the next calls are for. */
    public void column(int x, int z) {
        if (known && x == lastX && z == lastZ) return;
        known = true;
        lastX = x;
        lastZ = z;
        strata.column(x, z);
        lattice.at(x, z, v);
        basement = v[0]; volcanic = v[1]; dip = v[2];
        jag = basement + volcanic == 0 ? 0 : 0.14 * wn.rock.noise(x / 47.0 + 19, z / 47.0) + 0.06 * wn.rock.noise(x / 12.0, z / 12.0 - 41);
    }

    /** As {@link #column} for a single column (a map cell): no lattice. */
    void columnAt(int x, int z) {
        known = false;
        strata.columnAt(x, z);
        node(x, z, v);
        basement = v[0]; volcanic = v[1]; dip = v[2];
    }

    /**
     * As {@link #column} for hardness only, at the centre of a map cell; returns how far into a range's belt it lies ({@link Setting#foothill}).
     * On a corner of the lattices, as the centres of 32-block cells are, the corner's own values are what they give.
     */
    double cellColumn(int x, int z) {
        if (Math.floorMod(x, LATTICE) != 0 || Math.floorMod(z, LATTICE) != 0) {
            column(x, z);
            return setting(wn, x, z).foothill;
        }
        known = false;
        strata.columnAt(x, z);
        Setting s = setting(wn, x, z);
        node(x, z, s, v);
        basement = v[0]; volcanic = v[1]; dip = v[2];
        return s.foothill;
    }

    private void node(int bx, int bz, double[] out) {
        node(bx, bz, setting(wn, bx, bz), out);
    }

    private void node(int bx, int bz, Setting s, double[] out) {
        out[2] = DIP * wn.rock.fbm(bx / DIP_SCALE - 33, bz / DIP_SCALE + 8, 2);
        // Contacts wander, so a rock's outline is a ragged patch and not a contour line of the setting.
        double edge = 0.16 * wn.rock.fbm(bx / 1500.0 + 11, bz / 1500.0, 3);
        out[0] = Math.max(Grid.smoothstep(0.42, 0.58, s.core + edge), Grid.smoothstep(0.66, 0.74, s.crust + edge));
        out[1] = Grid.smoothstep(0.45, 0.6, s.volcanic + edge) * (1 - out[0]);
        double lava = wn.volcanoes.rock(bx, bz, edge); // a volcano's own rock lies over everything else
        out[1] += (1 - out[1]) * lava;
        out[0] *= 1 - lava;
    }

    private double level(double y) {
        return strata.level(y) + dip;
    }

    /** Hardness at ground height h (blocks above the sea) in the current column. */
    public double hardness(double h) {
        double l = level(63 + h);
        double r = bed(l);
        r += (HARDNESS[VOLCANIC] - r) * volcanic;
        return r + (HARDNESS[BASEMENT] - r) * basement;
    }

    /** The rock at block height y in the current column. */
    public int rock(int y) {
        // Contacts are ragged, and lean outward with depth.
        double lean = jag + Math.max(-0.15, Math.min(0.15, (120 - y) * 0.0006));
        if (basement > 0.5 - lean) return BASEMENT;
        if (volcanic > 0.5 - lean) return VOLCANIC;
        return BEDS[index(level(y))[0]][0];
    }

    /** Levels of the bottom and top of the chalk bed. */
    private static final int CHALK_LO, CHALK_HI;
    static {
        int t = 0, k = 0;
        while (BEDS[k][0] != CHALK) t += BEDS[k++][1];
        CHALK_LO = t;
        CHALK_HI = t + BEDS[k][1];
    }

    /**
     * Blocks of chalk under and over ground height h (blocks above the sea) in the current column by its beds, {under, over}: one of them is negative outside
     * the bed. Returns how surely the beds lie bare there: 1, down to 0 where old crust or volcanic rock takes their place.
     */
    public double chalk(double h, double[] out) {
        double l = level(63 + h);
        l -= Math.floor(l / TOTAL) * TOTAL;
        out[0] = l - CHALK_LO;
        out[1] = CHALK_HI - l;
        return 1 - Grid.smoothstep(0.08, 0.22, Math.max(basement, volcanic));
    }

    /** {@link Strata}'s thin layer at block height y: the fine pattern inside a bed. */
    public int layer(int y) {
        return Strata.layer(strata.level(y));
    }

    /**
     * How well {@link Strata}'s thin layers (STONE, ANDESITE, TUFF, CALCITE) hold inside each rock, times its hardness:
     * tuff between lava flows, marl partings in sandstone and limestone, flint bands in chalk. Basement has no layers.
     */
    private static final double[][] THIN = {{1, 1, 0.75, 0.75}, {1, 1, 0.7, 0.7}, {1, 1, 1, 0.6}, {1, 1, 0.5, 1}, {1, 1, 1, 1}, {1, 1, 1.4, 1}};

    /** Hardness of the block at height y in the current column, its thin layer included: exactly the layers that show. */
    public double blockHardness(int y) {
        int r = rock(y);
        return HARDNESS[r] * THIN[r][layer(y)];
    }

    /**
     * How much harder the block at y is than the one right under it: above 0 where a hard layer lies on a softer one,
     * which weathers back from under it (G1.9.35). 0 inside a layer, and never above 0 in uniform rock.
     */
    public double undercut(int y) {
        return Math.max(0, blockHardness(y) - blockHardness(y - 1));
    }

    /** Level of the beds at height y in the current column: a layer keeps its level from column to column. */
    public double bedLevel(int y) {
        return level(y);
    }

    /** How far hard ground stands above, at most, where soft cover has gone (blocks), and how much of the bench-and-cliff shape is used. */
    public static double STAND = 22, BENCH = 1;

    /** WORN[l]: level whose ground wears to level l (l in 0..TOTAL): slopes settle in proportion to the rock's hardness. */
    private static final double[] WORN = new double[TOTAL + 1];
    /** Ground enters the table this much higher, so that wear neither raises nor lowers the land on average. */
    private static final double LIFT;
    static {
        for (int l = 0; l < TOTAL; l++) WORN[l + 1] = WORN[l] + 1 / bed(l + 0.5);
        double f = TOTAL / WORN[TOTAL];
        for (int l = 0; l <= TOTAL; l++) WORN[l] *= f;
        double sum = 0;
        for (int l = 0; l < TOTAL; l++) sum += unworn(l + 0.5) - l - 0.5;
        LIFT = -sum / TOTAL;
    }

    /** Level that {@link #WORN} takes to {@code in}. */
    private static double unworn(double in) {
        int a = 0, b = TOTAL;
        while (b - a > 1) { int c = (a + b) >>> 1; if (WORN[c] <= in) a = c; else b = c; }
        return a + (in - WORN[a]) / (WORN[a + 1] - WORN[a]);
    }

    /**
     * Where ground first laid down at height h stands after long wear, in the current column. Slopes settle at a
     * steepness the rock can hold: hard beds come out as cliffs, soft ones as benches, and where beds are tilted the
     * hard ones stand as ridges. Exactly lined up with the beds of {@link #rock}. Never moves the coast.
     */
    public double worn(double h) {
        if (h <= 0) return h;
        double coast = coastFade(h);
        return Math.max(Math.min(h, 1), h + coast * (BENCH * layered() * move(h) + STAND * (Math.max(basement, volcanic) - 0.25)));
    }

    private double layered() {
        return (1 - basement) * (1 - volcanic);
    }

    /** How far ground in the beds wears up or down at height h. */
    private double move(double h) {
        double l = level(63 + h) + LIFT, in = l - Math.floor(l / TOTAL) * TOTAL;
        return unworn(in) - in + LIFT;
    }

    /** How much of the bed shapes is added once more at block scale, and the map slopes between which that sets in. */
    static final double CLIFF = 0.4, CLIFF_SLOPE_LO = 0.35, CLIFF_SLOPE_HI = 0.9;

    /** The same in deserts, whose bare escarpments keep their full bands and benches (user, terrain batch 5). */
    static final double DESERT_CLIFF = 0.7, DESERT_CLIFF_SLOPE_LO = 0.2, DESERT_CLIFF_SLOPE_HI = 0.6;

    /**
     * How much a climate is desert, 0 to 1: 1 wherever the biome grid has desert (hottest two temperature bins, driest
     * rain bin), fading out over the climate just beside it so the shelves have no edge.
     */
    public static double desert(double temp, double rain) {
        return Grid.smoothstep(0.5, 0.58, temp) * (1 - Grid.smoothstep(0.18, 0.25, rain));
    }

    /** Share of {@link #cliff} on a map slope; 0 on gentle ground, so plains stay as the map has them. */
    public static double cliffShare(double slope, double desert) {
        return Grid.lerp(CLIFF, DESERT_CLIFF, desert) * Grid.smoothstep(Grid.lerp(CLIFF_SLOPE_LO, DESERT_CLIFF_SLOPE_LO, desert),
                Grid.lerp(CLIFF_SLOPE_HI, DESERT_CLIFF_SLOPE_HI, desert), slope);
    }

    /**
     * Ground height h with the cliffs and benches of its beds at block scale: the map's 32-block cells only hold their
     * broad shape.
     *
     * @param share how much, 0 to 1 (0 at water)
     * @param steep gets how many times steeper (above 1) or gentler the ground became here
     */
    public double cliff(double h, double share, double[] steep) {
        return cliff(h, share, 0, steep);
    }

    /** As above; where {@code desert} is 1 ({@link #desert}) every bed keeps its benches, chalk too (G1.9.30). */
    public double cliff(double h, double share, double desert, double[] steep) {
        share *= layered() * coastFade(h) * (BY_ROCK ? Grid.lerp(bedShelves(h), 1, anyRock(desert)) : 1);
        double m = move(h);
        steep[0] = 1 + share * (move(h + 2) - move(h - 2)) / 4;
        return h <= 0 ? h + Math.min(0, share * m) : Math.max(Math.min(h, 1), h + share * m);
    }

    /** Hardness from which rock keeps its shapes down to the waterline (G1.7.3.3), and where soft rock is fully faded. */
    static final double SEA_CLIFF_SOFT = 1.0, SEA_CLIFF_HARD = 1.35;

    /**
     * How much of the bed shapes ground at height h keeps near the sea. Soft rock fades them out over the 45 blocks above
     * the sea, so its shores slope gently into bays; hard rock that the waves left standing keeps them down to 1-6
     * blocks above the water, so headlands end in sea cliffs (G1.7.3.3).
     */
    double coastFade(double h) {
        double t = Grid.smoothstep(SEA_CLIFF_SOFT, SEA_CLIFF_HARD, hardness(Math.max(h, 1)));
        return Grid.smoothstep(3 - 2 * t, 45 - 39 * t, h);
    }

    /** Shelves by rock type (G1.9.24); tools turn it off to compare. Chalk keeps this share of its benches and ledges (sheer faces). */
    public static boolean BY_ROCK = true;
    static final double CHALK_SHELVES = 0.25;

    /** Blocks inside a chalk bed over which its shelves fade to {@link #CHALK_SHELVES}. */
    private static final double CHALK_FADE = 30;

    /**
     * Shelf share of the bed at ground height h, ignoring basement and volcanic rock: 1, less inside chalk. It fades in
     * from the bed's edges: the bench shift is large there, and a sudden change of its share left walls of many blocks.
     */
    private double bedShelves(double h) {
        double l = level(63 + h);
        l -= Math.floor(l / TOTAL) * TOTAL;
        for (int[] b : BEDS) {
            if (l < b[1]) return b[0] != CHALK ? 1 : 1 - (1 - CHALK_SHELVES) * Grid.smoothstep(0, CHALK_FADE, Math.min(l, b[1] - l));
            l -= b[1];
        }
        return 1;
    }

    /**
     * How much of the small ledges (G1.9.7) the current column's rock holds at ground height h (G1.9.24): full on layered
     * beds (shale, sandstone, limestone), a quarter on chalk, none on basement or volcanic rock (jointed faces). Deserts
     * ({@code desert} 1, {@link #desert}) keep them all on every rock (G1.9.30).
     */
    public double shelfWeight(double h, double desert) {
        if (!BY_ROCK) return 1;
        return Grid.lerp(layered() * bedShelves(h), 1, anyRock(desert));
    }

    /** How far the rock type stops counting for shelves (G1.9.30): only in the desert climate itself, not just beside it. */
    private static double anyRock(double desert) {
        return Grid.smoothstep(0.5, 1, desert);
    }

    /**
     * How far below the surface sandstone may start (G1.9.23): 0 in deserts and badlands, elsewhere deeper than a cliff
     * face of this slope shows, so it is never exposed (user: it looks ugly next to grass, dirt and other rock).
     */
    public static int sandCover(boolean desert, double slope) {
        return !BY_ROCK || desert ? 0 : (int) Math.min(16, 4 + 4 * slope);
    }

    /** Values per column in {@link #columns}. */
    private static final int SAVED = 7;

    /** Every cell's column of a region, for {@link #load}: erosion asks for the same ones in every pass. */
    static double[] columns(RegionMaps m, RockField rf) {
        double[] buf = new double[m.height.length * SAVED];
        // The warped belt coordinates and axis noise of each cell, and of one more row and column: Strata's gradient
        // samples 32 blocks east and south are the next cells' own (G5.2.5: each was worked out up to five times).
        int n = m.n, ring = m.ring % 4 == 0 && n % 4 == 0 ? m.ring : 0, w = n - 2 * ring, g = w + 1;
        rf.ring = ring;
        rf.n = n;
        if (ring > 0) Helpers.rows(n / 4, bj -> {
            RockField own = new RockField(rf.wn);
            for (int bi = 0; bi < n / 4; bi++) {
                int first = bj * 4 * n + bi * 4;
                if (!RegionMaps.inRing(first, n, ring)) continue;
                own.columnAt((m.globalI(first) + 2) * m.cellSize, (m.globalJ(first) + 2) * m.cellSize);
                for (int k = 0; k < 16; k++) own.save(buf, first + k / 4 * n + k % 4);
            }
        });
        boolean shared = m.cellSize == 32;
        int k = shared ? g * g : 0;
        double[] pu = new double[k], pv = new double[k], qu = new double[k], qv = new double[k], ax = new double[k];
        Plates plates = rf.wn.plates;
        if (shared) Helpers.rows(g, j -> {
            for (int i = 0; i < g; i++) {
                int x = (m.globalI(0) + ring + i) * m.cellSize + m.cellSize / 2, z = (m.globalJ(0) + ring + j) * m.cellSize + m.cellSize / 2, q = j * g + i;
                double[] p = RangeField.beltCoords(rf.wn, x, z);
                pu[q] = p[0]; pv[q] = p[1];
                qu[q] = plates.bendX(p[0], p[1]); qv[q] = plates.bendY(p[0], p[1]);
                ax[q] = RangeField.axisNoise(plates.bentDistance(qu[q], qv[q]));
            }
        });
        Helpers.rows(w, j -> {
            RockField own = new RockField(rf.wn); // it holds one column at a time
            for (int i = 0; i < w; i++) {
                int c = (j + ring) * n + ring + i;
                int x = m.globalI(c) * m.cellSize + m.cellSize / 2, z = m.globalJ(c) * m.cellSize + m.cellSize / 2;
                if (!shared) own.columnAt(x, z);
                else {
                    int q = j * g + i;
                    double[] p = {pu[q], pv[q]};
                    RangeField.Belt b = RangeField.at(own.wn, p[0], p[1], plates.bentBelts(qu[q], qv[q]));
                    own.known = false;
                    own.strata.columnFrom(x, z, ax[q], ax[q + 1], ax[q + g], b.foothill());
                    own.node(x, z, setting(own.wn, p, b), own.v);
                    own.basement = own.v[0]; own.volcanic = own.v[1]; own.dip = own.v[2];
                }
                own.save(buf, c);
            }
        });
        return buf;
    }

    private void save(double[] buf, int cell) {
        int at = cell * SAVED;
        strata.save(buf, at);
        buf[at + 4] = basement; buf[at + 5] = volcanic; buf[at + 6] = dip;
    }

    void load(double[] buf, int cell) {
        known = false;
        int at = cell * SAVED;
        strata.load(buf, at);
        basement = buf[at + 4]; volcanic = buf[at + 5]; dip = buf[at + 6];
    }

    /** {@link #worn} over a region's base terrain. */
    static void wear(RegionMaps m, RockField rf, double[] columns) {
        for (int c = 0; c < m.height.length; c++) {
            if (m.height[c] <= 0) continue;
            rf.load(columns, c);
            m.height[c] = (float) rf.worn(m.height[c]);
        }
    }

    /** Tools switch the canyons off to compare (G1.9.15): every plan valley then gets the soft rock's slopes. */
    public static volatile boolean CANYONS = true;
    /** Mean hardness of a valley's sides up to which they lie back fully, and from which they stand as canyon walls. */
    static final double WALL_SOFT = 1.0, WALL_HARD = 1.35;
    /** Height over the river whose rock decides how steep the valley's sides stand (blocks). */
    private static final int WALL_HEIGHT = 80;

    /**
     * How well the rock over a river at height {@code level} stands as a valley side in the current column (G1.9.15):
     * 0 soft (shale, chalk, mixed beds: the side lies back), 1 hard (old crust, volcanic rock, thick sandstone: a wall).
     */
    double stands(double level) {
        if (!CANYONS) return 0;
        double sum = 0;
        for (int k = 0; k < 5; k++) {
            sum += hardness(level + WALL_HEIGHT * (k + 0.5) / 5);
            // Often the rock further up can't change it any more (the small gap: far more than sums round).
            if (sum + (4 - k) * HARDEST < 5 * WALL_SOFT - 1e-6) return 0;
            if (sum + (4 - k) * SOFTEST > 5 * WALL_HARD + 1e-6) return 1;
        }
        return Grid.smoothstep(WALL_SOFT, WALL_HARD, sum / 5);
    }

    /** Grid that {@link #columns} was made for, and its {@link RegionMaps#ring}. */
    private int n, ring;

    /** {@link #stands} of a cell's column; soft in the ring, where nobody sees the valley sides. */
    double stands(double[] columns, int c, double level) {
        if (ring > 0 && RegionMaps.inRing(c, n, ring)) return 0;
        load(columns, c);
        return stands(level);
    }

    private static int[] index(double level) {
        int l = Math.floorMod((int) Math.floor(level), TOTAL), k = BED_AT[l];
        return new int[]{k, l - BED_FROM[k]};
    }

    private static double bed(double level) {
        double whole = Math.floor(level);
        int l = Math.floorMod((int) whole, TOTAL), k = BED_AT[l], thick = BEDS[k][1];
        double in = l - BED_FROM[k] + level - whole, a = HARDNESS[BEDS[k][0]], off = Math.min(in, thick - in);
        if (off >= CONTACT) return a; // most of a bed
        double b = HARDNESS[BEDS[Math.floorMod(in < thick / 2.0 ? k - 1 : k + 1, BEDS.length)][0]];
        return a + (b - a) * 0.5 * (1 - Grid.smoothstep(0, CONTACT, off));
    }
}
