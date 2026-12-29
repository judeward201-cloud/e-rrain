package com.earthterrain.volcano.core;

import com.earthterrain.gen.core.Grid;
import it.unimi.dsi.fastutil.floats.FloatArrayList;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.PriorityQueue;

/**
 * A mudflow from a volcano (a lahar): ash that heavy rain or melted ice washes down its valleys. From every place where the ash gathers it takes the lowest way
 * down, as water does, and smaller ones join larger ones. How much of the valley it fills follows from how much of it there is (Iverson and others 1998: a cross
 * section of 0.05 times its volume to the power 2/3). It loses what it leaves behind, on gentle ground more, and ends where nothing is left or in wide water.
 * Worked out as a whole before it is seen, from the ash and the land alone: no dice. Plain Java.
 */
public final class MudFlow {
    /** The land under it, in cells of {@link PyroFlow#CELL} blocks; standing water counts as ground. */
    public interface Land extends PyroFlow.Land {
        /** Whether a cell whose height is known is water. */
        boolean wet(int cellX, int cellZ);
    }

    /** Ash that gathers at a cell: cubic blocks. */
    public record Source(int cellX, int cellZ, double ash) {}

    /** What rain finds on the slopes. {@code steep}: mean slope of the cells with ash that can come down; {@code ash}: cubic blocks on them; {@code washed}: those cells, sorted, as {@link #pack}. */
    public record Ash(List<Source> sources, double ash, double steep, int cells, long[] washed) {}

    /** What it does to a chunk, by cell (z * 4 + x). Times in quarter seconds since it starts; from is -1 where it does not come. */
    public static final class Chunk {
        public final short[] from = new short[16], lasts = new short[16];
        /** Y of the highest block of mud while it runs. */
        public final short[] top = new short[16];
        /** Blocks of mud it leaves, 0: the ground is only stirred up; speed in blocks a second; its way, 0 to 7 eighths of a turn from east to south. */
        public final byte[] leaves = new byte[16], speed = new byte[16], way = new byte[16];
        /** Cells from which rain takes ash, as bits: they are not in the mudflow itself. */
        public int washed;

        Chunk() {
            Arrays.fill(from, (short) -1);
        }

        /** Whether mud comes into this chunk, and does not only leave it. */
        public boolean mud() {
            for (short f : from) if (f >= 0) return true;
            return false;
        }

        /** Y of the highest mud at a time, for ground whose highest block is at {@code ground}: first deep, then falling to what it leaves. */
        public int height(int cell, int ground, long time) {
            int rest = Math.min(top[cell], ground + leaves[cell]);
            if (from[cell] < 0 || time < from[cell]) return ground;
            double gone = (time - from[cell]) / (double) lasts[cell];
            if (gone >= 1) return rest;
            return Math.max(rest, (int) Math.round(top[cell] - (top[cell] - rest) * Grid.clamp((gone - 0.35) / 0.65, 0, 1)));
        }

        public boolean over(long time) {
            for (int n = 0; n < 16; n++) if (from[n] >= 0 && time < from[n] + lasts[n]) return false;
            return true;
        }
    }

    /** A straight piece of its way every {@link #PIECE} cells, for sounds and warnings: block, when (quarter seconds), depth. */
    public record Place(int x, int y, int z, int from, float deep) {}

    public static final int PER_SECOND = 4;
    /** Slope from which rain washes ash off. */
    public static final double STEEP = 0.25;
    /** Share of the ash above that one mudflow takes. */
    public static final double SHARE = 0.25;
    /** Blocks of mud for each block of ash that comes down: what is lost and what it picks up on the way. */
    private static final double GROWS = 1;
    /** Places it starts from at most, and share of all ash under which one is left out. */
    private static final int SOURCES = 40;
    private static final double SMALLEST = 0.005;
    /** Cells looked at for the way of one at most, and cells of a way (6 km). */
    private static final int LOOKED = 60_000, LONGEST = 1500;
    /** Cubic blocks under which it stands still. */
    static final double ENDS = 100;
    static final double SHALLOWEST = 1, DEEPEST = 5;
    /** Blocks it stands over the ground at most, in round numbers. */
    public static final int MOST = 5;
    /** Cells to each side it spreads at most; cells between two {@link Place}s. */
    private static final int WIDEST = 10, PIECE = 6;

