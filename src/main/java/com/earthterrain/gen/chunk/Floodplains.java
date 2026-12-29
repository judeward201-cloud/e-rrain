package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.BiomeId;
import com.earthterrain.gen.core.Grid;
import com.earthterrain.gen.core.Simplex;
import java.util.ArrayList;
import java.util.List;

/**
 * The low land beside big slow rivers (G1.7.1): natural levees along both banks, wet backswamps with standing water behind
 * them, and oxbow lakes ({@link Oxbows}). Works on dry columns only, after rivers and lakes are drawn, so it never changes a channel
 * or its water.
 *
 * <p>Everything is a product of smooth values read from the river pieces round the column (width, fall, level), the ground's height
 * over the river and noise fixed by the seed, so it fades in and out with the valley and does not depend on chunk or region.
 * Standing water is level: its top is the river's whole block level, and it only lies where the zone is strong; in the weaker
 * fringe round it the ground is held at that level or higher.
 */
final class Floodplains {
    /** Tools and tests switch these off to compare. */
    static volatile boolean ENABLED = true, OXBOWS = true;

    /** River pieces further than this from the column (their middle line) have no say. */
    private static final double REACH = 240;
    /** A river counts from the first half-width, fully from the second. */
    static final double WIDE_LO = 9, WIDE_HI = 15;
    /** Mean fall of the river (blocks per block) up to which it is slow, and from which it has no floodplain. */
    private static final double SLOW = 0.012, STEEP = 0.03;
    /** Share of the zone's strength from which standing water may lie, and below which the ground is only held up. */
    private static final double WET = 0.6, HELD = 0.4;
    /** Distances from the river's edge where the backswamp thins out. */
    private static final double FAR_LO = 110, FAR_HI = 160;
    /** Ground this high over the river is no longer lowered to the backswamp: over a shorter rise it ended in a bluff at the valley side. */
    private static final double HIGH = 16;
    /** Top of the levee this far from the water. */
    private static final double CREST = 13;

    private final ColumnSampler cs;
    private final Simplex noise;
    /** What {@link #segs} was made from. */
    private Object from;
    private double[][] segs;
    private boolean wide;
    /** Highest water of the wide rivers. */
    private double highest;
    private Oxbows.Found found = NONE;
    private static final Oxbows.Found NONE = new Oxbows.Found(List.of(), List.of());
    private final Splays splays = new Splays();
    /** The floodplain's strength at the column, 0 to 1. */
    private double strength;

    /** For the column of the last {@link #apply}: blocks of levee added, strength of the backswamp, in an oxbow lake. */
    double levee, swamp;
    /** Sand of a crevasse splay ({@link Splays}) on the column, 0 to 1. */
    double sand;
    boolean oxbow;
    /** Top of the standing water, or MIN_VALUE; {@link #near}: such water may lie beside the column, with its top at {@link #top}. */
    int water, top;
    boolean near;

    Floodplains(ColumnSampler cs) {
        this.cs = cs;
        this.noise = cs.rm.noise().surface;
    }

    private void prepare(Object segments, int x, int z) {
        if (from == segments) return;
        from = segments;
        List<double[]> all = cs.debugSegments();
        segs = all.toArray(new double[0][]);
        wide = false;
        highest = 0;
        for (double[] s : segs) if (Math.max(s[6], s[7]) > WIDE_LO && Math.max(s[4], s[5]) > 1) {
            wide = true;
            highest = Math.max(highest, Math.max(s[4], s[5]));
        }
        found = wide ? Oxbows.near(cs) : NONE;
    }

