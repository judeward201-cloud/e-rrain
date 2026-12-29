package com.earthterrain.quake.core;

import com.earthterrain.gen.core.Grid;
import com.earthterrain.gen.core.Plates;
import com.earthterrain.gen.core.RangeField;
import com.earthterrain.gen.core.WorldNoise;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Where faults run (G4.2.1): along the borders of the tectonic {@link Plates}, as short straight pieces that join up into lines. Worked out
 * from the seed for one square of land at a time, the same in any order; pieces of neighbouring squares meet exactly on the squares' edge.
 * Nothing is stored. Coordinates are blocks.
 */
public final class Faults {
    /** Side of the squares faults are worked out for (blocks), and steps along it: a piece is at most a step's diagonal long. */
    public static final int CELL = 4096, STEPS = 16;
    private static final int STEP = CELL / STEPS;
    /** Halvings that place a border on a step's edge: to 1 block. */
    private static final int HALVINGS = 8;

    /** What the plates do at a fault. Max: strongest quake. Rate: quakes per moved length against other kinds. Slope: how steeply the fault goes down. */
    public enum Kind {
        /** One plate dives under the other: the strongest quakes, deeper and deeper under the upper plate. */
        DIVE(7.2, 1, 0.7, 4000),
        /** Two old hard plates fold up a range. */
        FOLD(6.8, 0.8, 1, 1500),
        /** Plates slide past each other: an upright, shallow fault. */
        SLIDE(7.0, 1, 8, 1300),
        /** Plates part: many small quakes, hardly any strong ones. */
        RIFT(6.2, 0.9, 1.7, 900);

        public final double max, rate, slope, deepest;

        Kind(double max, double rate, double slope, double deepest) {
            this.max = max;
            this.rate = rate;
            this.slope = slope;
            this.deepest = deepest;
        }
    }

    /**
     * A straight piece of a fault. {@code speed}: how fast the plates move against each other there (about 0 to 2). (downX, downZ): unit vector
     * across the fault toward the side it goes down to.
     */
    public record Piece(double x0, double z0, double x1, double z1, Kind kind, double speed, double downX, double downZ) {
        public double length() {
            return Math.hypot(x1 - x0, z1 - z0);
        }
    }

    private final WorldNoise wn;
    private final ConcurrentHashMap<Long, List<Piece>> cells = new ConcurrentHashMap<>();

    public Faults(WorldNoise wn) {
        this.wn = wn;
    }

    /** Pieces in the square (cx, cz) of side {@link #CELL}. */
    public List<Piece> in(int cx, int cz) {
        long key = (long) cx << 32 ^ cz & 0xFFFFFFFFL;
        List<Piece> v = cells.get(key);
        if (v == null) {
            if (cells.size() > 4096) cells.clear(); // only a memory: worked out again when needed
            cells.put(key, v = trace(cx, cz));
        }
        return v;
    }

    /** A place where a fault crosses the edge of a step, and the plates on both sides. */
    private record Cross(double x, double z, long a, long b) {}

    private List<Piece> trace(int cx, int cz) {
        int w = STEPS + 1;
        long[] id = new long[w * w];
        for (int j = 0; j < w; j++) for (int i = 0; i < w; i++) id[j * w + i] = plate(cx * (double) CELL + i * STEP, cz * (double) CELL + j * STEP);
        List<Piece> out = new ArrayList<>();
        for (int j = 0; j < STEPS; j++) for (int i = 0; i < STEPS; i++) {
            int k = j * w + i;
            if (id[k] == id[k + 1] && id[k] == id[k + w] && id[k] == id[k + w + 1]) continue;
            double x = cx * (double) CELL + i * STEP, z = cz * (double) CELL + j * STEP;
            // Always from the lower corner to the higher one, so that both neighbours of an edge find the same place.
            List<Cross> on = new ArrayList<>(4);
            cross(on, x, z, id[k], x + STEP, z, id[k + 1]);
            cross(on, x, z + STEP, id[k + w], x + STEP, z + STEP, id[k + w + 1]);
            cross(on, x, z, id[k], x, z + STEP, id[k + w]);
            cross(on, x + STEP, z, id[k + 1], x + STEP, z + STEP, id[k + w + 1]);
            if (on.size() == 2) {
                add(out, on.get(0), on.get(1).x, on.get(1).z);
            } else { // three plates or more meet here
                double mx = 0, mz = 0;
                for (Cross c : on) { mx += c.x / on.size(); mz += c.z / on.size(); }
                for (Cross c : on) add(out, c, mx, mz);
            }
        }
        return List.copyOf(out);
    }

