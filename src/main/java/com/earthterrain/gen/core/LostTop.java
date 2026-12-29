package com.earthterrain.gen.core;

import com.earthterrain.gen.core.Volcanoes.Volcano;

/**
 * The shape of a volcano that has blown its top off (G4.1.1.12), as at Mount St Helens: a bowl with broken, steep walls, open to the side where the mountain fell off
 * lowest, and hummocks of rubble below the opening. Worked out once from the mountain as it stood and kept as these numbers, so the land being made, the land already
 * there and the far view agree for ever, whatever changes later.
 *
 * @param key  the volcano's ({@link Volcano#key})
 * @param x    middle of the old crater
 * @param ux   direction of the opening, length 1
 * @param floor Y of the bowl's floor in its middle
 * @param room half the floor's width
 * @param open blocks along the opening to where the mountain's side comes down to the floor
 * @param reach radius beyond which nothing is cut
 * @param run  how far beyond {@code open} the rubble lies
 */
public record LostTop(long key, long seed, double x, double z, double ux, double uz, double floor, double room, double open, double reach, double run) {
    /** Nothing is cut here. */
    public static final int NONE = Integer.MAX_VALUE;
    /** Share of the mountain's height the bowl is deep, below its highest rim. */
    public static final double DEEP = 0.25;
    /** How steep the walls are, the height of their ledges, and how fast the floor falls toward the opening. */
    private static final double STEEP = 1.7, LEDGE = 13, FALLS = 0.05;
    /** Highest hummock. */
    public static final int HUMMOCK = 6;
    private static final Simplex NOISE = new Simplex(0x4C4F5354L);

    /** What the shape is worked out from: Y of the ground, or of the water on it. */
    @FunctionalInterface
    public interface Heights {
        /** Not a number where the land is not known yet. */
        double at(int x, int z);
    }

    /** The shape for a mountain as it stands, or null while some of its land is not known. */
    public static LostTop of(Volcano v, long seed, Heights land) {
        double r = v.radius(), best = Double.MAX_VALUE, side = 0, top = -Double.MAX_VALUE;
        for (int k = 0; k < 64; k++) {
            double a = k * Math.PI / 32, c = Math.cos(a), s = Math.sin(a), low = 0;
            // The weakest side: where the least mountain stands before it, not just one gully.
            for (int n = 0; n < 4; n++) for (int w = -1; w <= 1; w++) {
                double d = (0.25 + 0.1 * n) * r;
                low += at(land, v.x() + d * c - w * 0.08 * r * s, v.z() + d * s + w * 0.08 * r * c);
            }
            if (Double.isNaN(low)) return null;
            if (low < best) { best = low; side = a; }
            for (double d = 0.6; d < 1.6; d += 0.1) {
                double y = at(land, v.x() + d * v.crater() * c, v.z() + d * v.crater() * s);
                if (Double.isNaN(y)) return null;
                top = Math.max(top, y);
            }
        }
        double middle = at(land, v.x(), v.z());
        if (Double.isNaN(middle)) return null;
        // Under the old crater and its lake, or they would stay as a hole.
        double floor = Math.min(top - DEEP * v.height(), middle - 4), ux = Math.cos(side), uz = Math.sin(side), room = Math.max(1.05 * v.crater(), 0.15 * r), open = room;
        for (; open < 0.5 * r; open += 8) {
            double y = at(land, v.x() + open * ux, v.z() + open * uz);
            if (Double.isNaN(y)) return null;
            if (open > v.crater() * 1.3 && y < floor - FALLS * open) break;
        }
        return new LostTop(v.key(), seed, v.x(), v.z(), ux, uz, floor, room, open + 0.05 * r, 0.7 * r, 0.8 * r);
    }

    private static double at(Heights land, double x, double z) {
        return land.at((int) Math.floor(x), (int) Math.floor(z));
    }

    /** Blocks from the middle beyond which nothing at all changes. */
    public double far() {
        return Math.max(reach, open + run) + 2;
    }

