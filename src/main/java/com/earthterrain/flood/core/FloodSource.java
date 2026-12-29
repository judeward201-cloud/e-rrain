package com.earthterrain.flood.core;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;

/**
 * Where a flood's water comes in. A plain one swells over {@link #RISE} seconds, stays, and ends by itself. A led one ({@link #led}) follows what
 * the flood watch says every hour of the game ({@link #set}), until {@link #end}.
 */
public final class FloodSource {
    /** Seconds until all of it flows, and seconds until it is over at the latest (one day of the game). */
    public static final double RISE = 60, LASTS = 1200;
    /** A led source nobody has set for so many seconds (4 hours of the game) ends: whoever led it is gone, or the day stands still. */
    public static final double LAPSES = 200;

    private final int[] x, z;
    /** Blocks³ a second at the full; for a led source what it is going to. */
    private double most;
    private double age;

    private final boolean led;
    /** Name of a led source. */
    private final long key;
    /** What a led source pours now, how fast that changes (blocks³ a second in a second), and seconds since it was set. */
    private double flow, slope, unset;
    private boolean ending;

    /** @param x and z the cells it pours into, each the same share */
    public FloodSource(int[] x, int[] z, double most) {
        this(x, z, most, false, 0);
        if (!(most > 0)) throw new IllegalArgumentException("" + most);
    }

    private FloodSource(int[] x, int[] z, double most, boolean led, long key) {
        if (x.length == 0 || x.length != z.length || !(most >= 0 && most < 1e6)) throw new IllegalArgumentException(x.length + " cells, " + most);
        this.x = x;
        this.z = z;
        this.most = most;
        this.led = led;
        this.key = key;
    }

    /** A source that pours nothing until it is {@link #set}. */
    public static FloodSource led(long key, int[] x, int[] z) {
        return new FloodSource(x, z, 0, true, key);
    }

    boolean isLed() {
        return led;
    }

    long key() {
        return key;
    }

    /** Led source: goes to this many blocks³ a second within {@link #RISE} seconds, without a jump. */
    public void set(double to) {
        if (!led || !(to >= 0 && to < 1e6)) throw new IllegalArgumentException("" + to);
        most = to;
        slope = Math.abs(to - flow) / RISE;
        unset = 0;
        ending = false;
    }

    /** Led source: runs dry within {@link #RISE} seconds and is over then. */
    public void end() {
        if (ending) return;
        set(0);
        ending = true;
    }

    /** Pours what comes in this many seconds. */
    void pour(FloodSim sim, double seconds) {
        pass(seconds);
        for (int i = 0; i < x.length; i++) sim.add(x[i], z[i], now() * seconds / x.length);
    }

    /** Lets time pass without pouring. */
    void pass(double seconds) {
        age += seconds;
        if (!led) return;
        unset += seconds;
        if (unset > LAPSES) end();
        flow = flow < most ? Math.min(most, flow + slope * seconds) : Math.max(most, flow - slope * seconds);
    }

    /** What it pours at the full, or what it goes to, blocks³ a second. */
    public double most() {
        return most;
    }

    /** Blocks³ a second now. */
    public double now() {
        return led ? flow : over() ? 0 : most * Math.min(1, age / RISE);
    }

    public boolean over() {
        return led ? ending && flow <= 0 : age > LASTS;
    }

    /** Whether water comes in or is about to; a led source at 0 (or its last trickle) only waits. */
    boolean feeds() {
        return !led || most > 0 || flow > 10;
    }

    /** Whether a tile of the simulation lies within this many tiles of it. */
    boolean near(int tx, int tz, int tiles) {
        return Math.abs(Math.floorDiv(x[0], FloodSim.TILE) - tx) <= tiles && Math.abs(Math.floorDiv(z[0], FloodSim.TILE) - tz) <= tiles;
    }

    void write(DataOutput out) throws IOException {
        out.writeDouble(most);
        out.writeDouble(age);
        out.writeInt(x.length);
        for (int i = 0; i < x.length; i++) {
            out.writeInt(x[i]);
            out.writeInt(z[i]);
        }
        out.writeBoolean(led);
        if (!led) return;
        out.writeLong(key);
        out.writeDouble(flow);
        out.writeDouble(slope);
        out.writeDouble(unset);
        out.writeBoolean(ending);
    }

    /** @param version of the file ({@link Flood}); version 2 had no led sources */
    static FloodSource read(DataInput in, int version) throws IOException {
        double most = in.readDouble(), age = in.readDouble();
        int n = in.readInt();
        if (n < 1 || n > 100_000 || !(age >= 0)) throw new IOException("a source of " + n + " cells, " + age + " s old");
        int[] x = new int[n], z = new int[n];
        for (int i = 0; i < n; i++) {
            x[i] = in.readInt();
            z[i] = in.readInt();
        }
        boolean led = version > 2 && in.readBoolean();
        FloodSource s = led ? new FloodSource(x, z, most, true, in.readLong()) : new FloodSource(x, z, most);
        s.age = age;
        if (!led) return s;
        s.flow = in.readDouble();
        s.slope = in.readDouble();
        s.unset = in.readDouble();
        s.ending = in.readBoolean();
        if (!(s.flow >= 0 && s.flow < 1e6 && s.slope >= 0 && s.unset >= 0)) throw new IOException("a source that pours " + s.flow);
        return s;
    }
}