    /**
     * Height of the ground (over the sea) with the floodplain's features, {@code h} where there are none.
     * @param e distance from the nearest river's edge  @param lakeFade 0 beside a lake, 1 away from lakes
     */
    double apply(Object segments, int x, int z, double h, double e, double temp, double rain, java.util.function.DoubleSupplier lakeFade) {
        prepare(segments, x, z);
        levee = swamp = sand = strength = 0;
        oxbow = near = false;
        water = Integer.MIN_VALUE;
        if (!wide || e > FAR_HI + 20) return h;
        double px = x + 0.5, pz = z + 0.5, out = 1e9, lakeTop = 0;
        if (OXBOWS) for (Oxbows.Lake l : found.lakes()) {
            double o = l.outside(px, pz, noise);
            if (o < out) { out = o; lakeTop = l.top(); }
        }
        // Both ends of the old loop are silted up toward the river.
        out += 14 * (1 - Grid.smoothstep(6, 18, e));
        h = zone(x, z, px, pz, h, e, out, rain, lakeFade);
        if (Splays.ENABLED && strength > 0) for (Splays.Splay s : found.splays()) {
            h = splays.shape(s, px, pz, h, e, strength * Grid.smoothstep(8, 24, out), noise);
            if (splays.sand <= 0 && splays.gap <= 0) continue;
            sand = Math.max(sand, splays.sand);
            levee *= 1 - splays.gap;
            swamp *= 1 - Math.min(1, 1.5 * splays.sand);
            if (h >= top - 1) water = Integer.MIN_VALUE; // the fan filled the pond
        }
        if (out >= 40) return h;
        // An oxbow lake keeps its own level, and its shore is flush with the water before it meets the ground.
        if (out <= 0) {
            h = lakeTop - 0.5 - Math.min(4.5, 1 + 0.55 * -out);
            water = ColumnSampler.SEA_TOP + (int) lakeTop;
            oxbow = true;
        } else {
            h = Math.min(h, lakeTop - 1 + Math.max(0, out - 1.5) * 0.35 + out * out / 90);
            if (out < 12) h = Math.max(h, lakeTop - 0.99 - 0.4 * Math.max(0, out - 4));
        }
        if (out < 4) { near = true; top = (int) lakeTop; }
        return h;
    }

    /** Levees and backswamps. */
    private double zone(int x, int z, double px, double pz, double h, double e, double out, double rain, java.util.function.DoubleSupplier lakeFade) {
        if (h > highest + HIGH) return h;
        double kM = 0, kMM = 0, kD = 0, w0 = 0, w1 = 0, w2 = 0, eMain = 1e9, eSide = 1e9;
        for (double[] s : segs) {
            double dx = s[2] - s[0], dz = s[3] - s[1], len2 = dx * dx + dz * dz;
            double t = len2 > 0 ? Grid.clamp(((px - s[0]) * dx + (pz - s[1]) * dz) / len2, 0, 1) : 0;
            double qx = s[0] + dx * t - px, qz = s[1] + dz * t - pz, d2 = qx * qx + qz * qz;
            if (d2 >= REACH * REACH) continue;
            double hw = s[6] + (s[7] - s[6]) * t, off = Math.max(0, Math.sqrt(d2) - hw);
            double m = Grid.smoothstep(WIDE_LO, WIDE_HI, hw);
            if (m < 1) eSide = Math.min(eSide, off + 40 * m);
            if (m <= 0) continue;
            eMain = Math.min(eMain, off + 60 * (1 - m));
            double len = Math.sqrt(len2), fall = 1 - d2 / (REACH * REACH), k = fall * fall * len * m;
            kM += k;
            kMM += k * m;
            kD += len > 0 ? k * Math.abs(s[4] - s[5]) / len : 0;
            double level = s[4] + (s[5] - s[4]) * t, w = fall * fall * m / ((off + 4) * (off + 4) * (off + 4));
            w0 += w;
            w1 += w * level;
            w2 += w * level * level;
        }
        if (kM <= 0 || eMain >= FAR_HI) return h;
        double level = w1 / w0, uneven = Math.sqrt(Math.max(0, w2 / w0 - level * level));
        strength = kMM / kM * (1 - Grid.smoothstep(SLOW, STEEP, kD / kM)) * (1 - Grid.smoothstep(0.4, 1.2, uneven)) * Grid.smoothstep(1.5, 3, level);
        double over = h - level; // the valley floor lies about 2 over the level here
        strength *= Grid.smoothstep(-9, -6, over);
        if (strength <= 0 || over > HIGH) return h;
        strength *= lakeFade.getAsDouble();
        if (strength <= 0) return h;
        top = (int) Math.floor(level);

        double ground = h, width = 12 + 0.35 * Math.min(60, widthNear(px, pz));
        // Levees: a flood drops its silt right beside the channel. No levee beside a side stream, which keeps it open.
        double side = Grid.smoothstep(3, 20, eSide);
        double lv = strength * side * Grid.smoothstep(4, 14, out) * (1 - Grid.smoothstep(5, 9, over));
        if (lv > 0 && e < width + CREST) {
            double high = 1.5 + 1.1 * noise.noise(x / 95.0 + 1200, z / 95.0 - 800) + 0.3 * noise.noise(x / 21.0 - 90, z / 21.0 + 40);
            double back = 1 - Grid.smoothstep(CREST, width + CREST, e);
            double target = level - 1.5 + Grid.smoothstep(0, CREST, e) * back * (3.5 + Math.max(0, high));
            if (target > h) {
                h += lv * (target - h);
                levee = h - ground;
            }
        }

        // Backswamp: the floods' last, finest mud settles behind the levee, low and wet.
        double part = level - top, step = Grid.smoothstep(0.06, 0.2, Math.min(part, 1 - part)); // where the water level changes by a block it stays dry
        double wetland = Grid.smoothstep(-0.5, -0.1, noise.noise(x / 190.0 - 333, z / 190.0 + 777)) * Grid.smoothstep(0.2, 0.32, rain);
        double b = strength * step * wetland * Grid.smoothstep(width, width + 10, e) * (1 - Grid.smoothstep(FAR_LO, FAR_HI, eMain))
                * Grid.smoothstep(8, 26, eSide) * (1 - Grid.smoothstep(2.5, HIGH, over));
        if (b > 0 && b < 1) { // the fades follow the river's straight pieces: wander within them, never past their ends
            double wander = 1.6 * noise.noise(x / 34.0 + 512, z / 34.0 + 91) + 0.8 * noise.noise(x / 13.0 - 37, z / 13.0 - 260);
            b = Grid.clamp(b + b * (1 - b) * wander, 0, 1);
        }
        swamp = b;
        b *= Grid.smoothstep(5, 16, out);
        if (b > 0) {
            double bumps = 1.3 * noise.noise(x / 31.0 + 210, z / 31.0 - 640) + 0.7 * noise.noise(x / 11.0 - 710, z / 11.0 + 150);
            double floor = top - 0.35 + (bumps > 0 ? bumps : 1.6 * bumps);
            h += b * (floor - h);
            near = b > (h < top - 1 ? 0.05 : 0.25); // low ground beside a pond holds its water, however little of a swamp it is
            if (b <= WET) h = Math.max(h, Grid.lerp(Math.min(ground, top - 0.99), top - 0.99, Grid.smoothstep(0, HELD, b)));
            else if (h < top - 1) water = ColumnSampler.SEA_TOP + top;
        }
        return h;
    }