    private static final int[] DX = {1, 1, 0, -1, -1, -1, 0, 1}, DZ = {0, 1, 1, 1, 0, -1, -1, -1};

    private final Long2ObjectOpenHashMap<Chunk> chunks = new Long2ObjectOpenHashMap<>();
    private final List<Place> places = new ArrayList<>();
    private final Land land;
    private double volume, longest;
    private int last;

    private MudFlow(Land land) {
        this.land = land;
    }

    static long pack(int i, int j) {
        return (long) i << 32 | j & 0xFFFFFFFFL;
    }

    /** By chunk position as the game packs it. */
    public Long2ObjectOpenHashMap<Chunk> chunks() {
        return chunks;
    }

    public List<Place> places() {
        return places;
    }

    /** Cubic blocks of mud that set out. */
    public double volume() {
        return volume;
    }

    /** Blocks along its longest way. */
    public double length() {
        return longest;
    }

    /** Quarter seconds after which all of it is still. */
    public int over() {
        return last;
    }

    // ---- the ash ----

    /** What lies on the slopes a pyroclastic flow came over, and where it would gather. */
    public static Ash ash(PyroFlow flow) {
        long[] keys = flow.chunks().keySet().toLongArray();
        Arrays.sort(keys);
        Long2IntOpenHashMap at = new Long2IntOpenHashMap();
        at.defaultReturnValue(-1);
        IntArrayList ground = new IntArrayList();
        FloatArrayList layers = new FloatArrayList();
        List<long[]> cells = new ArrayList<>();
        for (long k : keys) {
            PyroFlow.Chunk c = flow.chunks().get(k);
            for (int n = 0; n < 16; n++) {
                if (c.from[n] < 0) continue;
                long p = pack(((int) k << 2) + n % 4, ((int) (k >> 32) << 2) + n / 4);
                at.put(p, cells.size());
                cells.add(new long[]{p});
                ground.add(c.ground[n]);
                layers.add(c.ash(n));
            }
        }
        int size = cells.size();
        double[] much = new double[size];
        double total = 0, slopes = 0;
        IntArrayList washed = new IntArrayList();
        for (int c = 0; c < size; c++) {
            int i = (int) (cells.get(c)[0] >> 32), j = (int) cells.get(c)[0], h = ground.getInt(c);
            // Over two cells to each side: a single step of a block is no slope.
            double s = Math.hypot(across(at, ground, i, j, h, 2, 0), across(at, ground, i, j, h, 0, 2));
            if (s < STEEP) continue;
            much[c] = layers.getFloat(c) * PyroFlow.CELL * PyroFlow.CELL / 8.0;
            total += much[c];
            slopes += s;
            washed.add(c);
        }
        // From the highest down each cell hands on to the lowest beside it; what has none is where it gathers.
        List<Integer> order = new ArrayList<>(size);
        for (int c = 0; c < size; c++) order.add(c);
        order.sort((a, b) -> ground.getInt(a) != ground.getInt(b) ? ground.getInt(b) - ground.getInt(a) : a - b);
        List<Source> sources = new ArrayList<>();
        for (int c : order) {
            if (much[c] <= 0) continue;
            int i = (int) (cells.get(c)[0] >> 32), j = (int) cells.get(c)[0], best = -1;
            for (int d = 0; d < 8; d++) {
                int o = at.get(pack(i + DX[d], j + DZ[d]));
                if (o >= 0 && ground.getInt(o) < ground.getInt(best < 0 ? c : best)) best = o;
            }
            if (best >= 0) much[best] += much[c];
            else sources.add(new Source(i, j, much[c]));
        }
        sources.sort((a, b) -> a.ash != b.ash ? Double.compare(b.ash, a.ash) : a.cellX != b.cellX ? a.cellX - b.cellX : a.cellZ - b.cellZ);
        double least = total * SMALLEST;
        sources.removeIf(s -> s.ash < least);
        if (sources.size() > SOURCES) sources.subList(SOURCES, sources.size()).clear();
        long[] from = new long[washed.size()];
        for (int k = 0; k < from.length; k++) from[k] = cells.get(washed.getInt(k))[0];
        return new Ash(List.copyOf(sources), total, washed.isEmpty() ? 0 : slopes / washed.size(), washed.size(), from);
    }

