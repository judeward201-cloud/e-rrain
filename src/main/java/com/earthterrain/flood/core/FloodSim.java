package com.earthterrain.flood.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;

/**
 * Flood water flowing over given ground: depth and speed on a grid of square cells, in tiles that are made when water reaches them, sleep
 * when nothing moves and go away when they are dry. Plain Java, no Minecraft; how it works and why: vault "Floods".
 *
 * <p>Water is counted in whole {@link #UNIT}s, so none is ever made or lost: {@link #volume} is always {@link #added} - {@link #removed}.
 * The same calls give the same water on every run, machine and number of threads.
 *
 * <p>Not thread-safe: one thread at a time. Coordinates are cells, not blocks.
 */
public final class FloodSim {
    /** Cells along a tile's side. */
    public static final int TILE = 64;
    /** Blocks per unit of height. Heights from -2048 to 2047 fit. */
    public static final double UNIT = 1.0 / (1 << 19);
    /** Water this thin (0.004 blocks) stays where it is until it dries up. */
    static final int FILM = units(0.004);
    /** A tile rests when no flow is over both of these (blocks a second; depth of a cell per step) for {@link #REST_STEPS} steps. */
    static final float STILL_SPEED = 0.02f;
    static final int STILL_MOVE = units(0.0002);
    static final int REST_STEPS = 20;
    /** A sleeping tile wakes when the water beside it stands this much higher or lower. */
    static final int WAKE = units(0.01);
    private static final ThreadLocal<FloodStep> WORK = ThreadLocal.withInitial(FloodStep::new);

    private final FloodGround ground;
    final float cell;
    private final float manning;
    private final int maxTiles;
    /** In order of their place, so that who gets the last free tile never depends on the past. */
    final Map<Long, FloodTile> tiles = new TreeMap<>();
    private final float[] heights = new float[FloodTile.CELLS];
    private boolean full;
    private Executor helpers;
    private int helping;
    private Where riversLeave = (tx, tz) -> false;
    private int maxMoving = Integer.MAX_VALUE, moving;
    float lastDt;
    long added, removed;
    /** Counts every change of a tile. */
    long clock;

    /**
     * @param cell     blocks along a cell's side
     * @param manning  roughness of the ground (Manning's n: 0.03 a clean river, 0.05 grass, 0.1 woods)
     * @param maxTiles most tiles at a time, see {@link #setMovingLimit}
     */
    public FloodSim(FloodGround ground, double cell, double manning, int maxTiles) {
        this.ground = ground;
        this.cell = (float) cell;
        this.manning = (float) manning;
        this.maxTiles = maxTiles;
    }

    /**
     * Most tiles that may move at a time (they cost the time). At this limit, or at the one for all tiles, the flow makes and wakes no
     * tile: water that reaches land without a tile runs off and is gone (counted in {@link #removed}), a sleeping tile stays a wall
     * until there is room, and {@link #full} is true.
     */
    public void setMovingLimit(int most) {
        maxMoving = most;
    }

    /**
     * Rivers carry the flood away where they leave the tiles there are, instead of leading it on into new ones. For a flood nothing feeds any more:
     * what is left of it goes down the river out of sight. Counted in {@link #removed}.
     */
    public void setRiversLeave(boolean on) {
        riversLeave = (tx, tz) -> on;
    }

    /** The same, only at the edges of these tiles: far below its source a flood need not be shown, and tiles are few. */
    public void setRiversLeave(Where tiles) {
        riversLeave = tiles;
    }

    /** Some of the tiles. */
    public interface Where {
        boolean at(int tx, int tz);
    }

    /** Lets up to so many threads of a pool help this one with the tiles; the water stays the same to the last bit. Without a free thread it goes on alone. */
    public void setHelpers(Executor pool, int most) {
        helpers = pool;
        helping = most;
    }

    /** The largest step (seconds) at which no wave is slowed yet, for the water there is now; infinite when all sleeps. */
    public double safeStep() {
        double most = 0;
        for (FloodTile t : tiles.values()) if (t.awake()) most = Math.max(most, t.need);
        return cell / most;
    }

    /**
     * Moves the water on by this many seconds in as many steps as it needs: safe ones, but none shorter than smallest and none longer
     * than largest. Returns the number of steps.
     */
    public int advance(double seconds, double smallest, double largest) {
        int n = 0;
        for (double left = seconds; left > 1e-9; n++) {
            double dt = Math.max(smallest, Math.min(largest, safeStep()));
            dt = left / Math.ceil(left / dt - 1e-9);
            step(dt);
            left -= dt;
        }
        return n;
    }

