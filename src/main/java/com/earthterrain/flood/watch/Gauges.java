package com.earthterrain.flood.watch;

import com.earthterrain.gen.core.Grid;
import com.earthterrain.gen.core.RegionMaps;
import com.earthterrain.gen.core.RiverNetwork;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Chooses the river cells to watch in a square, and works out what drains to each. A gauge stands where a river comes into the square, and on every
 * stream that begins inside it, before it meets another one. No gauge lies upstream of another, so no water counts twice: below a meeting the
 * simulation adds the rivers up by itself.
 *
 * <p>Every cell is asked of the region that owns it, so catchments go on over region borders. Uses only finished maps.
 */
public final class Gauges {
    /** Streams with less flow are left to the next one they join; at most this many gauges, the largest rivers first. */
    static final double LEAST_FLOW = 4;
    static final int MOST = 40;
    /** Points that stand for a catchment, and the cells it is followed to (256 km²). */
    static final int SAMPLES = 32, MOST_CELLS = 250_000;

    /** Size of the drawn channel at a river cell. */
    public interface Channels {
        /** Width and depth in blocks. */
        double[] at(RegionMaps m, int c);

        /** From the flow and slope alone, by the rules the rivers are drawn with. */
        Channels BY_FLOW = (m, c) -> new double[] {2 * RiverNetwork.halfWidth(m, c), RiverNetwork.channelDepth(m.flow[c])};
    }

    private final RiverNetwork.Regions regions;
    private final Channels channels;
    private final int inner, cs;
    private final Map<Long, RegionMaps> seen = new HashMap<>();
    private RegionMaps m;
    private int c;

    /** @param regions finished maps, or null for a region that isn't made yet: what lies there is left out */
    public Gauges(RiverNetwork.Regions regions, int inner, int cellSize, Channels channels) {
        this.regions = regions;
        this.channels = channels;
        this.inner = inner;
        cs = cellSize;
    }

    /** Turns {@link #m} and {@link #c} to a global cell; false where there is no map. */
    private boolean go(int gi, int gj) {
        int rx = Math.floorDiv(gi, inner), rz = Math.floorDiv(gj, inner);
        if (m == null || m.rx != rx || m.rz != rz) {
            m = seen.computeIfAbsent(Gauge.key(rx, rz), k -> regions.at(rx, rz));
            if (m == null) return false;
        }
        c = m.index(gi, gj);
        return true;
    }

    /** Whether a river runs in the cell, or (2) it is a lake a river may run through; 0 for all else. */
    private int stem(int gi, int gj) {
        if (!go(gi, gj) || m.height[c] <= 0) return 0;
        return m.isLake(c) ? 2 : m.river[c] != 0 ? 1 : 0;
    }

    /** The cell this one drains to, or null. */
    private int[] down(int gi, int gj) {
        if (!go(gi, gj) || m.receiver[c] < 0) return null;
        return new int[] {m.globalI(m.receiver[c]), m.globalJ(m.receiver[c])};
    }

    private boolean drainsTo(int gi, int gj, int ti, int tj) {
        int[] d = down(gi, gj);
        return d != null && d[0] == ti && d[1] == tj;
    }

    /** The gauges for the square within {@code radius} blocks of (x, z). */
    public List<Gauge> find(int x, int z, int radius) {
        int i0 = Math.floorDiv(x - radius, cs), j0 = Math.floorDiv(z - radius, cs), n = Math.floorDiv(x + radius, cs) - i0 + 1;
        int[] kind = new int[n * n], down = new int[n * n], in = new int[n * n], left = new int[n * n];
        boolean[] enters = new boolean[n * n], lives = new boolean[n * n], watched = new boolean[n * n];
        double[] flow = new double[n * n];
        Arrays.fill(down, -1);
        for (int k = 0; k < n * n; k++) {
            int i = k % n, j = k / n;
            if ((kind[k] = stem(i0 + i, j0 + j)) == 0) continue;
            flow[k] = m.flow[c];
            int[] d = down(i0 + i, j0 + j);
            if (d != null && d[0] >= i0 && d[1] >= j0 && d[0] < i0 + n && d[1] < j0 + n) down[k] = (d[1] - j0) * n + d[0] - i0;
            if (i > 0 && j > 0 && i < n - 1 && j < n - 1) continue;
            for (int q = 0; q < 8; q++) {
                int ni = i + Grid.DX8[q], nj = j + Grid.DZ8[q];
                if (ni >= 0 && nj >= 0 && ni < n && nj < n) continue;
                if (stem(i0 + ni, j0 + nj) != 0 && m.flow[c] >= LEAST_FLOW && drainsTo(i0 + ni, j0 + nj, i0 + i, j0 + j)) enters[k] = true;
            }
        }
        for (int k = 0; k < n * n; k++) if (kind[k] != 0 && down[k] >= 0) left[down[k]]++;

        // Downstream from the springs. A lake cell counts only once a river has run into it.
        int[] order = new int[n * n];
        int size = 0;
        for (int k = 0; k < n * n; k++) if (kind[k] != 0 && left[k] == 0) order[size++] = k;
        for (int at = 0; at < size; at++) {
            int k = order[at], d = down[k];
            lives[k] |= kind[k] == 1 || enters[k];
            if (d < 0 || kind[d] == 0) continue;
            if (lives[k]) { lives[d] = true; in[d]++; }
            if (--left[d] == 0) order[size++] = d;
        }
        List<Integer> found = new ArrayList<>();
        for (int at = 0; at < size; at++) {
            int k = order[at], d = down[k];
            if (!lives[k]) continue;
            if (!watched[k] && flow[k] >= LEAST_FLOW
                    && (enters[k] || kind[k] == 1 && (d < 0 || kind[d] != 1 || in[d] > 1))) {
                watched[k] = true;
                found.add(k);
            }
            if (d >= 0) watched[d] |= watched[k];
        }
        found.sort(Comparator.comparingDouble((Integer k) -> -flow[k]).thenComparingInt(k -> k));

        Set<Long> cells = new HashSet<>();
        for (int k : found) cells.add(Gauge.key(i0 + k % n, j0 + k / n));
        List<Gauge> out = new ArrayList<>();
        for (int k : found) {
            if (out.size() == MOST) break;
            int[] pour = {i0 + k % n, j0 + k / n};
            if (!enters[k]) pour = halfway(pour, i0, j0, n);
            Gauge g = gauge(i0 + k % n, j0 + k / n, pour, cells);
            if (g != null) out.add(g);
        }
        return out;
    }