    private static double across(Long2IntOpenHashMap at, IntArrayList ground, int i, int j, int here, int di, int dj) {
        int a = at.get(pack(i - di, j - dj)), b = at.get(pack(i + di, j + dj));
        int cells = (a < 0 ? 0 : 2) + (b < 0 ? 0 : 2);
        return cells == 0 ? 0 : ((b < 0 ? here : ground.getInt(b)) - (a < 0 ? here : ground.getInt(a))) / (double) (cells * PyroFlow.CELL);
    }

    /**
     * Water (mm in six hours, rain and melted snow) that sets it off: 10 on slopes of 0.35, less where it is steeper. After Pinatubo, where about 10 mm did.
     *
     * @param factor from the setting how often
     */
    public static double needs(Ash ash, double factor) {
        return 10 * factor * Grid.clamp(0.35 / Math.max(0.01, ash.steep), 0.7, 1.4);
    }

    /** Cubic blocks of mud: of the ash left after {@code before} mudflows a quarter, more of it the more water there is. */
    public static double volume(Ash ash, int before, double water, double needs) {
        return ash.ash * Math.pow(1 - SHARE, before) * SHARE * GROWS * Grid.clamp(water / needs, 0.5, 2);
    }

    // ---- its way ----

    /** One way down: cells from the top, their level (never rising), and where it joins another. */
    private static final class Way {
        final IntArrayList x = new IntArrayList(), z = new IntArrayList();
        final FloatArrayList level = new FloatArrayList();
        Way into;
        int at;
        double[] gets;
        double starts;
        int[] early;
    }

    /** The mudflow, or null while land on its way is not known yet; what is needed has then been asked for. */
    public static MudFlow of(Ash ash, double volume, Land land) {
        MudFlow f = new MudFlow(land);
        f.volume = volume;
        List<Way> ways = new ArrayList<>();
        Long2IntOpenHashMap taken = new Long2IntOpenHashMap(); // cell -> way and place in it
        taken.defaultReturnValue(-1);
        double all = 0;
        for (Source s : ash.sources) all += s.ash;
        for (Source s : ash.sources) {
            Way w = f.way(s, ways, taken);
            if (w == null) return null;
            w.starts = volume * s.ash / all;
            w.gets = new double[w.x.size()];
            w.early = new int[w.x.size()];
            int n = ways.size();
            ways.add(w);
            for (int k = 0; k < w.x.size(); k++) taken.putIfAbsent(pack(w.x.getInt(k), w.z.getInt(k)), n * 2048 + k);
        }
        // A way only ever joins one found before it: from the last to the first every one knows what comes into it.
        for (int n = ways.size() - 1; n >= 0; n--) if (!f.run(ways.get(n))) return null;
        for (long c : ash.washed) {
            int i = (int) (c >> 32), j = (int) c;
            f.chunk(i, j).washed |= 1 << (j & 3) * 4 + (i & 3);
        }
        return f;
    }