    /**
     * Moves the water on by dt seconds, in one step. Any size stays calm: waves over 0.63 cells a step (less in fast water) are slowed to
     * that. But a step far over {@link #safeStep} holds back deep rivers and lets fast water climb too high: floods use {@link #advance}.
     */
    public void step(double dt) {
        if (!(dt > 0)) throw new IllegalArgumentException("step of " + dt + " s");
        List<FloodTile> run = new ArrayList<>();
        for (FloodTile t : tiles.values()) if (t.awake()) run.add(t);
        moving = run.size();
        full = false;
        for (FloodTile t : run) openEdges(t);
        run.clear();
        for (FloodTile t : tiles.values()) if (t.awake()) run.add(t);
        float d = (float) dt, last = lastDt == 0 ? d : lastDt;
        new Round(run, d, last).go();
        lastDt = d;
        for (FloodTile t : run) {
            t.swap();
            t.changed = ++clock;
            keepLevels(t);
            t.quiet = t.moved ? 0 : t.quiet + 1;
        }
        for (FloodTile t : run) if (t.quiet >= REST_STEPS) t.sleep();
        for (FloodTile t : run) if (t.idle() && !nextToAwake(t)) tiles.remove(key(t.tx, t.tz));
    }

    /** The tiles of one step, shared out one by one among this thread and its helpers. A helper that comes too late finds nothing left to do. */
    private final class Round implements Runnable {
        /** Tiles for which it is worth waking one more thread: about 1 ms of work. */
        private static final int EACH = 8;
        private final List<FloodTile> run;
        private final float dt, last;
        private final AtomicInteger next = new AtomicInteger(), left;
        private final Thread owner = Thread.currentThread();
        private volatile Throwable error;

        Round(List<FloodTile> run, float dt, float last) {
            this.run = run;
            this.dt = dt;
            this.last = last;
            left = new AtomicInteger(run.size());
        }

        void go() {
            try {
                for (int n = Math.min(helping, run.size() / EACH - 1); n > 0; n--) helpers.execute(this);
            } catch (RejectedExecutionException closed) {
                // The pool has ended: this thread does it all.
            }
            run();
            for (int spins = 0; left.get() > 0; spins++) {
                if (spins < 2000) Thread.onSpinWait();
                else LockSupport.parkNanos(this, 1_000_000);
            }
            if (error != null) throw new IllegalStateException("a tile of the flood failed", error);
        }

        @Override
        public void run() {
            for (int k; (k = next.getAndIncrement()) < run.size(); ) {
                try {
                    WORK.get().run(around(run.get(k)), dt, last, cell, manning);
                } catch (Throwable t) {
                    error = t;
                } finally {
                    if (left.decrementAndGet() == 0) LockSupport.unpark(owner);
                }
            }
        }
    }

    /** Makes or wakes the neighbours the water at the tile's edges is about to run into. */
    private void openEdges(FloodTile t) {
        for (int side = 0; side < 4; side++) {
            int dx = side == 0 ? -1 : side == 1 ? 1 : 0, dz = side == 2 ? -1 : side == 3 ? 1 : 0;
            FloodTile o = tiles.get(key(t.tx + dx, t.tz + dz));
            if (o != null && o.awake()) continue;
            for (int n = 0; n < TILE; n++) {
                int k = dx != 0 ? n * TILE + (dx < 0 ? 0 : TILE - 1) : (dz < 0 ? 0 : TILE - 1) * TILE + n;
                if (o == null) {
                    if (t.water[k] <= FILM) continue;
                    if (t.river != null && t.river[k] > 0 && riversLeave.at(t.tx, t.tz)) {
                        if (t.held == null || t.held[k] == FloodTile.FREE) setWater(t, k, 0);
                        continue;
                    }
                    if (moving >= maxMoving || tiles.size() >= maxTiles) {
                        full = true;
                        if (t.held == null || t.held[k] == FloodTile.FREE) setWater(t, k, 0);
                        continue;
                    }
                    o = make(t.tx + dx, t.tz + dz);
                    if (o == null) break;
                }
                int q = k - dx * (TILE - 1) - dz * (TILE - 1) * TILE;
                int sill = Math.max(t.ground[k], o.ground[q]), a = t.ground[k] + t.water[k], b = o.ground[q] + o.water[q];
                if (Math.max(a, b) - sill > FILM && Math.abs(Math.max(a, sill) - Math.max(b, sill)) > WAKE) {
                    if (moving >= maxMoving) {
                        full = true;
                        break;
                    }
                    moving++;
                    o.wake();
                    break;
                }
            }
        }
    }