    /** The way of a gauge's river, at most {@code most} cells. */
    public Place place(Gauge g, int most) {
        Set<Long> way = new java.util.LinkedHashSet<>(); // regions may disagree at their borders: ends where it would go in a circle
        int[] at = {Math.floorDiv(g.pourX(), cs), Math.floorDiv(g.pourZ(), cs)};
        while (at != null && way.size() < most && way.add(Gauge.key(at[0], at[1]))) at = down(at[0], at[1]);
        return new Place(g, way.stream().mapToLong(Long::longValue).toArray());
    }

    /** Up the main stream to where it has half the water, inside the square. */
    private int[] halfway(int[] from, int i0, int j0, int n) {
        go(from[0], from[1]);
        double half = m.flow[c] / 2;
        int[] at = from;
        for (int steps = 0; steps < 4096; steps++) {
            int[] best = null;
            double most = half;
            for (int q = 0; q < 8; q++) {
                int i = at[0] + Grid.DX8[q], j = at[1] + Grid.DZ8[q];
                if (i < i0 || j < j0 || i >= i0 + n || j >= j0 + n || stem(i, j) != 1 || m.flow[c] < most || !drainsTo(i, j, at[0], at[1])) continue;
                most = m.flow[c];
                best = new int[] {i, j};
            }
            if (best == null) return at;
            at = best;
        }
        return at;
    }

    /** Follows the water up from a cell. Null when another gauge lies upstream: the river left the square and came back. */
    private Gauge gauge(int gi, int gj, int[] pour, Set<Long> others) {
        record Cell(int i, int j, float way) {}
        ArrayDeque<Cell> open = new ArrayDeque<>();
        List<Cell> all = new ArrayList<>();
        Set<Long> been = new HashSet<>(); // regions may disagree at their borders: never twice through one cell
        open.add(new Cell(gi, gj, 0));
        been.add(Gauge.key(gi, gj));
        double longest = 0, ways = 0;
        while (!open.isEmpty() && all.size() < MOST_CELLS) {
            Cell a = open.poll();
            all.add(a);
            longest = Math.max(longest, a.way);
            ways += a.way;
            for (int q = 0; q < 8; q++) {
                int i = a.i + Grid.DX8[q], j = a.j + Grid.DZ8[q];
                if (!drainsTo(i, j, a.i, a.j) || m.height[c] <= 0 || !been.add(Gauge.key(i, j))) continue;
                if (others.contains(Gauge.key(i, j))) return null;
                open.add(new Cell(i, j, (float) (a.way + cs * Grid.DIST8[q])));
            }
        }
        // Along a curve that fills the plane, every so many cells: spread evenly however the catchment is shaped.
        all.sort(Comparator.comparingLong(a -> weave(a.i - gi + (1 << 20), a.j - gj + (1 << 20))));
        int count = Math.min(SAMPLES, all.size());
        int[] sx = new int[count], sz = new int[count];
        double rain = 0, height = 0;
        for (int s = 0; s < count; s++) {
            Cell a = all.get((int) ((s + 0.5) * all.size() / count));
            sx[s] = a.i * cs + cs / 2;
            sz[s] = a.j * cs + cs / 2;
            go(a.i, a.j);
            rain += m.rain[c] / count;
            height += m.height[c] / count;
        }
        go(gi, gj);
        double slope = Math.max(0, height - m.height[c]) / Math.max(cs, ways / all.size());
        double[] size = channels.at(m, c);
        double bed = m.receiver[c] < 0 ? 0 : Math.max(0, m.height[c] - m.height[m.receiver[c]]) / cs;
        return new Gauge(gi, gj, gi * cs + cs / 2, gj * cs + cs / 2, pour[0] * cs + cs / 2, pour[1] * cs + cs / 2, all.size(), m.flow[c], rain,
                Gauge.hours(longest, slope), Gauge.carries(size[0], size[1], bed), sx, sz);
    }

    private static long weave(long a, long b) {
        long w = 0;
        for (int s = 0; s < 21; s++) w |= (a >> s & 1) << 2 * s | (b >> s & 1) << 2 * s + 1;
        return w;
    }
}
