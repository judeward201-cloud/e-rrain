package com.earthterrain.flood.core;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;

/** Where a flood's water comes in: it swells over {@link #RISE} seconds, stays, and ends by itself. */
public final class FloodSource {
    /** Seconds until all of it flows, and seconds until it is over at the latest (one day of the game). */
    public static final double RISE = 60, LASTS = 1200;

    private final int[] x, z;
    /** Blocks³ a second at the full. */
    public final double most;
    private double age;

    /** @param x and z the cells it pours into, each the same share */
    public FloodSource(int[] x, int[] z, double most) {
        if (x.length == 0 || x.length != z.length || !(most > 0 && most < 1e6)) throw new IllegalArgumentException(x.length + " cells, " + most);
        this.x = x;
        this.z = z;
        this.most = most;
    }

    /** Pours what comes in this many seconds. */
    void pour(FloodSim sim, double seconds) {
        age += seconds;
        for (int i = 0; i < x.length; i++) sim.add(x[i], z[i], now() * seconds / x.length);
    }

    /** Blocks³ a second now. */
    public double now() {
        return over() ? 0 : most * Math.min(1, age / RISE);
    }

    public boolean over() {
        return age > LASTS;
    }

    void write(DataOutput out) throws IOException {
        out.writeDouble(most);
        out.writeDouble(age);
        out.writeInt(x.length);
        for (int i = 0; i < x.length; i++) {
            out.writeInt(x[i]);
            out.writeInt(z[i]);
        }
    }

    static FloodSource read(DataInput in) throws IOException {
        double most = in.readDouble(), age = in.readDouble();
        int n = in.readInt();
        if (n < 1 || n > 100_000 || !(age >= 0)) throw new IOException("a source of " + n + " cells, " + age + " s old");
        int[] x = new int[n], z = new int[n];
        for (int i = 0; i < n; i++) {
            x[i] = in.readInt();
            z[i] = in.readInt();
        }
        FloodSource s = new FloodSource(x, z, most);
        s.age = age;
        return s;
    }
}
