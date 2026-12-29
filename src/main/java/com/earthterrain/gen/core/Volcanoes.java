package com.earthterrain.gen.core;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Volcanoes (G4.1.1.1, G4.1.1.2, shapes only): vents open where the plates melt rock ({@link Plates#melt}) and, in the sea,
 * also where a plate drifts over a hotspot. Each piles up a volcano on the ground or sea floor around it before erosion, so rivers, ice and slopes wear it like all other land. How long that has gone on is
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

    /** What feeds a volcano. */
    public enum Source { ARC, RIFT, HOTSPOT }

    /** Vent, ground level it grows from, height and radius of the pile, crater radius and depth, age 0 (fresh) .. 1 (long dead).
     *  {@code sea}: stands on the sea floor; {@code cut}: height waves planed it down to before it sank, or infinity. */
    public record Volcano(double x, double z, boolean shield, Source source, boolean sea, double base, double height, double radius,
                          double crater, double depth, double age, double cut, int id) {
        public boolean rift() {
            return source == Source.RIFT;
        }

        /** Whether waves cut its top flat. */
        public boolean flat() {
            return cut < 0;
        }

        /** Height of the fresh pile over {@link #base} at distance r; goes on falling past the radius. */
        double profile(double r) {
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
    private final ConcurrentHashMap<Long, Volcano[]> vents = new ConcurrentHashMap<>(), lines = new ConcurrentHashMap<>();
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
        return new Volcano[]{new Volcano(x, z, shield, onRift ? Source.RIFT : Source.ARC, false, base, height, radius, crater, depth, age, Double.POSITIVE_INFINITY, cx * 31 + cz)};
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
        return new Volcano[] {new Volcano(x, z, shield, source, true, base, fresh * (1 - sinking(age)), radius, crater, flat ? 0 : depth, age, cut, id)};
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
        for (Volcano v : near(bx, bz)) {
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
        return out;
    }
}
