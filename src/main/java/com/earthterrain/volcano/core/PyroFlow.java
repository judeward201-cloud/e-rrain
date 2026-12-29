package com.earthterrain.volcano.core;

import com.earthterrain.gen.core.Grid;
import com.earthterrain.gen.core.Simplex;
import com.earthterrain.gen.core.Volcanoes;
import com.earthterrain.gen.core.Volcanoes.Volcano;
import com.earthterrain.volcano.core.EruptionClock.Eruption;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

/**
 * A pyroclastic flow (G4.1.1.13): hot ash that falls back on the volcano and races down its lowest side. Many parcels slide over the
 * ground with weight, friction and drag, each on its own, so they gather in valleys and shoot over low ridges. Worked out as a whole before
 * it is seen; the same from the same seed and ground, however it is cut into steps.
 */
public final class PyroFlow {
    /** The land under it, in cells of {@link #CELL} blocks; standing water counts as ground. */
    public interface Land {
        /** Y of the ground of a cell, or NaN if it is not known yet: the flow then waits. */
        float height(int cellX, int cellZ);
    }

    /** Blocks along a cell's side; parcels; steps in a second. */
    public static final int CELL = 4, PARCELS = 3000, PER_SECOND = 4;
    /** Seconds during which ash falls back at the vent, and after which any parcel has stopped. */
    static final double FALLS = 20, LASTS = 240;
    /** Weight, slope on which a parcel just keeps going, drag, and speed (blocks a second) under which it settles. */
    private static final double DT = 1.0 / PER_SECOND, G = 10, RUB = 0.1, DRAG = 0.0028, SETTLES = 2.5;
    /** Every how manieth parcel's way is kept to draw the cloud along. */
    static final int DRAWN = 20;
    /** How violent an eruption must be to send one down, and a second one ({@link #violence}): about one in three does, one in thirty twice. */
    static final double ONE = 1.009, TWO = 1.064;
    public static final int MOST = 2;

    /** What it does to a chunk, by cell (z * 4 + x). Times in quarter seconds since its start; from is -1 where it does not come. */
    public static final class Chunk {
        public final short[] from = new short[16], to = new short[16], ground = new short[16];
        /** Fastest there, blocks a second; how many parcels came through. */
        public final byte[] speed = new byte[16];
        final int[] parcels = new int[16];

        Chunk() {
            java.util.Arrays.fill(from, (short) -1);
        }

        /** Layers of ash it leaves, 1 to 4. */
        public int ash(int cell) {
            int n = parcels[cell];
            return n < 5 ? 1 : n < 20 ? 2 : n < 60 ? 3 : 4;
        }

        /** Parcels that came through a cell. */
        public int parcels(int cell) {
            return parcels[cell];
        }

        /** Blocks the cloud reaches above the ground. */
        public double high(int cell) {
            return 6 + 0.4 * speed[cell];
        }
    }

    /** The way of one parcel: when it starts (seconds), and where it is every second after (x, y, z by turns). */
    public record Track(float start, float[] at) {
        public int seconds() {
            return at.length / 3 - 1;
        }
    }

    /** Blocks up from where a flow starts that are a wall to it. */
    private static final int WALL = 15;

    private final Volcano volcano;
    private final Land land;
    private final long seed;
    private final Long2ObjectOpenHashMap<Chunk> chunks = new Long2ObjectOpenHashMap<>();
    private final java.util.List<Track> tracks = new java.util.ArrayList<>();
    private final double deeper;
    private double side = Double.NaN;
    private int parcel, step, last;
    private double x, z, vx, vz;
    private float[] way = new float[64];
    private int wayLength;
    private boolean waiting;

    public PyroFlow(Volcano volcano, long seed, Land land) {
        this(volcano, seed, land, 0);
    }

    /** {@code deeper}: blocks the ash falls farther than onto the whole mountain, because its top is gone (G4.1.1.12); 0 if it is not. */
    public PyroFlow(Volcano volcano, long seed, Land land, double deeper) {
        this.volcano = volcano;
        this.deeper = deeper;
        this.seed = Simplex.mix(seed ^ 0x5059524FL);
        this.land = land;
    }

