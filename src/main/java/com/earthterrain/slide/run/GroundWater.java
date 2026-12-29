package com.earthterrain.slide.run;

import com.earthterrain.slide.core.SoilWater;
import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * The water in the ground round the players (G4.3.4), hour by hour of the game, from the rain and the snow of the weather engine, at points
 * {@link #APART} blocks apart. A slope is used to the water of the last weeks: only what is more than that counts. Plain Java, one thread.
 */
public final class GroundWater {
    /** Blocks between two points. */
    public static final int APART = 512;
    /** Days over which the ground gets used to more water. */
    static final double USED_TO = 8;
    /** mm the ground holds in any climate without a slope noticing. */
    static final double LEAST = 25;
    /** Weather seen now stands for at most so many hours; after a longer gap nobody saw what happened, so no slide is made of it. */
    static final double LONGEST = 3;
    /** Days after which a point where nobody was is forgotten. */
    private static final double FORGOTTEN = 30;

    /** Weather at one point: rain (no snow) in mm an hour, snow on the ground in cm, air in °C. */
    public record Sample(int x, int z, double rain, double snow, double temp) {}

    private static final class Point {
        /** mm in the ground now and an hour ago (NaN: not known), the mean of the last days; snow in cm. */
        double water, was = Double.NaN, lately;
        float snow;
        double day;
    }

    private final Map<Long, Point> points = new HashMap<>();

    /** Points that are needed for the land round a block, {x, z} each. */
    public static List<int[]> around(int x, int z, int radius) {
        List<int[]> out = new java.util.ArrayList<>();
        for (int j = Math.floorDiv(z - radius, APART); j <= Math.floorDiv(z + radius, APART) + 1; j++) for (int i = Math.floorDiv(x - radius, APART); i <= Math.floorDiv(x + radius, APART) + 1; i++) {
            out.add(new int[] {i * APART, j * APART});
        }
        return out;
    }

    /** The weather of now; {@code day} is the day of the game. */
    public void advance(List<Sample> samples, double day) {
        for (Sample s : samples) {
            Point p = points.get(key(s.x, s.z));
            if (p == null || day < p.day) {
                // Nothing is known of the days before: as wet as it stays in this rain, but nothing over the usual.
                points.put(key(s.x, s.z), p = new Point());
                p.water = p.lately = LEAST;
                p.snow = (float) s.snow;
                p.day = day;
                continue;
            }
            double hours = (day - p.day) * 24;
            if (hours <= 0) continue;
            double seen = Math.min(hours, LONGEST);
            // No more than the weather engine can melt: snow also goes when a weather grid is made anew. 1 cm of snow is 1 mm of water.
            double melt = s.temp <= 0 ? 0 : Math.max(0, Math.min(p.snow - s.snow, (0.3 * s.temp + 2) * seen));
            p.was = hours > LONGEST ? Double.NaN : p.water;
            p.water = SoilWater.after(p.water, 0, 0, (hours - seen) / 24);
            p.water = SoilWater.after(p.water, s.rain * 24, melt / seen * 24, seen / 24);
            p.lately += (p.water - p.lately) * (1 - Math.exp(-hours / 24 / USED_TO));
            p.snow = (float) s.snow;
            p.day = day;
        }
        points.values().removeIf(p -> day - p.day > FORGOTTEN);
    }

    /** Test tool: so many mm more at every point. */
    public void pour(double mm) {
        for (Point p : points.values()) {
            p.was = p.water;
            p.water += mm;
        }
    }

    /** mm more than the ground is used to at a block, now or an hour ago; NaN where that is not known. */
    public double extra(double x, double z, boolean before) {
        double fx = x / APART, fz = z / APART, out = 0;
        int i = (int) Math.floor(fx), j = (int) Math.floor(fz);
        fx -= i;
        fz -= j;
        for (int k = 0; k < 4; k++) {
            Point p = points.get(key((i + (k & 1)) * APART, (j + (k >> 1)) * APART));
            if (p == null) return Double.NaN;
            double v = Math.max(0, (before ? p.was : p.water) - Math.max(LEAST, p.lately));
            out += (Double.isNaN(p.was) && before ? Double.NaN : v) * ((k & 1) == 0 ? 1 - fx : fx) * (k >> 1 == 0 ? 1 - fz : fz);
        }
        return out;
    }

    public int size() {
        return points.size();
    }

    private static long key(int x, int z) {
        return (long) x << 32 | z & 0xffffffffL;
    }

    void write(DataOutput out) throws IOException {
        out.writeInt(points.size());
        for (long k : new TreeSet<>(points.keySet())) {
            Point p = points.get(k);
            out.writeLong(k);
            out.writeDouble(p.water);
            out.writeDouble(p.lately);
            out.writeFloat(p.snow);
            out.writeDouble(p.day);
        }
    }

    void read(DataInput in) throws IOException {
        points.clear();
        int n = in.readInt();
        if (n < 0 || n > 1_000_000) throw new IOException(n + " points of ground water");
        for (int i = 0; i < n; i++) {
            long k = in.readLong();
            Point p = new Point();
            p.water = in.readDouble();
            p.lately = in.readDouble();
            p.snow = in.readFloat();
            p.day = in.readDouble();
            if (!(p.water >= 0 && p.water < 1e5 && p.lately >= 0 && p.lately < 1e5)) throw new IOException("ground water of " + p.water + " mm");
            points.put(k, p);
        }
    }
}