    /** Whether anything may change in a rectangle of blocks. */
    public boolean touches(int x0, int z0, int x1, int z1) {
        double dx = Math.max(0, Math.max(x0 - x, x - x1 - 1)), dz = Math.max(0, Math.max(z0 - z, z - z1 - 1));
        return dx * dx + dz * dz < far() * far();
    }

    /** Blocks a place lies outside the floor, jagged; below 0 on the floor. */
    private double off(double u, double w, int bx, int bz) {
        double o = seed % 1000, n = NOISE.noise(bx / 95.0 + o, bz / 95.0), m = NOISE.noise(bx / 31.0, bz / 31.0 + o), f = NOISE.noise(bx / 8.0 - o, bz / 8.0);
        return (u > 0 ? Math.abs(w) - 0.25 * room * Math.min(1, u / open) : Math.hypot(u, w)) - room + 0.2 * room * n + 9 * m + 2.5 * f;
    }

    /** Y of the highest block that is left at a place, or {@link #NONE} where nothing is cut. The ground is the lower of this and what it was. */
    public int cap(int bx, int bz) {
        double dx = bx + 0.5 - x, dz = bz + 0.5 - z, d2 = dx * dx + dz * dz;
        if (d2 >= reach * reach) return NONE;
        double u = dx * ux + dz * uz, w = dz * ux - dx * uz, d = Math.sqrt(d2), off = off(u, w, bx, bz), y = floor - FALLS * Math.max(0, u);
        if (off > 0) {
            double h = STEEP * off / LEDGE, step = Math.floor(h);
            y += LEDGE * (step + Grid.smoothstep(0.35, 0.8, h - step));
        } else {
            y += 2 * NOISE.noise(bx / 40.0, bz / 40.0) + boulder(bx, bz);
        }
        // The bowl ends at the mountain: what stands beyond the opening or its foot stays.
        y += 1.3 * Math.max(0, u - open) + 2 * Math.max(0, d - 0.75 * reach);
        return (int) Math.floor(y);
    }

    /** Whether a place is in the bowl's wall, where the rock's layers show, not on the rubble of its floor. */
    public boolean wall(int bx, int bz) {
        double dx = bx + 0.5 - x, dz = bz + 0.5 - z;
        return off(dx * ux + dz * uz, dz * ux - dx * uz, bx, bz) > 4;
    }

    /** Height of a piece of rock lying on the floor. */
    private int boulder(int bx, int bz) {
        int cx = Math.floorDiv(bx, 11), cz = Math.floorDiv(bz, 11);
        if (Simplex.hash01(seed ^ 0x424FL, cx, cz) > 0.1 + 0.5 * NOISE.noise(cx / 7.0, cz / 7.0 + seed % 700)) return 0; // in groups
        double r = 1 + 2.5 * Simplex.hash01(seed ^ 0x4250L, cx, cz), px = cx * 11 + 5.5 + 3 * (Simplex.hash01(seed ^ 0x4251L, cx, cz) - 0.5),
                pz = cz * 11 + 5.5 + 3 * (Simplex.hash01(seed ^ 0x4252L, cx, cz) - 0.5), d = Math.hypot(bx + 0.5 - px, bz + 0.5 - pz);
        return d >= r ? 0 : (int) Math.ceil(Math.sqrt(r * r - d * d));
    }

    /** Blocks of rubble dropped on the ground below the opening, 0 for none. */
    public int hummock(int bx, int bz) {
        double dx = bx + 0.5 - x, dz = bz + 0.5 - z, u = dx * ux + dz * uz, w = Math.abs(dz * ux - dx * uz), t = (u - open) / run;
        if (t <= 0 || t >= 1) return 0;
        double wide = room * (0.8 + 0.9 * t), here = Grid.smoothstep(0, 0.12, t) * (1 - Grid.smoothstep(0.6, 1, t)) * (1 - Grid.smoothstep(0.6, 1, w / wide));
        double n = NOISE.noise(bx / 23.0 + seed % 900, bz / 23.0) + 0.35 * NOISE.noise(bx / 9.0, bz / 9.0);
        return (int) Math.max(0, Math.min(HUMMOCK, HUMMOCK * here * (0.25 + 1.1 * n)));
    }
}