    /** The lowest way down from a place, as water would find it: over the lowest rim out of every hollow. Null if land is not known. */
    private Way way(Source s, List<Way> ways, Long2IntOpenHashMap taken) {
        record Node(int x, int z, float height, int n, int from) {}
        List<Node> seen = new ArrayList<>();
        it.unimi.dsi.fastutil.longs.LongOpenHashSet done = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        PriorityQueue<Node> next = new PriorityQueue<>((a, b) -> a.height != b.height ? Float.compare(a.height, b.height) : a.n - b.n);
        float h = land.height(s.cellX, s.cellZ);
        if (Float.isNaN(h)) return null;
        Node end = new Node(s.cellX, s.cellZ, h, 0, -1), lowest = end;
        next.add(end);
        seen.add(end);
        done.add(pack(s.cellX, s.cellZ));
        boolean unknown = false;
        int looked = 0;
        while (!next.isEmpty()) {
            Node a = next.poll();
            looked++;
            if (a.height < lowest.height) lowest = a;
            end = a;
            if (taken.get(pack(a.x, a.z)) >= 0) break;
            if (looked > LOOKED) {
                end = lowest;
                break;
            }
            // Straight before slanting: ways of the same height are the shortest then.
            boolean wide = land.wet(a.x, a.z);
            for (int d = 0; d < 16; d++) {
                int far = d < 8 ? 1 : 3, k = d < 8 ? d * 2 % 8 + d / 4 : d - 8, x = a.x + DX[k] * far, z = a.z + DZ[k] * far;
                if (far == 3 && !wide) break;
                float g = land.height(x, z);
                if (Float.isNaN(g)) {
                    unknown = true;
                    continue;
                }
                if (far == 3) {
                    wide = land.wet(x, z);
                    continue;
                }
                if (!done.add(pack(x, z))) continue;
                Node b = new Node(x, z, g, seen.size(), a.n); // always on from the lowest there is: a hollow fills until it runs over
                seen.add(b);
                next.add(b);
            }
            if (unknown) return null;
            if (wide) break; // water all round: a lake, a wide river or the sea takes it in
        }
        IntArrayList back = new IntArrayList();
        for (int n = end.n; n >= 0; n = seen.get(n).from) back.add(n);
        Way w = new Way();
        // The level only falls along it: what lies in a hollow is as high as the rim it runs out over.
        for (int k = back.size() - 1; k >= 0 && w.x.size() < LONGEST; k--) {
            Node n = seen.get(back.getInt(k));
            w.x.add(n.x);
            w.z.add(n.z);
            w.level.add(land.height(n.x, n.z));
        }
        float up = Float.NEGATIVE_INFINITY;
        for (int k = w.level.size() - 1; k >= 0; k--) w.level.set(k, up = Math.max(up, w.level.getFloat(k)));
        int join = taken.get(pack(end.x, end.z));
        if (join >= 0 && w.x.size() == back.size()) {
            w.into = ways.get(join / 2048);
            w.at = join % 2048;
        }
        return w;
    }

    /** Lets it run down one way; false if land beside it is not known. */
    private boolean run(Way w) {
        int size = w.x.size();
        double v = w.starts, time = 0, far = 0;
        boolean unknown = false, began = false;
        for (int k = 0; k < size; k++) {
            if (w.gets[k] > 0) {
                v += w.gets[k];
                // What comes from the side may be there first.
                if (v - w.gets[k] < ENDS) time = w.early[k];
            }
            if (v < ENDS) continue; // more may join it further down
            began = true;
            int x = w.x.getInt(k), z = w.z.getInt(k), a = Math.max(0, k - 5), b = Math.min(size - 1, k + 5);
            float level = w.level.getFloat(k);
            double run = 0;
            for (int n = a; n < b; n++) run += step(w, n);
            double slope = run == 0 ? 0 : (w.level.getFloat(a) - w.level.getFloat(b)) / run;
            int dx = w.x.getInt(b) - w.x.getInt(a), dz = w.z.getInt(b) - w.z.getInt(a);
            double len = Math.max(1, Math.hypot(dx, dz)), section = 0.05 * Math.pow(v, 2.0 / 3);
            // As deep as it has to be for this much of it to pass.
            double deep = SHALLOWEST;
            int side = 0;
            for (; deep <= DEEPEST; deep += 0.5) {
                double open = 0;
                side = 0;
                for (int to = -1; to <= 1; to += 2) for (int r = to < 0 ? 1 : 0; r <= WIDEST; r++) {
                    float g = land.height(x + (int) Math.round(-dz / len * r * to), z + (int) Math.round(dx / len * r * to));
                    if (Float.isNaN(g)) unknown = true;
                    if (Float.isNaN(g) || g >= level + deep) break;
                    open += (level + deep - Math.max(g, level)) * PyroFlow.CELL;
                    if (open > section) break;
                    side = Math.max(side, r);
                }
                if (open >= section) break;
            }
            deep = Math.min(deep, DEEPEST);
            if (unknown) return false;
            double speed = Grid.clamp(14 * Math.sqrt(deep * Math.max(0.01, slope)), 3, 11);
            int lasts = (int) (PER_SECOND * Grid.clamp(v / (section * speed), 15, 60));
            int leaves = slope > 0.12 ? 0 : slope > 0.02 || deep < 2 ? 1 : 2;
            v -= spread(x, z, level, deep, side, leaves, (int) Math.round(time * PER_SECOND), lasts, speed, (int) Math.round(Math.atan2(dz, dx) / (Math.PI / 4)) & 7);
            if (Double.isNaN(v)) return false;
            if (k % PIECE == 0) places.add(new Place(x * PyroFlow.CELL + 2, (int) level + 1, z * PyroFlow.CELL + 2, (int) (time * PER_SECOND), (float) deep));
            if (k < size - 1) {
                time += step(w, k) / speed;
                far += step(w, k);
            }
        }
        longest = Math.max(longest, far);
        if (w.into != null && began && v >= ENDS) {
            boolean first = w.into.gets[w.at] == 0;
            w.into.gets[w.at] += v;
            w.into.early[w.at] = (int) (first ? time : Math.min(time, w.into.early[w.at]));
        }
        return true;
    }