    private FloodTile[] around(FloodTile t) {
        FloodTile[] near = new FloodTile[9];
        for (int b = 0; b < 9; b++) {
            FloodTile o = tiles.get(key(t.tx + b % 3 - 1, t.tz + b / 3 - 1));
            near[b] = o != null && o.awake() ? o : null;
        }
        return near;
    }

    private boolean nextToAwake(FloodTile t) {
        for (FloodTile o : around(t)) if (o != null) return true;
        return false;
    }

    private void keepLevels(FloodTile t) {
        if (t.held == null) return;
        for (int k = 0; k < FloodTile.CELLS; k++) {
            if (t.held[k] != FloodTile.FREE) setWater(t, k, Math.max(0, t.held[k] - t.ground[k]));
        }
    }

    private void setWater(FloodTile t, int k, int to) {
        int d = to - t.water[k];
        if (d > 0) added += d; else removed -= d;
        t.water[k] = to;
        t.changed = ++clock;
        if (to > 0) t.wet = true;
        t.need = Math.max(t.need, FloodTile.wave(to));
    }

    static long key(int tx, int tz) {
        return (long) tx << 32 | tz & 0xffffffffL;
    }

    private static int units(double blocks) {
        return Math.toIntExact(Math.round(blocks / UNIT));
    }

    private static int inTile(int x, int z) {
        return Math.floorMod(z, TILE) * TILE + Math.floorMod(x, TILE);
    }

    private FloodTile find(int x, int z) {
        return tiles.get(key(Math.floorDiv(x, TILE), Math.floorDiv(z, TILE)));
    }

    /** The tile, made if it is not there; null when the ground is not known yet or there are too many tiles. */
    private FloodTile make(int tx, int tz) {
        FloodTile t = tiles.get(key(tx, tz));
        if (t != null) return t;
        if (tiles.size() >= maxTiles) {
            full = true;
            return null;
        }
        if (!ground.fill(tx, tz, heights)) return null;
        t = new FloodTile(tx, tz);
        for (int k = 0; k < FloodTile.CELLS; k++) t.ground[k] = units(checked(heights[k]));
        float[] levels = ground.held(tx, tz);
        if (levels != null) {
            t.heldByGround = true;
            for (int k = 0; k < FloodTile.CELLS; k++) if (!Float.isNaN(levels[k])) t.hold(k, units(checked(levels[k])));
            keepLevels(t);
        }
        float[] river = ground.river(tx, tz);
        if (river != null) {
            t.river = new int[FloodTile.CELLS];
            for (int k = 0; k < FloodTile.CELLS; k++) t.river[k] = units(Math.max(0, checked(river[k])));
        }
        t.changed = ++clock;
        tiles.put(key(tx, tz), t);
        return t;
    }

    static double checked(double height) {
        if (!(height >= -2047 && height <= 2047)) throw new IllegalArgumentException("height " + height);
        return height;
    }

    /** Pours water (blocks³) into a cell. Returns what went in: all of it, or 0 where there is no room for another tile or no ground yet. */
    public double add(int x, int z, double volume) {
        int d = units(volume / (cell * cell));
        if (d <= 0) return 0;
        FloodTile t = make(Math.floorDiv(x, TILE), Math.floorDiv(z, TILE));
        if (t == null) return 0;
        int k = inTile(x, z);
        setWater(t, k, Math.addExact(t.water[k], d));
        t.wake();
        return d * UNIT * cell * cell;
    }

    /** Takes up to this much water (blocks³) out of a cell (drains, pumps). Returns what came out. */
    public double remove(int x, int z, double volume) {
        FloodTile t = find(x, z);
        if (t == null) return 0;
        int k = inTile(x, z), d = Math.min(units(volume / (cell * cell)), t.water[k]);
        if (d <= 0) return 0;
        setWater(t, k, t.water[k] - d);
        t.wake();
        return d * UNIT * cell * cell;
    }