    /**
     * How hard an eruption throws its ash up, about 0.8 to 1.15: with the pressure it broke out with, more where a plate dives (sticky lava full of gas) and from a
     * steep volcano, less from an old, worn one.
     */
    static double violence(Volcano v, Eruption e) {
        return Chamber.pressure(v, e) + (v.source() == Volcanoes.Source.ARC ? 0.02 : 0) + 0.5 * (v.height() / v.radius() - 0.28) - 0.05 * v.age();
    }

    /** The day an eruption sends its flow {@code n} (0, 1) down, or NaN if it does not: only steep volcanoes do, whose crater stands above the sea. The more ash, the sooner it falls back. */
    public static double due(Volcano v, Eruption e, int n) {
        double violence = violence(v, e);
        if (!can(v) || violence < (n == 0 ? ONE : TWO)) return Double.NaN;
        return e.start() + (n == 0 ? 0.5 - 0.4 * Grid.clamp((violence - ONE) / 0.09, 0, 1) : 0.75) * (e.end() - e.start());
    }

    /** What tells the flows of an eruption apart. */
    public static long seed(Eruption e, int n) {
        return n == 0 ? e.seed() : Simplex.mix(e.seed() + n);
    }

    public static boolean can(Volcano v) {
        return !v.shield() && v.base() + v.profile(v.crater()) > 40;
    }

    /** Works on for at most so many parcel steps. False once there is nothing left to do, or it waits for land ({@link #waiting}). */
    public boolean step(int budget) {
        waiting = false;
        if (Double.isNaN(side) && !lookForSide()) return false;
        for (int n = 0; n < budget && parcel < PARCELS; n++) if (!move()) {
            waiting = true;
            return false;
        }
        return parcel < PARCELS;
    }

    public boolean done() {
        return parcel >= PARCELS;
    }

    public boolean waiting() {
        return waiting;
    }

    /** By chunk position as the game packs it (x low, z high). Complete once {@link #done}. */
    public Long2ObjectOpenHashMap<Chunk> chunks() {
        return chunks;
    }

    public java.util.List<Track> tracks() {
        return tracks;
    }

    /** Quarter seconds after which all of it is still. */
    public int over() {
        return last;
    }

    public static long key(int chunkX, int chunkZ) {
        return chunkX & 0xFFFFFFFFL | (chunkZ & 0xFFFFFFFFL) << 32;
    }

    /** The side on which the mountain falls off lowest, and not one behind a wall, as where its top is gone (G4.1.1.12). */
    private boolean lookForSide() {
        double best = Double.MAX_VALUE, at = 0;
        for (int k = 0; k < 64; k++) {
            double a = k * Math.PI / 32, h = height(volcano.x() + Math.cos(a) * volcano.radius() / 2, volcano.z() + Math.sin(a) * volcano.radius() / 2);
            if (deeper > 0) {
                double from = volcano.crater() * 1.2, begin = height(volcano.x() + Math.cos(a) * from, volcano.z() + Math.sin(a) * from), climb = 0;
                for (double d = from + 16; d < volcano.radius() / 2; d += 16) {
                    climb = Math.max(climb, height(volcano.x() + Math.cos(a) * d, volcano.z() + Math.sin(a) * d) - begin); // stays not a number
                }
                h += climb > WALL ? 100 * climb : climb * 0; // no number while the land is not known
            }
            if (Double.isNaN(h)) waiting = true; // ask for all of it at once
            else if (h < best) { best = h; at = a; }
        }
        if (!waiting) side = at;
        return !waiting;
    }

