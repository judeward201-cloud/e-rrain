package com.earthterrain.gen.underground;

import com.earthterrain.gen.chunk.ColumnSampler;
import com.earthterrain.gen.core.RegionSource;
import com.earthterrain.gen.core.RockField;
import com.earthterrain.gen.core.Simplex;
import com.earthterrain.gen.region.RegionJobs;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Where the underground rivers run (G1.6.5): at most one per {@link #CELL}-block cell, and all of it inside the cell, so a chunk only asks
 * for its own cell. A river starts at a sinkhole beside a small stream that runs into it ({@link SinkStream}), else at one on dry, fairly level ground over limestone or chalk (or shale, where a cell has none), runs downhill under the land, keeps to
 * rock that dissolves where it can, and is kept only if {@link WaterGuard}'s own limits allow every block of it. A function of the seed and
 * the cell (cached), so chunks agree whatever order they are made in. {@link #ahead} plans a cell in the background before a chunk needs it (G5.2.10).
 */
public final class CaveRivers {
    public static final int CELL = 1024;
    /** Share of cells that try. */
    static final double CHANCE = 0.4;
    /** A cell tries this many spots, and this many ways out of each. */
    private static final int SPOTS = 14, WAYS = 4;
    /** Blocks between turns, and the shortest and longest river (blocks). */
    private static final int STEP = 8, SHORTEST = 240, LONGEST = 640;
    /** The sinkhole keeps this far from the cell's edge, everything else {@link #EDGE}. */
    private static final int INSIDE = 60, EDGE = 32;
    /** Dry ground needed round a sinkhole, and how near water must be to count as feeding it. */
    static final int DRY = 24, FED = 160;
    /** Depth of the first pool under the ground. */
    private static final int SHALLOW = 34, DEEP = 66;
    /** Streams with a smaller half-width may run into a sinkhole; most of those sinkholes a cell tries to lead on into a cave. */
    private static final double SMALL = 5;
    private static final int BY_STREAM = 5;
    /** Dry ground needed round a sinkhole beside its stream. */
    private static final int DRY_BY_STREAM = 16, UNEVEN_BY_STREAM = 8;
    /** Spots a cell looks at closely. */
    private static final int MOST_LOOKS = 400;
    /** Most room over the water in a stretch. */
    private static final int ROOM = 11;

    /** Tools turn it off to compare: no sinkholes beside streams. */
    static volatile boolean STREAMS = true;

    /** A cell's river and the chunks of the cell it touches. */
    private record Plan(CaveRiver river, BitSet chunks) {}

    private static final Plan NONE = new Plan(null, null);

    public final long seed;
    private final RegionSource rm;
    private final ConcurrentHashMap<Long, Cell> cells = new ConcurrentHashMap<>();
    private final AtomicLong clock = new AtomicLong();

    /** Planned cells kept; the ones not asked for longest go first, and are planned again when needed. */
    static final int MOST_CELLS = 256;

    /** Tools turn it off to compare: every cell is planned by the first chunk that needs it. */
    public static volatile boolean AHEAD = true;

    /** Its priority: under that of the threads that make chunks and regions. */
    private static final int BACKGROUND = Thread.NORM_PRIORITY - 2;

    /** One thread that gives way to all others, nearest cell to a player first. It has its own pool: planning may wait for a region. */
    private static final ThreadPoolExecutor POOL = RegionJobs.pool(1, "earth_terrain-cave-rivers");

    /** A cell being planned or done. Whoever takes it first plans it, the others wait for that one. */
    private static final class Cell {
        final AtomicBoolean taken = new AtomicBoolean();
        final CompletableFuture<Plan> plan = new CompletableFuture<>();
        volatile long lastUse;
        /** The background thread at work on it, and whether a chunk waits for that. */
        volatile Thread background;
        volatile boolean wanted;
    }

    public CaveRivers(RegionSource rm) {
        this.rm = rm;
        seed = rm.seed();
    }

    /** Whether the cell of the block (x, z) tries for a river: then all of the cell's ground may be read. */
    public static boolean tries(long seed, int x, int z) {
        return Simplex.hash01(seed ^ 0xCA7E51BE5L, Math.floorDiv(x, CELL), Math.floorDiv(z, CELL)) < CHANCE;
    }

    /** The river of a cell, or null. */
    public CaveRiver at(int cx, int cz) {
        return plan(cx, cz).river;
    }

    private Plan plan(int cx, int cz) {
        if (!tries(seed, cx * CELL, cz * CELL)) return NONE;
        while (true) {
            Cell c = cell(cx, cz);
            // Still waiting in the background's queue: not worth waiting for, this thread plans it.
            if (c.taken.compareAndSet(false, true)) {
                work(cx, cz, c);
                return c.plan.join();
            }
            if (!c.plan.isDone()) {
                // A chunk that waits must not wait for a thread that gives way to everything.
                c.wanted = true;
                Thread t = c.background;
                if (t != null) t.setPriority(Thread.NORM_PRIORITY);
            }
            try {
                return c.plan.join();
            } catch (CompletionException e) {
                // Another thread failed at it and took the cell out: this one tries itself, as if it had been alone.
            }
        }
    }

    private static long key(int cx, int cz) {
        return (long) cx << 32 | cz & 0xFFFFFFFFL;
    }

    private Cell cell(int cx, int cz) {
        Cell c = cells.get(key(cx, cz));
        if (c == null) {
            c = cells.computeIfAbsent(key(cx, cz), k -> new Cell());
            c.lastUse = clock.incrementAndGet();
            if (cells.size() > MOST_CELLS) evict();
        } else c.lastUse = clock.incrementAndGet();
        return c;
    }

    private synchronized void evict() {
        while (cells.size() > MOST_CELLS) {
            Long oldest = null;
            long least = Long.MAX_VALUE;
            for (var e : cells.entrySet()) {
                Cell c = e.getValue();
                if (c.lastUse < least && c.plan.isDone()) { least = c.lastUse; oldest = e.getKey(); }
            }
            if (oldest == null) return;
            cells.remove(oldest);
        }
    }

    private void work(int cx, int cz, Cell c) {
        try {
            c.plan.complete(new Planner(cx, cz).make());
        } catch (Throwable t) {
            // The next one to ask tries again.
            cells.remove(key(cx, cz), c);
            c.plan.completeExceptionally(t);
        }
    }

    /** Plans a cell in the background, unless that is done or under way. Never waits. The cell's regions should be there already. */
    public void ahead(int cx, int cz) {
        if (!AHEAD || !tries(seed, cx * CELL, cz * CELL) || cells.containsKey(key(cx, cz))) return;
        Cell c = new Cell();
        c.lastUse = clock.incrementAndGet();
        if (cells.putIfAbsent(key(cx, cz), c) != null) return;
        if (cells.size() > MOST_CELLS) evict();
        POOL.execute(RegionJobs.job(cx, cz, CELL, () -> {
            if (!c.taken.compareAndSet(false, true)) return;
            Thread me = Thread.currentThread();
            me.setPriority(BACKGROUND); // also after a chunk raised it for the cell before
            c.background = me;
            // Set after the thread is known, so a chunk that begins to wait right now raises it itself.
            if (c.wanted) me.setPriority(Thread.NORM_PRIORITY);
            try {
                work(cx, cz, c);
            } finally {
                c.background = null;
            }
        }));
    }

    /** Drops what the background has not begun yet (the server stopped). A cell dropped here is planned by whoever asks for it. */
    public static void stop() {
        POOL.getQueue().clear();
    }

    /** For tests: a cell that is done, without a river. */
    void remember(int cx, int cz) {
        Cell c = new Cell();
        c.taken.set(true);
        c.plan.complete(NONE);
        c.lastUse = clock.incrementAndGet();
        cells.put(key(cx, cz), c);
        if (cells.size() > MOST_CELLS) evict();
    }

    /** Cells that are done. */
    int planned() {
        return (int) cells.values().stream().filter(c -> c.plan.isDone()).count();
    }

    /** Cells planned or on their way. */
    int cells() {
        return cells.size();
    }

    /** The river in the chunk at (x0, z0), or null. */
    public CaveRiver near(int x0, int z0) {
        Plan p = plan(Math.floorDiv(x0, CELL), Math.floorDiv(z0, CELL));
        return p.river != null && p.chunks.get(chunk(x0, z0)) ? p.river : null;
    }

    /** The river in the chunk at (x0, z0) or one beside it, or null. A river keeps away from its cell's edge, so the chunk's own cell is enough. */
    CaveRiver around(int x0, int z0) {
        Plan p = plan(Math.floorDiv(x0, CELL), Math.floorDiv(z0, CELL));
        if (p.river == null) return null;
        int cx = Math.floorMod(x0, CELL) / 16, cz = Math.floorMod(z0, CELL) / 16, n = CELL / 16;
        for (int j = Math.max(0, cz - 1); j <= Math.min(n - 1, cz + 1); j++) for (int i = Math.max(0, cx - 1); i <= Math.min(n - 1, cx + 1); i++) {
            if (p.chunks.get(j * n + i)) return p.river;
        }
        return null;
    }

    /** What keeps features and structures from cutting open a river in the chunk at (x0, z0) or beside it, or null: no river there. */
    public RiverKeep keep(int x0, int z0) {
        CaveRiver r = around(x0, z0);
        return r == null ? null : new RiverKeep(r, x0, z0);
    }

    /** Lowest and highest block any river takes up in a rectangle ({@link CaveRiver#span}), or null. */
    public int[] span(int x0, int z0, int x1, int z1) {
        int[] out = null;
        for (int cz = Math.floorDiv(z0, CELL); cz <= Math.floorDiv(z1, CELL); cz++) for (int cx = Math.floorDiv(x0, CELL); cx <= Math.floorDiv(x1, CELL); cx++) {
            CaveRiver r = at(cx, cz);
            int[] s = r == null ? null : r.span(x0, z0, x1, z1);
            if (s == null) continue;
            out = out == null ? s : new int[]{Math.min(out[0], s[0]), Math.max(out[1], s[1])};
        }
        return out;
    }

    /** The river whose sinkhole is nearest to (x, z), within {@code maxCells} cells, or null (for /tc locate cave_river). */
    public CaveRiver nearest(int x, int z, int maxCells) {
        return nearest(x, z, maxCells, this::at);
    }

    interface Cells {
        CaveRiver at(int cx, int cz);
    }

    static CaveRiver nearest(int x, int z, int maxCells, Cells cells) {
        int ccx = Math.floorDiv(x, CELL), ccz = Math.floorDiv(z, CELL);
        CaveRiver best = null;
        double bestD = Double.MAX_VALUE;
        for (int ring = 0; ring <= maxCells; ring++) {
            // Nothing in this ring of cells or further out can be nearer.
            if (bestD <= (ring - 1.0) * CELL) break;
            for (int cz = ccz - ring; cz <= ccz + ring; cz++) for (int cx = ccx - ring; cx <= ccx + ring; cx++) {
                if (Math.max(Math.abs(cx - ccx), Math.abs(cz - ccz)) != ring) continue;
                CaveRiver r = cells.at(cx, cz);
                if (r == null) continue;
                double d = Math.hypot(r.headX - (double) x, r.headZ - (double) z);
                if (d < bestD) { bestD = d; best = r; }
            }
        }
        return best;
    }

    private static int chunk(int x, int z) {
        return Math.floorMod(z, CELL) / 16 * (CELL / 16) + Math.floorMod(x, CELL) / 16;
    }

    /** Works out one cell's river. */
    private final class Planner {
        final int x0, z0;
        final long hash;
        final ColumnSampler cs = new ColumnSampler(rm);
        /** The column last looked at. */
        ColumnSampler.Column c;
        /** Columns looked at so far: the spots beside a stream lie close together, and the ways out of one start alike. */
        final HashMap<Long, ColumnSampler.Column> seen = new HashMap<>();
        /** The guard's limits per chunk, under the ground and under water only: every try asks for much the same ones. */
        final HashMap<Integer, int[]> limits = new HashMap<>(), waterLimits = new HashMap<>();
        final RockField rocks = new RockField(rm.noise());
        final Simplex noise;
        int bx = Integer.MIN_VALUE, bz;

        // The walk: its points, falls and levels, and how many steps lie in soft rock.
        final double[] px = new double[LONGEST / STEP + 2], pz = px.clone(), stepAt = new double[64];
        final int[] level = new int[65];
        int n, steps, soft;
        /** The stream that can run into the sinkhole looked at, or null. */
        SinkStream feed;

        Planner(int cx, int cz) {
            x0 = cx * CELL;
            z0 = cz * CELL;
            hash = Simplex.mix(seed ^ 0x51BE5L ^ cx * 0x9E3779B97F4A7C15L ^ cz * 0xC2B2AE3D27D4EB4FL);
            noise = new Simplex(hash);
            cs.keepLips();
        }

        double unit(int salt) {
            return Simplex.hash01(hash, salt, 77);
        }

        void look(int x, int z) {
            // Mixed: Long's own hash is the same for all columns on a diagonal.
            c = seen.computeIfAbsent(Simplex.mix((long) x << 32 | z & 0xFFFFFFFFL), k -> {
                gather(x, z);
                ColumnSampler.Column o = new ColumnSampler.Column();
                cs.sample(x, z, o);
                return o;
            });
        }

        /** Collects the rivers round a column, once for many. */
        void gather(int x, int z) {
            if (bx == Integer.MIN_VALUE || Math.abs(x - bx) > 64 || Math.abs(z - bz) > 64) {
                bx = x; bz = z;
                cs.prepareRivers(x - 80, z - 80, x + 80, z + 80);
            }
        }

        boolean wet() {
            return c.waterTop > c.surfaceY || c.river || c.lake;
        }

        /** Highest block the roof may reach under the column last looked at, with some to spare for what lies between. */
        int cover() {
            return c.groundY() - (wet() || c.seaCave ? WaterGuard.BED + 6 : WaterGuard.GROUND + 3);
        }

        /** How well water cuts a cave in the rock at a block: 0 limestone and chalk, which dissolve, 1 weak shale, 2 hard rock. */
        int hard(int x, int y, int z) {
            rocks.column(x, z);
            return hard(y);
        }

        int hard(int y) {
            int r = rocks.rock(y);
            return r == RockField.LIMESTONE || r == RockField.CHALK ? 0 : r == RockField.SHALE ? 1 : 2;
        }

        Plan make() {
            Plan p = STREAMS ? byStream() : null;
            if (p != null) return p;
            // Over limestone or chalk if any spot allows it, else over shale.
            for (int i = 0; i < 2 * SPOTS; i++) {
                int t = i % SPOTS, rock = i / SPOTS;
                int x = x0 + INSIDE + (int) (unit(10 * t) * (CELL - 2 * INSIDE)), z = z0 + INSIDE + (int) (unit(10 * t + 1) * (CELL - 2 * INSIDE));
                look(x, z);
                int ground = c.surfaceY;
                if (!dryLand()) continue;
                int first = first(x, z, ground, rock, unit(10 * t + 2));
                if (first == Integer.MIN_VALUE) continue;
                int rim = rim(x, z, DRY, 6);
                if (rim == Integer.MIN_VALUE) continue;
                feed = null;
                double turn = unit(10 * t + 3) * 2 * Math.PI;
                for (int w = 0; w < WAYS; w++) {
                    walk(x, z, first, turn + w * 2 * Math.PI / WAYS, t * WAYS + w);
                    p = finish(ground, rim, 2);
                    if (p != null) return p;
                }
            }
            return NONE;
        }

        /** Height of the first pool under a spot, in rock of that hardness, or MIN_VALUE. */
        int first(int x, int z, int ground, int rock, double u) {
            for (int k = 0, from = (int) (u * 9); k < 9; k++) {
                int y = ground - SHALLOW - (from + k) % 9 * (DEEP - SHALLOW) / 8;
                if (hard(x, y, z) == rock && hard(x, y - 8, z) <= rock) return y;
            }
            return Integer.MIN_VALUE;
        }

        /** Whether {@link #first} can find rock for any ground a sinkhole beside a stream of this level may have: far cheaper than the column. */
        boolean soluble(int x, int z, int level) {
            rocks.column(x, z);
            for (int y = level - DEEP; y <= level + SinkStream.DEEPEST - SHALLOW; y++) {
                int h = hard(y);
                if (h < 2 && hard(y - 8) <= h) return true;
            }
            return false;
        }

        /** Streams that run over limestone or chalk lose water into it: a sinkhole beside a small one, if the cell has a place for that. */
        Plan byStream() {
            cs.prepareRivers(x0, z0, x0 + CELL - 1, z0 + CELL - 1);
            int[] mid = cs.narrowRiverBlocks(x0 + EDGE, z0 + EDGE, x0 + CELL - EDGE, z0 + CELL - EDGE, SMALL, 12);
            bx = Integer.MIN_VALUE;
            // Along all of them from a start of its own, limestone and chalk before shale. A spot is sifted by the cheapest checks first.
            int m = mid.length / 2, tried = 0, looked = 0, start = (int) (unit(20000) * m), later = 0;
            int[] shale = new int[2 * BY_STREAM];
            for (int i = 0; i < m && tried < BY_STREAM && looked < MOST_LOOKS; i++) {
                int k = (start + i) % m, sx = mid[2 * k], sz = mid[2 * k + 1];
                look(sx, sz);
                if (!c.river || c.lake || c.waterTop <= c.surfaceY) continue;
                int level = c.waterTop;
                for (int side = 0; side < 8 && tried < BY_STREAM; side++) {
                    int ax = ax(side), az = az(side), x = sinkX(k, side, sx), z = sinkZ(k, side, sz);
                    if (x < x0 + INSIDE || z < z0 + INSIDE || x > x0 + CELL - INSIDE || z > z0 + CELL - INSIDE) continue;
                    double rough = cs.roughSurface(x, z);
                    if (rough < level - 4 || rough > level + SinkStream.DEEPEST + 6) continue;
                    looked++;
                    if (!soluble(x, z, level)) continue;
                    look(x, z);
                    int ground = c.surfaceY;
                    if (!dryLand() || ground < level || ground > level + SinkStream.DEEPEST) continue;
                    int first = first(x, z, ground, 0, unit(salt(k, side) + 2));
                    if (first == Integer.MIN_VALUE) {
                        if (later < shale.length && first(x, z, ground, 1, unit(salt(k, side) + 2)) != Integer.MIN_VALUE && rim(x, z, DRY_BY_STREAM, UNEVEN_BY_STREAM) != Integer.MIN_VALUE) {
                            shale[later++] = k;
                            shale[later++] = side;
                        }
                        continue;
                    }
                    Plan p = lead(x, z, sx, sz, ax, az, ground, first, tried);
                    if (p != null) return p;
                    if (feed != null) tried++;
                }
            }
            for (int i = 0; i < later && tried < BY_STREAM; i += 2) {
                int k = shale[i], side = shale[i + 1], sx = mid[2 * k], sz = mid[2 * k + 1], x = sinkX(k, side, sx), z = sinkZ(k, side, sz);
                look(x, z);
                int ground = c.surfaceY;
                Plan p = lead(x, z, sx, sz, ax(side), az(side), ground, first(x, z, ground, 1, unit(salt(k, side) + 2)), tried);
                if (p != null) return p;
                if (feed != null) tried++;
            }
            feed = null;
            return null;
        }

        int salt(int k, int side) {
            return 20001 + 32 * k + 4 * side;
        }

        int ax(int side) {
            return side % 4 == 0 ? 1 : side % 4 == 1 ? -1 : 0;
        }

        int az(int side) {
            return side % 4 == 2 ? 1 : side % 4 == 3 ? -1 : 0;
        }

        /** Distance of the spot from the stream along its side: four near ones, then four further off. */
        int far(int k, int side) {
            return (side < 4 ? 22 : 31) + (int) (9 * unit(salt(k, side)));
        }

        int aside(int k, int side) {
            return (int) (0.5 * far(k, side) * (unit(salt(k, side) + 1) - 0.5));
        }

        int sinkX(int k, int side, int sx) {
            return sx - ax(side) * far(k, side) + az(side) * aside(k, side);
        }

        int sinkZ(int k, int side, int sz) {
            return sz - az(side) * far(k, side) - ax(side) * aside(k, side);
        }

        /** The river from a sinkhole that the stream at (sx, sz) can run into, or null; {@link #feed} stays null if it can't. */
        Plan lead(int x, int z, int sx, int sz, int ax, int az, int ground, int first, int salt) {
            feed = null;
            int rim = rim(x, z, DRY_BY_STREAM, UNEVEN_BY_STREAM);
            if (rim == Integer.MIN_VALUE) return null;
            feed = SinkStream.plan(x, z, ax, az, sx, sz, land, noise);
            if (feed != null && !inCell(feed)) feed = null;
            if (feed == null) return null;
            double in = Math.atan2(az, ax);
            for (int w = 0; w < 4; w++) {
                walk(x, z, first, in + (w % 2 == 0 ? 1 : -1) * Math.toRadians(w < 2 ? 85 : 125), 504 + 4 * salt + w);
                Plan p = finish(ground, rim, 2);
                if (p != null) return p;
            }
            return null;
        }

        boolean inCell(SinkStream f) {
            return f.x0 >= x0 + 16 && f.z0 >= z0 + 16 && f.x0 + f.w <= x0 + CELL - 16 && f.z0 + f.d <= z0 + CELL - 16;
        }

        final SinkStream.Land land = new SinkStream.Land() {
            @Override
            public boolean look(int x, int z) {
                Planner.this.look(x, z);
                return c.roofLo == Integer.MIN_VALUE && c.fallTop <= Math.max(c.waterTop, c.surfaceY) && !c.seaCave && !c.fallCave && !c.nearSea && !c.lake;
            }

            @Override
            public int ground() {
                return c.surfaceY;
            }

            @Override
            public int water() {
                return c.waterTop > c.surfaceY ? c.waterTop : Integer.MIN_VALUE;
            }
        };

        boolean dryLand() {
            return !wet() && !c.nearSea && c.surfaceY >= ColumnSampler.SEA_TOP + 6;
        }

        /** Lowest ground round a sinkhole, or MIN_VALUE where one doesn't fit: water near, uneven ground, or an overhang. */
        int rim(int x, int z, int dry, int uneven) {
            int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE;
            // Most uneven spots show at the corners.
            for (int k = 0; k < 4; k++) {
                look(x + (k & 1) * 16 - 8, z + (k >> 1) * 16 - 8);
                if (!dryLand()) return Integer.MIN_VALUE;
                lo = Math.min(lo, c.surfaceY);
                hi = Math.max(hi, c.surfaceY);
            }
            if (hi - lo > uneven) return Integer.MIN_VALUE;
            for (int dz = -dry; dz <= dry; dz += 4) for (int dx = -dry; dx <= dry; dx += 4) {
                look(x + dx, z + dz);
                if (!dryLand()) return Integer.MIN_VALUE;
                if (Math.abs(dx) > 8 || Math.abs(dz) > 8) continue;
                gather(x + dx, z + dz);
                if (cs.holdsLip(x + dx, z + dz)) return Integer.MIN_VALUE;
                lo = Math.min(lo, c.surfaceY);
                hi = Math.max(hi, c.surfaceY);
            }
            return hi - lo > uneven || cs.seaCaveBlocks(x - dry, z - dry, x + dry, z + dry).length > 0 ? Integer.MIN_VALUE : lo;
        }

        /** Walks from the sinkhole as far as the ground above allows, falling a little now and then. */
        void walk(int x, int z, int first, double heading, int salt) {
            int most = SHORTEST + (int) (unit(1000 + salt) * (LONGEST - SHORTEST)), l = first;
            px[0] = x + 0.5; pz[0] = z + 0.5;
            n = 1; steps = 0; soft = 0;
            level[0] = l;
            double nextFall = 34 + 20 * unit(2000 + salt), h = heading;
            while (n * STEP <= most) {
                double s = (n - 1) * STEP, wander = 0.5 * noise.noise(s / 90, 31 + 9 * salt), best = Double.MAX_VALUE, bestH = 0;
                int bestCover = 0;
                boolean bestRock = false;
                for (int k = n == 1 ? 0 : -2; k <= (n == 1 ? 0 : 2); k++) {
                    double a = h + k * 0.24, nx = px[n - 1] + STEP * Math.cos(a), nz = pz[n - 1] + STEP * Math.sin(a);
                    if (!free(nx, nz)) continue;
                    look((int) Math.floor(nx + 12 * Math.cos(a)), (int) Math.floor(nz + 12 * Math.sin(a)));
                    int room = cover(), ground = c.groundY();
                    look((int) Math.floor(nx), (int) Math.floor(nz));
                    room = Math.min(room, cover());
                    int rock = hard((int) Math.floor(nx), l, (int) Math.floor(nz));
                    // Room above first, then rock that dissolves, then downhill, then its own bends.
                    double score = 3 * Math.max(0, l + ROOM + 8 - room) + 0.75 * rock + 0.03 * ground + 2.5 * Math.abs(k * 0.24 - wander);
                    if (score < best) { best = score; bestH = a; bestCover = room; bestRock = rock < 2; }
                }
                if (best == Double.MAX_VALUE) break;
                boolean tight = bestCover < l + ROOM + 4;
                double since = steps == 0 ? s - 12 : s - stepAt[steps - 1];
                if (since >= 20 && (tight || s >= nextFall) && l > CaveCarver.LAVA_TOP + 60) {
                    int drop = tight || unit(3000 + 64 * salt + steps) < 0.4 ? 3 : 2;
                    stepAt[steps++] = s;
                    level[steps] = l -= drop;
                    nextFall = s + 32 + 36 * unit(9000 + 64 * salt + steps);
                }
                if (bestCover < l + ROOM) break;
                h = bestH;
                if (bestRock) soft++;
                px[n] = px[n - 1] + STEP * Math.cos(h);
                pz[n] = pz[n - 1] + STEP * Math.sin(h);
                n++;
            }
            while (steps > 0 && stepAt[steps - 1] >= (n - 1) * STEP) steps--;
        }

        /** Inside the cell and clear of the river so far. */
        boolean free(double x, double z) {
            if (x < x0 + EDGE || z < z0 + EDGE || x > x0 + CELL - EDGE || z > z0 + CELL - EDGE) return false;
            for (int i = 0; i < n - 5; i++) if (Math.hypot(x - px[i], z - pz[i]) < 30) return false;
            return true;
        }

        /** The river of the walk, if every block of it may be dug; shortened at most {@code cuts} times where one may not. */
        Plan finish(int ground, int rim, int cuts) {
            double length = (n - 1) * STEP;
            if (length < SHORTEST || soft < 0.5 * n) return null;
            double radius = 12 + 6 * unit(7001), room = radius + CaveRiver.SHORE;
            // No fall near the lake: it lies on one level with everything beside it.
            int k = steps;
            for (int i = steps - 1; i >= 0; i--) {
                boolean clash = false;
                for (int j = 0; j < n && !clash; j++) clash = j * STEP <= stepAt[i] + 4 && Math.hypot(px[j] - px[n - 1], pz[j] - pz[n - 1]) < room + CaveRiver.WIDE;
                if (clash) k = i;
            }
            double[] lx = smooth(px, n), lz = smooth(pz, n);
            // Smoothing cuts corners: falls stay at the same share of the length.
            double len = 0;
            for (int i = 1; i < lx.length; i++) len += Math.hypot(lx[i] - lx[i - 1], lz[i] - lz[i - 1]);
            double[] at = Arrays.copyOf(stepAt, k);
            for (int i = 0; i < k; i++) at[i] *= len / length;
            CaveRiver r = new CaveRiver(lx, lz, at, Arrays.copyOf(level, k + 1), radius, ground, rim, feed != null || fed(), feed, noise);
            if (feed != null && !CaveRiver.fits(feed.axisX, feed.axisZ, Math.atan2(lz[1] - lz[0], lx[1] - lx[0]))) return null;
            BitSet chunks = new BitSet();
            // Bad before this is too short even when cut there (keep, below).
            double least = cuts == 0 ? Double.MAX_VALUE : ((SHORTEST / STEP + 1) * STEP + radius + 10) * len / length - 1e-6;
            double bad = check(r, chunks, least);
            if (bad < 0) {
                if (feed != null) for (int z = feed.z0; z < feed.z0 + feed.d; z++) for (int x = feed.x0; x < feed.x0 + feed.w; x++) {
                    if (feed.touches(x, z)) chunks.set(chunk(x, z));
                }
                return new Plan(r, chunks);
            }
            // Too near the ground or water at some place: end before it.
            int keep = (int) ((bad * length / len - radius - 10) / STEP);
            if (cuts == 0 || keep >= n || (keep - 1) * STEP < SHORTEST) return null;
            soft = soft * keep / n;
            n = keep;
            while (steps > 0 && stepAt[steps - 1] >= (n - 1) * STEP) steps--;
            return finish(ground, rim, cuts - 1);
        }

        /** Each corner cut in two (Chaikin), the ends kept. */
        double[] smooth(double[] v, int n) {
            double[] o = new double[2 * n - 2];
            int m = 0;
            o[m++] = v[0];
            for (int i = 1; i < n - 1; i++) {
                o[m++] = 0.75 * v[i] + 0.25 * v[i - 1];
                o[m++] = 0.75 * v[i] + 0.25 * v[i + 1];
            }
            o[m] = v[n - 1];
            return o;
        }

        /** Whether a lake or stream lies near the sinkhole. */
        boolean fed() {
            int x = (int) Math.floor(px[0]), z = (int) Math.floor(pz[0]);
            for (int r = 40; r <= FED; r += 24) for (int k = 0; k < 16; k++) {
                look(x + (int) (r * Math.cos(k * Math.PI / 8)), z + (int) (r * Math.sin(k * Math.PI / 8)));
                if (wet()) return true;
            }
            return false;
        }

        /**
         * Holds every open block to the guard's limits: -1 if all are fine, else how far along the river the first bad one is. Looks from the
         * sinkhole on and stops at a bad one before {@code least}, which may not be the first.
         */
        double check(CaveRiver r, BitSet chunks, double least) {
            CaveRiver.Profile p = new CaveRiver.Profile();
            double bad = -1;
            for (int at : along(r)) {
                int x = x0 + at % (CELL / 16) * 16, z = z0 + at / (CELL / 16) * 16;
                int[] limit = null, water = null, pieces = r.piecesNear(x, z);
                for (int i = 0; i < 256; i++) {
                    int wx = x + (i & 15), wz = z + (i >> 4);
                    if (!r.profile(wx, wz, p, pieces)) continue;
                    chunks.set(at);
                    if (!p.open) continue;
                    if (limit == null) limit = limits.computeIfAbsent(at, k -> ceilings(x, z, true));
                    boolean ok = p.roof + 3 <= limit[i];
                    if (r.inShaft(wx, wz)) {
                        if (water == null) water = waterLimits.computeIfAbsent(at, k -> ceilings(x, z, false));
                        ok &= r.hi <= water[i];
                    }
                    if (!ok && (bad < 0 || p.s < bad)) bad = p.s;
                }
                if (bad >= 0 && bad < least) break;
            }
            return bad;
        }

        /** The guard's limits in a chunk; its own looked-at columns decide. */
        int[] ceilings(int x, int z, boolean ground) {
            gather(x + 8, z + 8);
            int[] top = new int[256];
            Arrays.fill(top, Integer.MAX_VALUE / 2);
            return WaterGuard.ceilings(cs, (wx, wz) -> {
                look(wx, wz);
                return c;
            }, x, z, top, new boolean[256], ground);
        }

        /** The chunks of the cell a river may touch, those nearer to its sinkhole first. */
        int[] along(CaveRiver r) {
            int n = CELL / 16;
            BitSet have = new BitSet();
            int[] out = new int[n * n];
            int m = 0;
            for (int i = 0; i < r.px.length; i++) {
                int ci = (int) Math.floor((r.px[i] - x0) / 16), cj = (int) Math.floor((r.pz[i] - z0) / 16);
                for (int j = Math.max(0, cj - 3); j <= Math.min(n - 1, cj + 3); j++) for (int h = Math.max(0, ci - 3); h <= Math.min(n - 1, ci + 3); h++) {
                    if (have.get(j * n + h) || Math.abs(r.px[i] - (x0 + h * 16 + 8)) >= 36 || Math.abs(r.pz[i] - (z0 + j * 16 + 8)) >= 36) continue;
                    have.set(j * n + h);
                    out[m++] = j * n + h;
                }
            }
            return Arrays.copyOf(out, m);
        }
    }
}
