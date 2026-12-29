package com.earthterrain.slide.core;

import com.earthterrain.gen.core.RegionMaps;
import com.earthterrain.gen.core.RegionSource;
import com.earthterrain.quake.core.Quake;
import com.earthterrain.quake.core.Shaking;
import com.earthterrain.quake.core.Site;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

/**
 * What sets slides off (G4.3.2): asks the slopes of an area whether they hold with the water now in the ground, or with a quake on top, and puts
 * the cells that fail together into slides. Works over region borders. A cell slides once: what has gone is remembered in {@link #gone},
 * which the game has to save. Not thread-safe.
 */
public final class Slides {
    /** Most cells in one slide (32 x 32 blocks each): a larger failing slope comes down in several. */
    public static final int MOST = 40;

    /** mm of water in the ground at a place ({@link SoilWater}), or NaN for what is usual there. */
    @FunctionalInterface
    public interface Water {
        double mm(double x, double z);

        Water USUAL = (x, z) -> Double.NaN;
    }

    public enum Trigger { WATER, QUAKE }

    /** A cell of a slide by its cell coordinates (block / cell size, rounded down). */
    public record Cell(int i, int j, Slope slope) {}

    /** Cells that come down together. {@code wet}: how full of water the ground is, 0..1: dry rubble stops soon, wet mud runs far. */
    public record Slide(List<Cell> cells, int cellSize, Trigger trigger, double wet) {
        /** Blocks of ground on the move, before the edges are rounded off. */
        public double volume() {
            double v = 0;
            for (Cell c : cells) v += c.slope.thick();
            return v * cellSize * cellSize;
        }

        /** Middle of it, blocks. */
        public double x() {
            return cells.stream().mapToDouble(c -> (c.i + 0.5) * cellSize).average().orElseThrow();
        }

        public double z() {
            return cells.stream().mapToDouble(c -> (c.j + 0.5) * cellSize).average().orElseThrow();
        }
    }

    private final RegionSource source;
    private final int size, inner;
    /** The maps of the regions asked for last. */
    private final Map<Long, Instability> maps = new LinkedHashMap<>(8, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, Instability> e) {
            return size() > 9;
        }
    };
    private final Set<Long> gone = new HashSet<>();

    public Slides(RegionSource source) {
        this.source = source;
        size = source.settings().cellSize();
        inner = source.settings().cellsPerRegion();
    }

    /** Every cell comes from the region it lies in, so all callers get the same answer. */
    private Instability map(int i, int j) {
        int rx = Math.floorDiv(i, inner), rz = Math.floorDiv(j, inner);
        long key = key(rx, rz);
        Instability m = maps.get(key);
        if (m == null) maps.put(key, m = new Instability(source.region(rx, rz), source.noise()));
        return m;
    }

    /** What could slide in a cell; nothing where it already has. */
    public Slope slope(int i, int j) {
        if (gone.contains(key(i, j))) return Slope.NOTHING;
        Instability m = map(i, j);
        return m.at(m.maps.index(i, j));
    }

    /** What the ground of a cell adds to a quake's strength. */
    private double site(int i, int j) {
        RegionMaps m = map(i, j).maps;
        return Site.of(m, m.index(i, j)).adds();
    }

    /** Slides in an area of blocks that the water in the ground sets off by itself. */
    public List<Slide> byWater(int x0, int z0, int x1, int z1, Water water) {
        return find(x0, z0, x1, z1, water, null);
    }

    /** Slides in an area of blocks that a quake sets off, with the water in the ground at that time. */
    public List<Slide> byQuake(int x0, int z0, int x1, int z1, Water water, Quake quake) {
        return find(x0, z0, x1, z1, water, quake);
    }

    private record Failing(int i, int j, Slope slope, double safety, double wet) {}

    private List<Slide> find(int x0, int z0, int x1, int z1, Water water, Quake quake) {
        Map<Long, Failing> left = new LinkedHashMap<>();
        for (int j = Math.floorDiv(z0, size); j <= Math.floorDiv(z1, size); j++) for (int i = Math.floorDiv(x0, size); i <= Math.floorDiv(x1, size); i++) {
            Slope s = slope(i, j);
            if (s.kind() == Slope.Kind.NONE) continue;
            double x = (i + 0.5) * size, z = (j + 0.5) * size, mm = water.mm(x, z);
            if (Double.isNaN(mm)) mm = s.usual();
            double push = quake == null ? 0 : Shaking.push(Shaking.at(quake, x, z, site(i, j)));
            if (s.fails(mm, push)) left.put(key(i, j), new Failing(i, j, s, s.safety(s.wetWith(mm), push / Slope.SHAKES_LOOSE), s.wetWith(mm)));
        }
        // The weakest cell goes first and takes the failing ones beside it along, weakest first.
        Comparator<Failing> weakest = Comparator.comparingDouble(Failing::safety).thenComparingInt(Failing::j).thenComparingInt(Failing::i);
        List<Failing> order = new ArrayList<>(left.values());
        order.sort(weakest);
        List<Slide> out = new ArrayList<>();
        for (Failing first : order) {
            if (left.remove(key(first.i, first.j)) == null) continue;
            PriorityQueue<Failing> next = new PriorityQueue<>(weakest);
            next.add(first);
            List<Cell> cells = new ArrayList<>();
            double wet = 0;
            while (!next.isEmpty() && cells.size() < MOST) {
                Failing f = next.poll();
                cells.add(new Cell(f.i, f.j, f.slope));
                wet += f.wet;
                for (int k = 0; k < 4; k++) {
                    int di = k == 0 ? 1 : k == 1 ? -1 : 0, dj = k == 2 ? 1 : k == 3 ? -1 : 0;
                    Failing g = left.get(key(f.i + di, f.j + dj));
                    // Only ground of one kind that goes the same way breaks off in one piece.
                    if (g == null || g.slope.kind() != f.slope.kind() || g.slope.downX() * f.slope.downX() + g.slope.downZ() * f.slope.downZ() < 0.3) continue;
                    left.remove(key(g.i, g.j));
                    next.add(g);
                }
            }
            for (Failing f : next) left.put(key(f.i, f.j), f); // too many for one slide: they get their own
            out.add(new Slide(List.copyOf(cells), size, quake == null ? Trigger.WATER : Trigger.QUAKE, wet / cells.size()));
        }
        return out;
    }

    /** Notes that a slide has come down: its ground is gone and cannot slide again. */
    public void slid(Slide s) {
        for (Cell c : s.cells) gone.add(key(c.i, c.j));
    }

    /** Cells that have slid, to be saved, in a fixed order; {@link #restore} puts them in place of what is remembered. */
    public long[] gone() {
        return gone.stream().mapToLong(Long::longValue).sorted().toArray();
    }

    public void restore(Collection<Long> cells) {
        gone.clear();
        gone.addAll(cells);
    }

    private static long key(int i, int j) {
        return (long) i << 32 ^ j & 0xFFFFFFFFL;
    }
}