    private static double step(Way w, int k) {
        return PyroFlow.CELL * Math.hypot(w.x.getInt(k + 1) - w.x.getInt(k), w.z.getInt(k + 1) - w.z.getInt(k));
    }

    private Chunk chunk(int i, int j) {
        return chunks.computeIfAbsent(PyroFlow.key(i >> 2, j >> 2), n -> new Chunk());
    }

    /** Mud over the cells round a place of its way that lie lower than it stands, and that it can reach. What it leaves in new ones, in cubic blocks. */
    private double spread(int x, int z, float level, double deep, int side, int leaves, int time, int lasts, double speed, int way) {
        int wide = 2 * side + 1;
        boolean[] seen = new boolean[wide * wide];
        IntArrayList next = new IntArrayList();
        next.add(side * wide + side);
        seen[side * wide + side] = true;
        double lost = 0;
        for (int n = 0; n < next.size(); n++) {
            int p = next.getInt(n), i = p % wide - side, j = p / wide - side;
            float g = land.height(x + i, z + j);
            if (Float.isNaN(g)) return Double.NaN;
            int top = (int) Math.floor(level + deep + 0.01);
            if (g + 1 > top) continue;
            Chunk c = chunk(x + i, z + j);
            int cell = (z + j & 3) * 4 + (x + i & 3);
            // The edge is thinner than the middle.
            int stays = Math.max(0, Math.min(leaves, Math.min(top - (int) g, 2 * Math.hypot(i, j) > side + 1 ? 1 : 2)));
            if (c.from[cell] < 0) {
                c.from[cell] = (short) time;
                c.lasts[cell] = (short) lasts;
                c.top[cell] = (short) top;
                c.leaves[cell] = (byte) stays;
                lost += PyroFlow.CELL * PyroFlow.CELL * (stays == 0 ? 0.1 : stays);
            } else {
                int end = Math.max(c.from[cell] + c.lasts[cell], time + lasts);
                c.from[cell] = (short) Math.min(c.from[cell], time);
                c.lasts[cell] = (short) Math.min(Short.MAX_VALUE - c.from[cell], end - c.from[cell]);
                // The higher place upstream floods no slope beside a lower one: the lower level counts where both reach.
                c.top[cell] = (short) (i == 0 && j == 0 ? top : Math.min(c.top[cell], Math.max(top, (int) g + 1)));
            }
            c.speed[cell] = (byte) Math.max(c.speed[cell], Math.round(speed));
            c.way[cell] = (byte) way;
            last = Math.max(last, c.from[cell] + c.lasts[cell]);
            for (int d = 0; d < 8; d += 2) {
                int a = i + DX[d], b = j + DZ[d], q = (b + side) * wide + a + side;
                if (Math.abs(a) > side || Math.abs(b) > side || a * a + b * b > side * side + 1 || seen[q]) continue;
                seen[q] = true;
                next.add(q);
            }
        }
        return lost;
    }
}