    /** One step of the parcel at hand; false if its land is not known, with nothing changed. */
    private boolean move() {
        long s = Simplex.mix(Simplex.mix(seed + parcel) ^ step);
        if (step == 0) {
            double a = side + 0.45 * bell(s, 0), r = volcano.crater() * 1.2;
            x = volcano.x() + Math.cos(a) * r;
            z = volcano.z() + Math.sin(a) * r;
            double speed = Math.sqrt(12 * 12 + 2 * G * deeper);
            vx = speed * Math.cos(a);
            vz = speed * Math.sin(a);
            wayLength = 0;
        }
        double gx = (height(x + 6, z) - height(x - 6, z)) / 12, gz = (height(x, z + 6) - height(x, z - 6)) / 12, here = height(x, z);
        boolean known = !Double.isNaN(gx + gz + here);
        int ci = (int) Math.floor(x / CELL), cj = (int) Math.floor(z / CELL);
        for (int k = 0; k < 9; k++) known &= !Float.isNaN(land.height(ci - 1 + k % 3, cj - 1 + k / 3)); // no early end: ask for all
        if (!known) return false;
        double fast = Math.hypot(vx, vz), slowed = fast < 1e-6 ? 0 : Math.min(1, DT * (G * RUB + DRAG * fast * fast) / fast);
        vx += -G * Grid.clamp(gx, -1.2, 1.2) * DT - vx * slowed + 0.5 * bell(s, 2);
        vz += -G * Grid.clamp(gz, -1.2, 1.2) * DT - vz * slowed + 0.5 * bell(s, 4);
        double begins = FALLS * parcel / PARCELS;
        int time = (int) (begins * PER_SECOND) + step;
        fast = Math.hypot(vx, vz);
        mark(time, fast);
        if (parcel % DRAWN == 0 && step % PER_SECOND == 0) keep(here);
        x += vx * DT;
        z += vz * DT;
        step++;
        if (fast >= SETTLES && step < LASTS * PER_SECOND) return true;
        if (parcel % DRAWN == 0) tracks.add(new Track((float) begins, java.util.Arrays.copyOf(way, wayLength)));
        last = Math.max(last, time);
        parcel++;
        step = 0;
        return true;
    }

    private void keep(double y) {
        if (wayLength + 3 > way.length) way = java.util.Arrays.copyOf(way, way.length * 2);
        way[wayLength++] = (float) x;
        way[wayLength++] = (float) y;
        way[wayLength++] = (float) z;
    }

    private long lastKey = Long.MIN_VALUE;
    private Chunk lastChunk;

    /** The parcel is three cells wide. */
    private void mark(int time, double fast) {
        int cx = (int) Math.floor(x / CELL), cz = (int) Math.floor(z / CELL);
        for (int j = cz - 1; j <= cz + 1; j++) for (int i = cx - 1; i <= cx + 1; i++) {
            long k = key(i >> 2, j >> 2);
            if (k != lastKey) {
                lastChunk = chunks.computeIfAbsent(lastKey = k, n -> new Chunk());
            }
            Chunk c = lastChunk;
            int cell = (j & 3) * 4 + (i & 3);
            if (c.from[cell] < 0) c.ground[cell] = (short) Math.floor(land.height(i, j));
            c.from[cell] = (short) (c.from[cell] < 0 ? time : Math.min(c.from[cell], time));
            c.to[cell] = (short) Math.max(c.to[cell], time);
            c.speed[cell] = (byte) Math.max(c.speed[cell], Math.min(120, fast));
            c.parcels[cell]++;
        }
    }

    private double height(double bx, double bz) {
        double u = bx / CELL - 0.5, v = bz / CELL - 0.5;
        int i = (int) Math.floor(u), j = (int) Math.floor(v);
        return Grid.lerp(Grid.lerp(land.height(i, j), land.height(i + 1, j), u - i), Grid.lerp(land.height(i, j + 1), land.height(i + 1, j + 1), u - i), v - j);
    }

    /** A random number around 0 that is mostly within 1. */
    private static double bell(long s, int k) {
        return Math.sqrt(-2 * Math.log(1 - EruptionClock.random(s, k))) * Math.cos(2 * Math.PI * EruptionClock.random(s, k + 1));
    }
}