    /** Holds the water in a cell at a level from now on: the sea takes what comes and, in a storm surge, gives what is missing. */
    public boolean hold(int x, int z, double level) {
        FloodTile t = make(Math.floorDiv(x, TILE), Math.floorDiv(z, TILE));
        if (t == null) return false;
        int k = inTile(x, z), to = units(checked(level));
        if (t.held != null && t.held[k] == to) return true;
        t.hold(k, to);
        t.heldByGround = false;
        setWater(t, k, Math.max(0, to - t.ground[k]));
        t.wake();
        return true;
    }

    /** New ground height of a cell (a wall built or broken). Its water stays, on top. No-op where there is no tile: the ground is read later. */
    public void setGround(int x, int z, double height) {
        FloodTile t = find(x, z);
        if (t == null) return;
        int k = inTile(x, z), to = units(checked(height));
        if (t.ground[k] == to) return;
        t.ground = t.ground.clone();
        t.ground[k] = to;
        t.changed = ++clock;
        t.wake(); // the next step wakes the tiles beside it if their water now stands higher or lower
    }

    /** Dries every cell by this depth (blocks): soaking away and evaporation, also where the water sleeps. Held cells stay. */
    public void soak(double depth) {
        int d = units(depth);
        if (d <= 0) return;
        for (var it = tiles.values().iterator(); it.hasNext(); ) {
            FloodTile t = it.next();
            boolean wet = false;
            for (int k = 0; k < FloodTile.CELLS; k++) {
                int w = t.water[k];
                if (w == 0) continue;
                if (t.held == null || t.held[k] == FloodTile.FREE) setWater(t, k, w = Math.max(0, w - d));
                wet |= w != 0;
            }
            t.wet = wet;
            if (t.idle()) it.remove();
        }
    }

    /** Water depth in a cell, blocks. */
    public double depth(int x, int z) {
        FloodTile t = find(x, z);
        return t == null ? 0 : t.water[inTile(x, z)] * UNIT;
    }

    /** Height of the water's surface, or of the ground where it is dry; NaN where no water has come near. */
    public double level(int x, int z) {
        FloodTile t = find(x, z);
        if (t == null) return Double.NaN;
        int k = inTile(x, z);
        return ((long) t.ground[k] + t.water[k]) * UNIT;
    }

    /** Speed of the water in the middle of a cell to the east, blocks a second. */
    public double speedX(int x, int z) {
        return 0.5 * (face(x, z, true) + face(x + 1, z, true));
    }

    /** Speed to the south. */
    public double speedZ(int x, int z) {
        return 0.5 * (face(x, z, false) + face(x, z + 1, false));
    }

    private double face(int x, int z, boolean east) {
        FloodTile t = find(x, z);
        if (t == null || !t.awake()) return 0;
        return (east ? t.now.u : t.now.v)[inTile(x, z)];
    }

    /** All water there is now, blocks³. */
    public double volume() {
        return units() * UNIT * cell * cell;
    }

    /** All water there is, in whole units: exactly {@link #balance}. */
    long units() {
        long sum = 0;
        for (FloodTile t : tiles.values()) for (int w : t.water) sum += w;
        return sum;
    }

    /** Units that came in minus units that went out. */
    long balance() {
        return added - removed;
    }

    /** Water that came in since the start (poured, or from held cells), blocks³. */
    public double added() {
        return added * UNIT * cell * cell;
    }

    /** Water that went out since the start, blocks³. */
    public double removed() {
        return removed * UNIT * cell * cell;
    }

    public int tileCount() {
        return tiles.size();
    }

    public int awakeTiles() {
        int n = 0;
        for (FloodTile t : tiles.values()) if (t.awake()) n++;
        return n;
    }

    /** What the water looks like now, for other threads. Tiles that did not change since the shot before are shared with it. */
    public FloodShot shot(FloodShot before) {
        Map<Long, FloodShot.Tile> now = new HashMap<>(tiles.size() * 2);
        for (var e : tiles.entrySet()) {
            FloodTile t = e.getValue();
            FloodShot.Tile old = before == null ? null : before.tiles.get(e.getKey());
            now.put(e.getKey(), old != null && old.changed() == t.changed ? old : FloodShot.Tile.of(t));
        }
        return new FloodShot(now, cell);
    }

    /** Whether a limit stopped water, in the last step or since. */
    public boolean full() {
        return full;
    }

    void setFull(boolean full) {
        this.full = full;
    }
}
