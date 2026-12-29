package com.earthterrain.gen.core;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Volcanoes (G4.1.1.1, G4.1.1.2, shapes only): vents open where the plates melt rock ({@link Plates#melt}) and, in the sea,
 * also where a plate drifts over a hotspot. A very few large hotspots lie under land too (G4.1.1.4). Each piles up a volcano on the ground or sea floor around it before erosion, so rivers, ice and slopes wear it like all other land. How long that has gone on is
 * its age: old ones are cut by gullies and their craters filled in, young ones are smooth. A pure function of seed and
 * position: a point reads only the vents near it, so regions, plan tiles and chunks agree.
 */
public final class Volcanoes {
    /** Tools switch volcanoes off to compare. */
    public static volatile boolean ENABLED = true;

    /** Spacing of possible vents (blocks), how far a vent wanders in its cell, chance of one opening at full melt. */
    static final int CELL = 4096;
    static final double JITTER = 0.8, ARC_CHANCE = 0.8, RIFT_CHANCE = 0.4;
    /** Share of shields on arcs and on rifts. */
    static final double ARC_SHIELDS = 0.15, RIFT_SHIELDS = 0.55;
    /** Radius range (blocks), steep and shield; height as a share of the radius. */
    static final double STEEP_R0 = 900, STEEP_R1 = 1700, SHIELD_R0 = 2000, SHIELD_R1 = 3200;
    /** Ground around the vent must lie between these heights (blocks above the sea). */
    static final double GROUND_LO = 6, GROUND_HI = 450;
    /** A volcano ends at this many radii at most, however far the ground falls away; fades from FADE on. */
    static final double REACH = 2, FADE = 1.7;
    /** Past its radius a pile ends in loose rubble that steepens toward this slope over RUBBLE_BEND blocks, down to the ground. */
    static final double RUBBLE = 0.5, RUBBLE_BEND = 300;
    /** Height difference (blocks) within which pile and ground blend at the foot. */
    private static final double FOOT = 28;

    /** Chances on the sea floor, where the crust is thin; the highest ground a sea volcano may stand near (coasts stay put). */
    static final double SEA_ARC_CHANCE = 1, SEA_RIFT_CHANCE = 0.7, SEA_GROUND = -45;
    static final double SEA_ARC_SHIELDS = 0.1, SEA_RIFT_SHIELDS = 0.3;
    /** Radius range (blocks) of steep sea volcanoes: most stay small, few get a radius near the upper end. */
    static final double SEA_R0 = 480, SEA_R1 = 1700;
    /** Share of its height by which the oldest sea volcano has sunk; age from which waves have cut one down that stood above the sea. */
    static final double SINK = 0.4, PLANED = 0.6;

    /** Share of its height by which a sea volcano has sunk: a quarter at once, as its weight bends the thin crust, the rest as it cools. */
    static double sinking(double age) {
        return SINK * (0.25 + 0.75 * age);
    }

    /** Spacing of possible hotspots (blocks), chance of one, volcanoes in its line, blocks between them on a slow and a fast plate. */
    static final int HOT_CELL = 40960, HOT_LINE = 7;
    static final double HOT_CHANCE = 0.6, HOT_STEP0 = 2400, HOT_STEP1 = 4500, HOT_R0 = 1500, HOT_R1 = 3200;

    /**
     * Hotspots under land (G4.1.1.4), far fewer than under the sea: spacing (blocks), at most one in each cell; how many places are
     * tried in a cell, and how many volcanoes must fit there. Vents stay further from a plate border than any other volcano.
     */
    static final int LAND_CELL = 204800, LAND_TRIES = 500, LAND_LINE = 5, LAND_LEAST = 2;
    static final double LAND_STEP0 = 4200, LAND_STEP1 = 6000, LAND_BORDER = Plates.ARC_OFF + Plates.ARC_W;
    /** Radius range (blocks) of those shields, share of shields, share of its height the oldest has lost; how far (radii) all ground is dry land. */
    static final double LAND_R0 = 2800, LAND_R1 = 3600, LAND_SHIELDS = 0.92, LAND_WORN = 0.4, LAND_DRY = 1.3;
    private static final double[] LAND_RINGS = {0.5, LAND_DRY, 0.9, 1.1, 0.7};
    /** No ground it covers is higher (blocks), and on average none above {@link #GROUND_HI}: never on a high range. */
    static final double LAND_HI = 650;
    /** Share of a cell at its edges where no line starts, so that lines of two cells stay apart. */
    static final double LAND_EDGE = 0.14;
    /** Land (km2) a line may shut in at most ({@link #dammed}). */
    static final double LAND_DAMMED = 4;
    /** Land (km2) round a line, out to {@link #HOLLOW_REACH} radii, that may lie in hollows that were there before ({@link #hollows}). */
    static final double LAND_HOLLOW = 35, HOLLOW_REACH = 1.6;
    /** No line gets further than this from the cell it starts in (blocks). */
    private static final double LAND_REACH = LAND_LINE * (LAND_STEP1 + 600) + LAND_R1 * 2.5;
    /** Tools and tests switch the hotspots under land off to compare. */
    public static volatile boolean LAND_HOTSPOTS = true;

    /** What feeds a volcano. */
    public enum Source { ARC, RIFT, HOTSPOT }

    /** Vent, ground level it grows from, height and radius of the pile, crater radius and depth, age 0 (fresh) .. 1 (long dead).
     *  {@code sea}: stands on the sea floor; {@code cut}: height waves planed it down to before it sank, or infinity.
     *  {@code id} only shifts the noise and may be shared; {@code key} is unique in a world ({@link #key}). */
    public record Volcano(double x, double z, boolean shield, Source source, boolean sea, double base, double height, double radius,
                          double crater, double depth, double age, double cut, int id, long key) {
        public boolean rift() {
            return source == Source.RIFT;
        }

        /** Whether waves cut its top flat. */
        public boolean flat() {
            return cut < 0;
        }

        /** Height of the fresh pile over {@link #base} at distance r; goes on falling past the radius. */
        public double profile(double r) {
            if (r >= crater) return slope(r);
            double t = r / crater;
            return slope(crater) - depth * (shield ? 1 - t * t * t * t : 1 - t * t);
        }

        /** How far the ground at distance r has sunk with the cooling crust since the volcano was fresh. */
        double sunk(double r) {
            if (!sea || flat() || r >= radius) return 0;
            double t = r / radius, share = shield ? 1 - Math.pow(t, 1.6) : (1 + TAIL) * Math.exp(-1.5 * t) - TAIL;
            return height * sinking(age) / (1 - sinking(age)) * share;
        }

        /** The age its streams show: islands lie in wet sea wind, so theirs cut deep valleys sooner. */
        double wornAge() {
            return sea ? 1 - 0.7 * Math.pow(1 - age, 1.6) : age;
        }

        private double slope(double r) {
            double t = r / radius, past = Math.max(0, r - radius), rubble = RUBBLE * past * past / (past + RUBBLE_BEND);
            // Steep: thick lava and ash near the vent, steepest at the top. Shield: runny lava, a low dome.
            return (shield ? height * (1 - Math.pow(t, 1.6)) : height * ((1 + TAIL) * Math.exp(-1.5 * t) - TAIL)) - rubble;
        }
    }

    private static final double TAIL = 1 / (Math.exp(1.5) - 1);
    private static final Volcano[] NONE = {};

    private final WorldNoise wn;
    private final long seed;
    private final ConcurrentHashMap<Long, Volcano[]> vents = new ConcurrentHashMap<>(), lines = new ConcurrentHashMap<>(), landLines = new ConcurrentHashMap<>();
    /** {@link #near} of the grid cells asked for last, by the low bits of their position. Others are put together again, always the same. */
    private final Near[] near = new Near[NEAR * NEAR];
    private static final int NEAR = 64;
    private record Near(int cx, int cz, Volcano[] volcanoes) {}

    Volcanoes(WorldNoise wn) {
        this.wn = wn;
        seed = Simplex.mix(wn.seed ^ 0x564F4C43L);
    }

    /** The volcano whose vent lies in a grid cell, or an empty array. */
    Volcano[] vent(int cx, int cz) {
        long key = ((long) cx << 32) ^ (cz & 0xFFFFFFFFL);
        Volcano[] v = vents.get(key);
        if (v == null) vents.put(key, v = open(cx, cz));
        return v;
    }

    private Volcano[] open(int cx, int cz) {
        double x = (cx + 0.5 + JITTER * (hash(1, cx, cz) - 0.5)) * CELL, z = (cz + 0.5 + JITTER * (hash(2, cx, cz) - 0.5)) * CELL;
        double[] p = RangeField.beltCoords(wn, x, z);
        Plates.Melt melt = wn.plates.melt(p[0], p[1]);
        double arc = ARC_CHANCE * melt.arc(), rift = RIFT_CHANCE * melt.rift(), luck = hash(3, cx, cz);
        double seaArc = SEA_ARC_CHANCE * melt.arc(), seaRift = SEA_RIFT_CHANCE * melt.rift();
        if (luck < Math.max(seaArc, seaRift)) {
            boolean ridge = seaRift > seaArc;
            boolean dome = hash(4, cx, cz) < (ridge ? SEA_RIFT_SHIELDS : SEA_ARC_SHIELDS);
            Volcano[] v = atSea(x, z, ridge ? Source.RIFT : Source.ARC, dome, hash(6, cx, cz), 1, cx, cz, cx * 31 + cz);
            if (v.length > 0) return v;
        }
        if (luck >= Math.max(arc, rift)) return NONE;
        boolean onRift = rift > arc, shield = hash(4, cx, cz) < (onRift ? RIFT_SHIELDS : ARC_SHIELDS);
        double size = hash(5, cx, cz), age = hash(6, cx, cz), steep = hash(7, cx, cz);
        double radius = shield ? Grid.lerp(SHIELD_R0, SHIELD_R1, size) : Grid.lerp(STEEP_R0, STEEP_R1, size);
        double height = radius * (shield ? Grid.lerp(0.075, 0.1, steep) : Grid.lerp(0.27, 0.34, steep)) * (1 - 0.2 * age);
        double crater = shield ? radius * Grid.lerp(0.08, 0.14, hash(8, cx, cz)) : Grid.lerp(110, 190, hash(8, cx, cz));
        double depth = shield ? Grid.lerp(25, 50, hash(9, cx, cz)) : crater * Grid.lerp(0.4, 0.6, hash(9, cx, cz));
        double base = 0;
        for (int k = 0; k < 9; k++) {
            double a = k * Math.PI / 4, r = k == 8 ? 0 : radius * 0.5;
            base += Terrain.ground(wn, wn.settings, x + r * Math.cos(a), z + r * Math.sin(a), 0) / 9;
        }
        if (base < GROUND_LO || base > GROUND_HI) return NONE;
        return new Volcano[]{new Volcano(x, z, shield, onRift ? Source.RIFT : Source.ARC, false, base, height, radius, crater, depth, age, Double.POSITIVE_INFINITY, cx * 31 + cz, key(0, cx, cz))};
    }

    /** A volcano on the sea floor, or none if the coast or the shelf is too close. {@code k}, a, b: where its random numbers come from. */
    private Volcano[] atSea(double x, double z, Source source, boolean shield, double age, int k, int a, int b, int id) {
        double size = hash(10 * k + 5, a, b), steep = hash(10 * k + 7, a, b), wide = hash(10 * k + 8, a, b), deep = hash(10 * k + 9, a, b);
        boolean hot = source == Source.HOTSPOT;
        double radius = !shield ? Grid.lerp(SEA_R0, SEA_R1, Math.pow(size, 2.5))
                : hot ? Grid.lerp(HOT_R0, HOT_R1, size) : Grid.lerp(HOT_R0, SHIELD_R1, size * size);
        double fresh = radius * (shield ? hot ? Grid.lerp(0.1, 0.14, steep) : Grid.lerp(0.07, 0.1, steep) : Grid.lerp(0.24, 0.32, steep));
        double base = 0;
        for (int i = 0; i < 9; i++) {
            double t = i * Math.PI / 4, r = i == 8 ? 0 : radius * 0.8;
            double g = Terrain.ground(wn, wn.settings, x + r * Math.cos(t), z + r * Math.sin(t), 0);
            if (g > SEA_GROUND) return NONE;
            base += g / 9;
        }
        double crater = shield ? radius * Grid.lerp(0.08, 0.14, wide) : Math.min(radius * 0.16, Grid.lerp(90, 190, wide));
        double depth = shield ? Grid.lerp(25, 50, deep) : crater * Grid.lerp(0.4, 0.6, deep);
        // The crust under an old volcano cools and sinks. One that stood above the sea was planed off by waves first.
        boolean flat = age > PLANED && base + fresh > 15;
        double cut = flat ? -10 - 120 * (age - PLANED) : Double.POSITIVE_INFINITY;
        return new Volcano[] {new Volcano(x, z, shield, source, true, base, fresh * (1 - sinking(age)), radius, crater, flat ? 0 : depth, age, cut, id, key(hot ? k : 0, a, b))};
    }

    /** The line of volcanoes a hotspot has left on the plate drifting over it: the further the plate has carried one, the older. */
    private Volcano[] line(int cx, int cz) {
        long key = ((long) cx << 32) ^ (cz & 0xFFFFFFFFL);
        Volcano[] known = lines.get(key);
        if (known != null) return known;
        List<Volcano> out = new ArrayList<>();
        if (hash(100, cx, cz) < HOT_CHANCE) {
            double x = (cx + hash(101, cx, cz)) * HOT_CELL, z = (cz + hash(102, cx, cz)) * HOT_CELL;
            double[] p = RangeField.beltCoords(wn, x, z);
            Plates.Plate plate = wn.plates.plateAt(p[0], p[1]);
            for (int k = 0; k < HOT_LINE; k++) {
                int h = 11 + k; // its own block of random numbers
                double a = 2 * Math.PI * hash(10 * h, cx, cz), r = 600 * hash(10 * h + 1, cx, cz);
                double age = Grid.clamp((k + 0.6 * hash(10 * h + 2, cx, cz)) / (HOT_LINE - 1), 0, 1);
                for (Volcano v : atSea(x + r * Math.cos(a), z + r * Math.sin(a), Source.HOTSPOT, hash(10 * h + 3, cx, cz) < 0.7, age, h, cx, cz, cx * 131 + cz * 17 + k * 7 + 5000)) out.add(v);
                double[] v = wn.plates.drift(plate, p[0], p[1]);
                double speed = Math.hypot(v[0], v[1]);
                if (speed < 0.05) break;
                double step = Grid.lerp(HOT_STEP0, HOT_STEP1, Grid.clamp(speed, 0, 1));
                x += step * v[0] / speed;
                z += step * v[1] / speed;
                p = RangeField.beltCoords(wn, x, z);
                if (!plate.equals(wn.plates.plateAt(p[0], p[1]))) break; // the plate ends here, and its line with it
            }
        }
        lines.put(key, known = out.toArray(NONE));
        return known;
    }

    /** Where the numbers {@code k} of {@link #key} begin for hotspots under land: their cells are others than those of the sea. */
    private static final int LAND_KEY = 64;

    /** A number no other volcano of the world has: its grid cell, and its place in the line ({@code k} > 0) if a hotspot made it. */
    static long key(int k, int cx, int cz) {
        return (long) k << 56 | (cx & 0xFFFFFFFL) << 28 | cz & 0xFFFFFFFL;
    }

    /** The line of volcanoes a hotspot has left on land, or none: the first place tried in the cell where enough of them fit. */
    private Volcano[] landLine(int cx, int cz) {
        long key = ((long) cx << 32) ^ (cz & 0xFFFFFFFFL);
        Volcano[] known = landLines.get(key);
        if (known != null) return known;
        List<Volcano> out = new ArrayList<>();
        for (int t = 0; t < LAND_TRIES && out.size() < LAND_LEAST; t++) {
            out.clear();
            int h = 1000 + 100 * t; // its own block of random numbers
            double u = hash(h, cx, cz), w = hash(h + 1, cx, cz);
            if (Math.min(u, w) < LAND_EDGE || Math.max(u, w) > 1 - LAND_EDGE) continue;
            double x = (cx + u) * LAND_CELL, z = (cz + w) * LAND_CELL;
            double[] p = RangeField.beltCoords(wn, x, z);
            Plates.Plate plate = wn.plates.plateAt(p[0], p[1]);
            for (int k = 0; k < LAND_LINE; k++) {
                double a = 2 * Math.PI * hash(h + 10 * k + 10, cx, cz), r = 600 * hash(h + 10 * k + 11, cx, cz);
                Volcano v = onLand(x + r * Math.cos(a), z + r * Math.sin(a), k, h + 10 * k + 12, cx, cz);
                if (v != null) out.add(v);
                else if (k == 0) break; // the youngest one is what a player comes to see
                double[] d = wn.plates.drift(plate, p[0], p[1]);
                double speed = Math.hypot(d[0], d[1]);
                if (speed < 0.05) break;
                double step = Grid.lerp(LAND_STEP0, LAND_STEP1, Grid.clamp(speed, 0, 1));
                x += step * d[0] / speed;
                z += step * d[1] / speed;
                p = RangeField.beltCoords(wn, x, z);
                if (!plate.equals(wn.plates.plateAt(p[0], p[1]))) break;
            }
            if (out.size() < LAND_LEAST) continue;
            double[] hollow = hollows(out.toArray(NONE));
            if (hollow[0] > LAND_DAMMED || hollow[1] > LAND_HOLLOW) out.clear();
        }
        landLines.put(key, known = out.size() < LAND_LEAST ? NONE : out.toArray(NONE));
        return known;
    }

    /** The k-th volcano of a hotspot under land, or null where a plate border, water, high ground or another volcano is too close. */
    private Volcano onLand(double x, double z, int k, int h, int cx, int cz) {
        double[] p = RangeField.beltCoords(wn, x, z);
        if (wn.plates.borderDistance(p[0], p[1]) < LAND_BORDER) return null;
        boolean shield = hash(h, cx, cz) < LAND_SHIELDS;
        double size = hash(h + 1, cx, cz), steep = hash(h + 2, cx, cz), wide = hash(h + 3, cx, cz), deep = hash(h + 4, cx, cz);
        double age = Grid.clamp((k + 0.6 * hash(h + 5, cx, cz)) / (LAND_LINE - 1), 0, 1);
        double radius = shield ? Grid.lerp(LAND_R0, LAND_R1, size) : Grid.lerp(STEEP_R0, STEEP_R1, 0.5 + 0.5 * size);
        double height = radius * (shield ? Grid.lerp(0.09, 0.11, steep) : Grid.lerp(0.27, 0.34, steep)) * (1 - LAND_WORN * age);
        double crater = shield ? radius * Grid.lerp(0.08, 0.14, wide) : Grid.lerp(110, 190, wide);
        double depth = shield ? Grid.lerp(25, 50, deep) : crater * Grid.lerp(0.4, 0.6, deep);
        double base = Terrain.ground(wn, wn.settings, x, z, 0) / 9;
        if (base * 9 < GROUND_LO || base * 9 > LAND_HI) return null;
        for (int ring = 0; ring < LAND_RINGS.length; ring++) for (int i = 0, n = ring == 0 ? 8 : 24; i < n; i++) {
            double t = i * 2 * Math.PI / n, r = radius * LAND_RINGS[ring];
            double g = Terrain.ground(wn, wn.settings, x + r * Math.cos(t), z + r * Math.sin(t), 0);
            if (g < GROUND_LO || r < radius && g > LAND_HI) return null;
            if (ring == 0) base += g / 9;
        }
        if (base > GROUND_HI) return null;
        // The others were here first: they stay as they are.
        int vx = (int) Math.floor(x / CELL), vz = (int) Math.floor(z / CELL);
        for (int dz = -2; dz <= 2; dz++) for (int dx = -2; dx <= 2; dx++) for (Volcano o : vent(vx + dx, vz + dz)) if (Math.hypot(o.x - x, o.z - z) < 1.1 * (o.radius + radius)) return null;
        Volcano v = new Volcano(x, z, shield, Source.HOTSPOT, false, base, height, radius, crater, depth, age, Double.POSITIVE_INFINITY, cx * 263 + cz * 37 + k * 7 + 90000, key(LAND_KEY + k, cx, cz));
        // Lava runs further on some sides: where it does, it must not get to the sea either.
        for (double r = LAND_DRY + 0.05; r < 1.6; r += 0.05) for (int i = 0; i < 48; i++) {
            double t = i * Math.PI / 24, px = x + r * radius * Math.cos(t), pz = z + r * radius * Math.sin(t);
            if (base + v.profile(distance(v, px, pz)) > -FOOT && Terrain.ground(wn, wn.settings, px, pz, 0) < GROUND_LO) return null;
        }
        return v;
    }

    /** Grid (blocks) on which {@link #hollows} looks, and how far round the line. */
    private static final int DAM_CELL = 512, DAM_ROUND = 10240;

    /**
     * Land (km2) that a line shuts in: hollows at least 25 blocks deeper than without it, craters left out. The plan's rivers cross a
     * wide hollow at one level, straight and side by side, so a line must not close a valley.
     */
    double dammed(Volcano[] line) {
        return hollows(line)[0];
    }

    /**
     * {@link #dammed}, and the land (km2) round the line that lay 25 blocks or more deep in a hollow without it. In a wide old hollow the straight
     * rivers are there already, and a volcano turns them along its foot: a straight canyon wall 1.5 km long (seed 42, -161900, -333570).
     */
    double[] hollows(Volcano[] line) {
        double x0 = 1e18, z0 = 1e18, x1 = -1e18, z1 = -1e18;
        for (Volcano v : line) { x0 = Math.min(x0, v.x); z0 = Math.min(z0, v.z); x1 = Math.max(x1, v.x); z1 = Math.max(z1, v.z); }
        int i0 = (int) Math.floor((x0 - DAM_ROUND) / DAM_CELL), j0 = (int) Math.floor((z0 - DAM_ROUND) / DAM_CELL);
        int w = (int) Math.ceil((x1 + DAM_ROUND) / DAM_CELL) - i0, d = (int) Math.ceil((z1 + DAM_ROUND) / DAM_CELL) - j0, shut = 0, hollow = 0;
        double[] before = new double[w * d], after = new double[w * d];
        boolean[] crater = new boolean[w * d], round = new boolean[w * d];
        for (int c = 0; c < w * d; c++) {
            double x = (i0 + c % w + 0.5) * DAM_CELL, z = (j0 + c / w + 0.5) * DAM_CELL;
            before[c] = Terrain.ground(wn, wn.settings, x, z, 0);
            after[c] = grow(line, x, z, before[c]);
            for (Volcano v : line) {
                double r = Math.hypot(x - v.x, z - v.z);
                if (r < 1.3 * v.crater) crater[c] = true;
                if (r < HOLLOW_REACH * v.radius) round[c] = true;
            }
        }
        double[] old = fill(before, w, d), now = fill(after, w, d);
        for (int c = 0; c < w * d; c++) {
            if (!crater[c] && now[c] - after[c] > 25 && now[c] - old[c] > 25) shut++;
            if (round[c] && old[c] - before[c] > 25) hollow++;
        }
        double km2 = (DAM_CELL / 1000.0) * (DAM_CELL / 1000.0);
        return new double[] {shut * km2, hollow * km2};
    }

    /** Heights at which water would stand (Priority-Flood); it leaves at the grid's edge and in the sea. */
    private static double[] fill(double[] h, int w, int d) {
        double[] out = new double[h.length];
        java.util.Arrays.fill(out, Double.NaN);
        java.util.PriorityQueue<double[]> open = new java.util.PriorityQueue<>((a, b) -> Double.compare(a[0], b[0]));
        for (int c = 0; c < h.length; c++) if (h[c] <= 0 || c % w == 0 || c % w == w - 1 || c < w || c >= h.length - w) { out[c] = h[c]; open.add(new double[] {h[c], c}); }
        while (!open.isEmpty()) {
            double[] e = open.poll();
            int c = (int) e[1];
            for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
                int i = c % w + dx, j = c / w + dz;
                if (i < 0 || j < 0 || i >= w || j >= d || !Double.isNaN(out[j * w + i])) continue;
                out[j * w + i] = Math.max(e[0], h[j * w + i]);
                open.add(new double[] {out[j * w + i], j * w + i});
            }
        }
        return out;
    }

    /** Volcanoes of the hotspots under land that may stand in or reach into a block rectangle. */
    private List<Volcano> landLines(double x0, double z0, double x1, double z1) {
        List<Volcano> out = new ArrayList<>();
        if (!LAND_HOTSPOTS) return out;
        for (int cz = (int) Math.floor((z0 - LAND_REACH) / LAND_CELL); cz <= Math.floor((z1 + LAND_REACH) / LAND_CELL); cz++)
            for (int cx = (int) Math.floor((x0 - LAND_REACH) / LAND_CELL); cx <= Math.floor((x1 + LAND_REACH) / LAND_CELL); cx++) java.util.Collections.addAll(out, landLine(cx, cz));
        return out;
    }

    private double hash(int k, int cx, int cz) {
        return Simplex.hash01(seed + k, cx, cz);
    }

    /** Volcanoes that may reach into the grid cell of a point. */
    private Volcano[] near(double bx, double bz) {
        if (!ENABLED) return NONE;
        int cx = (int) Math.floor(bx / CELL), cz = (int) Math.floor(bz / CELL);
        int slot = (cz & NEAR - 1) * NEAR + (cx & NEAR - 1);
        Near known = near[slot];
        if (known != null && known.cx == cx && known.cz == cz) return known.volcanoes;
        List<Volcano> out = new ArrayList<>();
        for (int dz = -2; dz <= 2; dz++) for (int dx = -2; dx <= 2; dx++) for (Volcano w : vent(cx + dx, cz + dz)) if (reaches(w, cx, cz)) out.add(w);
        int hx = (int) Math.floor(bx / HOT_CELL), hz = (int) Math.floor(bz / HOT_CELL);
        for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) for (Volcano w : line(hx + dx, hz + dz)) if (reaches(w, cx, cz)) out.add(w);
        for (Volcano w : landLines(cx * (double) CELL, cz * (double) CELL, (cx + 1.0) * CELL, (cz + 1.0) * CELL)) if (reaches(w, cx, cz)) out.add(w);
        Volcano[] v = out.isEmpty() ? NONE : out.toArray(NONE);
        near[slot] = new Near(cx, cz, v);
        return v;
    }

    private static boolean reaches(Volcano w, int cx, int cz) {
        double ox = Math.max(0, Math.max(cx * (double) CELL - w.x, w.x - (cx + 1.0) * CELL)), oz = Math.max(0, Math.max(cz * (double) CELL - w.z, w.z - (cz + 1.0) * CELL));
        return Math.hypot(ox, oz) < w.radius * REACH * (1 + WOBBLE);
    }

    /** How far from round a volcano is: share of the distance from the vent. */
    private static final double WOBBLE = 0.22;

    /** Distance from the vent as the lava ran: flows went further on some sides, so no volcano is a circle. */
    private double distance(Volcano v, double bx, double bz) {
        double dx = bx - v.x, dz = bz - v.z, r = Math.hypot(dx, dz);
        if (r >= v.radius * REACH * (1 + WOBBLE) || r == 0) return r;
        double f = 1.3 / v.radius;
        double w = wn.hills.fbm(dx * f + v.id * 17.3, dz * f - v.id * 5.9, 3);
        return r * (1 + WOBBLE * Grid.clamp(w, -1, 1) * Grid.smoothstep(0, 0.35, r / v.radius));
    }

    /** Ground at height h with the volcanoes near the point piled up on it. */
    double grow(double bx, double bz, double h) {
        return grow(near(bx, bz), bx, bz, h);
    }

    private double grow(Volcano[] volcanoes, double bx, double bz, double h) {
        for (Volcano v : volcanoes) {
            double r = distance(v, bx, bz), fade = 1 - Grid.smoothstep(FADE, REACH, r / v.radius);
            if (fade <= 0) continue;
            double rough = 3 + 7 * v.age;
            double pile = v.base + v.profile(r);
            if (v.flat()) {
                double e = Math.max(0, FOOT - Math.abs(pile - v.cut));
                pile = Math.min(pile, v.cut) - e * e / (4 * FOOT);
                rough = 5;
            }
            pile += rough * wn.detail.fbm(bx / 260, bz / 260, 3);
            double k = Math.max(0, FOOT - Math.abs(pile - h));
            h += fade * (Math.max(pile, h) + k * k / (4 * FOOT) - h);
        }
        return h;
    }

    /** 0..1: how far a volcano's rock covers the ground here; {@code edge} makes the outline ragged. */
    double rock(double bx, double bz, double edge) {
        double cover = 0;
        for (Volcano v : near(bx, bz)) cover = Math.max(cover, 1 - Grid.smoothstep(0.8, 1.05, distance(v, bx, bz) / v.radius + edge));
        return cover;
    }

    /**
     * How the volcanoes of a region wear, per cell. {@code age}: the age their streams show (fades to {@link #PLAIN} at the foot).
     * On sea volcanoes, else null: {@code sunk}, how far the ground has sunk ({@link Volcano#sunk}), and {@code strength}, by
     * how much the rock is harder than other volcanic rock.
     */
    record Wear(float[] age, float[] sunk, float[] strength) {}

    /** Null without volcanoes. */
    Wear wear(RegionMaps m) {
        float[] ages = null, sunk = null, strength = null;
        for (int c = 0; c < m.height.length; c++) {
            double bx = (m.globalI(c) + 0.5) * m.cellSize, bz = (m.globalJ(c) + 0.5) * m.cellSize;
            for (Volcano v : near(bx, bz)) {
                double r = distance(v, bx, bz), on = 1 - Grid.smoothstep(0.7, 1.1, r / v.radius);
                if (on <= 0) continue;
                if (ages == null) { ages = new float[m.height.length]; java.util.Arrays.fill(ages, (float) PLAIN); }
                ages[c] += (float) (on * (v.wornAge() - ages[c]));
                if (!v.sea) continue;
                if (sunk == null) {
                    sunk = new float[m.height.length];
                    strength = new float[m.height.length];
                    java.util.Arrays.fill(strength, 1);
                }
                sunk[c] = Math.max(sunk[c], (float) v.sunk(r));
                strength[c] += (float) (on * (strength(v, bx, bz) - strength[c]));
            }
        }
        return ages == null ? null : new Wear(ages, sunk, strength);
    }

    /** Hardness of loose ash and of thick lava, as a share of plain volcanic rock. */
    static final double ASH = 0.45, LAVA = 1.2;

    /** Lava and ash run down the flanks in tongues: the sea and the streams eat into the ash and leave the lava standing. */
    private double strength(Volcano v, double bx, double bz) {
        double dx = bx - v.x, dz = bz - v.z, r = Math.hypot(dx, dz) + 1;
        double way = 1.6 / r + 0.5 / v.radius; // mostly the direction from the vent, a little the place
        double lava = wn.detail.fbm(dx * way + v.id * 3.7, dz * way - v.id * 7.1, 3);
        return Grid.lerp(ASH, LAVA, Grid.smoothstep(-0.25, 0.25, lava));
    }

    /** The age at which a volcano wears as the land around it does. */
    static final double PLAIN = 0.35;
    /** How much faster than other land the streams of the oldest volcanoes have cut, and of the youngest. */
    static final double OLD_CARVING = 40, YOUNG_CARVING = 0.25;

    static double carving(double age) {
        return age >= PLAIN ? Math.pow(OLD_CARVING, (age - PLAIN) / (1 - PLAIN)) : Math.pow(YOUNG_CARVING, (PLAIN - age) / PLAIN);
    }

    /** Share of the usual sediment that settles in hollows: rain sinks into fresh lava, so a young crater stays open. */
    static float infill(double age) {
        return (float) Grid.smoothstep(0, PLAIN, age);
    }

    /** All volcanoes whose vent lies in a block rectangle (tools, tests). */
    public List<Volcano> in(double x0, double z0, double x1, double z1) {
        List<Volcano> out = new ArrayList<>();
        for (int cz = (int) Math.floor(z0 / CELL); cz <= Math.floor(z1 / CELL); cz++) for (int cx = (int) Math.floor(x0 / CELL); cx <= Math.floor(x1 / CELL); cx++)
            for (Volcano v : vent(cx, cz)) if (v.x >= x0 && v.x < x1 && v.z >= z0 && v.z < z1) out.add(v);
        for (int cz = (int) Math.floor(z0 / HOT_CELL) - 1; cz <= Math.floor(z1 / HOT_CELL) + 1; cz++) for (int cx = (int) Math.floor(x0 / HOT_CELL) - 1; cx <= Math.floor(x1 / HOT_CELL) + 1; cx++)
            for (Volcano v : line(cx, cz)) if (v.x >= x0 && v.x < x1 && v.z >= z0 && v.z < z1) out.add(v);
        for (Volcano v : landLines(x0, z0, x1, z1)) if (v.x >= x0 && v.x < x1 && v.z >= z0 && v.z < z1) out.add(v);
        return out;
    }
}