    /** Half-width of the wide rivers round the point, smooth along them. */
    private double widthNear(double px, double pz) {
        double sum = 0, all = 0;
        for (double[] s : segs) {
            double hw = (s[6] + s[7]) / 2, mx = (s[0] + s[2]) / 2 - px, mz = (s[1] + s[3]) / 2 - pz, f = 1 - (mx * mx + mz * mz) / (REACH * REACH);
            if (hw <= WIDE_LO || f <= 0) continue;
            f = f * f * (hw - WIDE_LO);
            sum += f * hw;
            all += f;
        }
        return all > 0 ? sum / all : WIDE_LO;
    }

    /** Swamp on wet ground of a backswamp or beside an oxbow lake where the climate allows it, else null: the map's biome stays. */
    BiomeId biome(int x, int z, BiomeId b, double temp, double rain) {
        double ragged = 0.3 + 0.16 * noise.noise(x / 23.0 + 77, z / 23.0 - 505) + 0.08 * noise.noise(x / 9.0 - 310, z / 9.0 + 41)
                + 0.08 * (Simplex.hash01(cs.rm.seed() ^ 0xF100DL, x, z) - 0.5); // little of it by the block: chunks store this per 4 blocks, and a weak swamp broke up into specks (G1.4.13)
        if (swamp < ragged || !swampy(b)) return null;
        double blur = 0.12 * (ragged - 0.3); // climate changes slowly: an exact limit would be a clean line across the swamp
        temp += blur;
        rain += blur;
        if (temp < 0.38) return b == BiomeId.TAIGA && temp > 0.22 ? BiomeId.BOREAL_BOG : null;
        return rain < 0.28 ? null : temp > 0.72 && rain > 0.5 ? BiomeId.MANGROVE_SWAMP : BiomeId.SWAMP;
    }

    /** Biomes of lowland a swamp may lie in. */
    private static boolean swampy(BiomeId b) {
        return com.earthterrain.gen.core.Biomes.isLand(b) && !com.earthterrain.gen.core.Biomes.snowy(b) && b != BiomeId.DESERT && b != BiomeId.BADLANDS || b == BiomeId.RIVER;
    }
}
