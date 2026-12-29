package com.earthterrain.flood.core;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.Deflater;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * A flood as the game runs it: the simulation, the sources that feed it, the drying, and how all of it is saved. One thread at a time.
 * What {@link #read} gives back goes on exactly as the flood that was written.
 */
public final class Flood {
    /** Blocks along a cell's side. */
    public static final int CELL = 2;
    /** Seconds a {@link #advance} moves the water on, and the smallest step it is cut into. */
    public static final double STEP = 0.25, SMALLEST = 0.0625;
    /** Most tiles that move (3 km²), and most in all: a sleeping one costs 32 KB and no time. */
    public static final int MOVING = 200, TILES = 1000;
    private static final double ROUGH = 0.04;
    /** Every so many advances all water loses some depth. */
    private static final int SOAK_EVERY = 40;
    /**
     * That depth in blocks: 0.25 in a day of the game (1200 s) while the flood is fed, when it rains and the ground is full; 1.5 after that. The
     * same for every cell, so that a pool at rest stays level.
     */
    private static final double SOAK = 0.25 / 1200 * STEP * SOAK_EVERY, SOAK_AFTER = 1.5 / 1200 * STEP * SOAK_EVERY;
    private static final int MAGIC = 0x45524644, VERSION = 3; // "ERFD"
    /** Version 1 (2026-12-29, never released) had no rivers, version 2 no led sources and no watch; 2 is still read. */
    private static final int OLDEST = 2;
    /** Tiles (128 blocks) round a led source in which its river leads the flood on; beyond, the river carries it off out of sight. */
    static final int REACH = 6;

    public final FloodSim sim;
    private final List<FloodSource> sources = new ArrayList<>();
    private int turns;
    /** The flood watch as its owner packed it: kept in the same file, so that both are always of the same moment. */
    public byte[] watch = {};

    public Flood(FloodGround ground) {
        this(ground, MOVING, TILES);
    }

    Flood(FloodGround ground, int moving, int tiles) {
        sim = new FloodSim(ground, CELL, ROUGH, tiles);
        sim.setMovingLimit(moving);
    }

    public void add(FloodSource s) {
        sources.add(s);
    }

    /** No more water comes in; what is there runs off and dries up. */
    public void endSources() {
        sources.clear();
    }

    /** The led source of this name, or null. */
    public FloodSource led(long key) {
        for (FloodSource s : sources) if (s.isLed() && s.key() == key) return s;
        return null;
    }

    /** The led sources run dry; others go on. */
    public void endLed() {
        for (FloodSource s : sources) if (s.isLed()) s.end();
    }

    /** Moves everything on by {@link #STEP}. Returns the steps it took. */
    public int advance() {
        // At the limit nothing more is poured in, else the water would only pile up; the sources wait and don't grow older.
        // Led ones go by the weather, which doesn't wait.
        for (FloodSource s : sources) {
            if (!sim.full()) s.pour(sim, STEP);
            else if (s.isLed()) s.pass(STEP);
        }
        sources.removeIf(FloodSource::over);
        if (sources.stream().allMatch(FloodSource::isLed)) {
            sim.setRiversLeave((tx, tz) -> {
                for (FloodSource s : sources) if (s.feeds() && s.near(tx, tz, REACH)) return false;
                return true;
            });
        } else sim.setRiversLeave(false);
        int n = sim.advance(STEP, SMALLEST, STEP);
        if (++turns % SOAK_EVERY == 0) sim.soak(sources.stream().noneMatch(FloodSource::feeds) ? SOAK_AFTER : SOAK);
        return n;
    }

    /**
     * Whether a flood of a led source at (fromX, fromZ) may come as far as (x, z), all in cells. Its river leads it on for {@link #REACH} tiles and one more;
     * over the land and with a flood beside it, it comes two tiles further on about half of the rivers ({@code FloodArrival}).
     */
    public static boolean reaches(int fromX, int fromZ, int x, int z) {
        return Math.max(Math.abs(Math.floorDiv(x, FloodSim.TILE) - Math.floorDiv(fromX, FloodSim.TILE)),
                Math.abs(Math.floorDiv(z, FloodSim.TILE) - Math.floorDiv(fromZ, FloodSim.TILE))) <= REACH + 3;
    }

    /** Nothing comes in and all water is gone. */
    public boolean over() {
        return sources.isEmpty() && sim.balance() == 0;
    }

    public int sources() {
        return sources.size();
    }

    /** What comes in now, blocks³ a second. */
    public double inflow() {
        return sim.full() ? 0 : sources.stream().mapToDouble(FloodSource::now).sum();
    }

    /** The whole flood as the bytes of a file (packed, with a checksum). */
    public byte[] write() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(1 << 18);
        try (DataOutputStream out = new DataOutputStream(new GZIPOutputStream(bytes, 1 << 16) {{ def.setLevel(Deflater.BEST_SPEED); }})) {
            out.writeInt(MAGIC);
            out.writeInt(VERSION);
            out.writeInt(turns);
            out.writeInt(sources.size());
            for (FloodSource s : sources) s.write(out);
            out.writeFloat(sim.lastDt);
            out.writeBoolean(sim.full());
            out.writeLong(sim.added);
            out.writeLong(sim.removed);
            out.writeInt(sim.tiles.size());
            for (FloodTile t : sim.tiles.values()) t.write(out);
            out.writeInt(watch.length);
            out.write(watch);
        }
        return bytes.toByteArray();
    }

    /** The flood {@link #write} made these bytes of. Anything wrong with them is an IOException. */
    public static Flood read(byte[] bytes, FloodGround ground) throws IOException {
        Flood f = new Flood(ground);
        f.load(bytes);
        return f;
    }

    void load(byte[] bytes) throws IOException {
        try (DataInputStream in = new DataInputStream(new GZIPInputStream(new ByteArrayInputStream(bytes), 1 << 16))) {
            if (in.readInt() != MAGIC) throw new IOException("not a flood");
            int v = in.readInt();
            if (v < OLDEST || v > VERSION) throw new IOException("version " + v + ", this mod knows " + VERSION);
            turns = in.readInt();
            int n = in.readInt();
            if (n < 0 || n > 10_000) throw new IOException(n + " sources");
            for (int i = 0; i < n; i++) sources.add(FloodSource.read(in, v));
            sim.lastDt = in.readFloat();
            sim.setFull(in.readBoolean());
            sim.added = in.readLong();
            sim.removed = in.readLong();
            n = in.readInt();
            if (n < 0 || n > 100_000) throw new IOException(n + " tiles");
            for (int i = 0; i < n; i++) {
                FloodTile t = FloodTile.read(in);
                t.changed = ++sim.clock;
                if (sim.tiles.put(FloodSim.key(t.tx, t.tz), t) != null) throw new IOException("tile twice");
            }
            if (v > 2) {
                n = in.readInt();
                if (n < 0 || n > 50_000_000) throw new IOException("a watch of " + n + " bytes");
                watch = in.readNBytes(n);
                if (watch.length != n) throw new IOException("the watch is cut off");
            }
            if (in.read() != -1) throw new IOException("more than a flood"); // reading to the end also checks the checksum
            if (sim.units() != sim.balance()) throw new IOException("water is missing");
        } catch (RuntimeException e) {
            throw new IOException("damaged: " + e, e);
        }
    }
}