    private long plate(double x, double z) {
        double[] p = RangeField.beltCoords(wn, x, z);
        return wn.plates.idAt(p[0], p[1]);
    }

    private void cross(List<Cross> on, double x0, double z0, long a, double x1, double z1, long b) {
        if (a == b) return;
        double lo = 0, hi = 1;
        for (int k = 0; k < HALVINGS; k++) {
            double t = (lo + hi) / 2;
            if (plate(x0 + (x1 - x0) * t, z0 + (z1 - z0) * t) == a) lo = t; else hi = t;
        }
        double t = (lo + hi) / 2;
        on.add(new Cross(x0 + (x1 - x0) * t, z0 + (z1 - z0) * t, a, b));
    }

    private void add(List<Piece> out, Cross c, double x1, double z1) {
        double len = Math.hypot(x1 - c.x, z1 - c.z);
        if (len == 0) return; // short ones stay: without them the line has gaps
        double mx = (c.x + x1) / 2, mz = (c.z + z1) / 2;
        double[] p = RangeField.beltCoords(wn, mx, mz);
        Plates.Meeting m = wn.plates.meeting(c.a, c.b, p[0], p[1]);
        double speed = Math.hypot(m.closing(), m.sliding());
        double soft = Math.min(m.crustA(), m.crustB());
        // The same rule as Plates.melt: the softer crust dives, unless it is old and hard too.
        boolean dives = Math.abs(m.crustA() - m.crustB()) > 0.06 && soft < 0.675;
        Kind kind = Math.abs(m.closing()) < Math.max(0.2, 0.5 * m.sliding()) ? Kind.SLIDE : m.closing() < 0 ? Kind.RIFT : dives ? Kind.DIVE : Kind.FOLD;
        // Down to the side of the harder plate, which rides over the other one.
        long upper = m.crustA() > m.crustB() ? c.a : c.b;
        double nx = -(z1 - c.z) / len, nz = (x1 - c.x) / len;
        if (plate(mx + nx * STEP / 2, mz + nz * STEP / 2) != upper) { nx = -nx; nz = -nz; }
        out.add(new Piece(c.x, c.z, x1, z1, kind, speed, nx, nz));
    }

    /** Distance from a point to the nearest fault (blocks), or infinity if none is within {@code reach}. */
    public double distance(double x, double z, double reach) {
        double best = Double.POSITIVE_INFINITY;
        for (int cz = cell(z - reach); cz <= cell(z + reach); cz++) for (int cx = cell(x - reach); cx <= cell(x + reach); cx++) {
            for (Piece p : in(cx, cz)) best = Math.min(best, toSegment(x, z, p.x0, p.z0, p.x1, p.z1));
        }
        return best > reach ? Double.POSITIVE_INFINITY : best;
    }

    static int cell(double v) {
        return (int) Math.floor(v / CELL);
    }

    static double toSegment(double x, double z, double x0, double z0, double x1, double z1) {
        double dx = x1 - x0, dz = z1 - z0, len2 = dx * dx + dz * dz;
        double t = len2 == 0 ? 0 : Grid.clamp(((x - x0) * dx + (z - z0) * dz) / len2, 0, 1);
        return Math.hypot(x - x0 - t * dx, z - z0 - t * dz);
    }
}
