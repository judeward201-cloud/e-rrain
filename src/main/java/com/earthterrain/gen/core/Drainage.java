package com.earthterrain.gen.core;

/** Priority-Flood drainage: filled heights, receivers, pop order and flow accumulation. */
public final class Drainage {
    public final float[] filled;
    public final int[] receiver;
    /** Cells in pop order: downstream first. */
    public int[] order;
    public final double[] recvDist; // in cells

    private Drainage(Scratch work) {
        filled = work.floats();
        receiver = work.ints();
        order = work.ints();
        recvDist = work.doubles();
    }

    /** D8-LTD: below this slope (blocks per cell) a cell takes the steepest drop; share of the error passed on. */
    static final double LTD_MIN_SLOPE = 0.05, LTD_DAMP = 0.9;
    private static final double BRACKET = Math.cos(Math.PI / 4) - 1e-9;

    private static final double TRUNK_FALL = 5e-4;

    public static Drainage compute(float[] h, int n) {
        return compute(h, n, null);
    }

    /** As above; plan rivers ({@code trunk}, may be null) flow along their own path and draw in the water beside them. */
    public static Drainage compute(float[] h, int n, Trunk trunk) {
        return compute(h, n, trunk, null, new Scratch(n * n));
    }

    /** As above; {@code idle} cells (may be null) take no part: water that reaches one is gone, as at the grid's edge. */
    static Drainage compute(float[] h, int n, Trunk trunk, boolean[] idle) {
        return compute(h, n, trunk, idle, new Scratch(n * n));
    }

    /** As above with work arrays; the caller may give the result back to them ({@link Scratch#give(Drainage)}). */
    static Drainage compute(float[] h, int n, Trunk trunk, boolean[] idle, Scratch work) {
        int cells = n * n;
        Drainage d = new Drainage(work);
        boolean[] seen = work.flags(), through = throughPockets(h, n, trunk);
        MinHeap heap = work.heap == null ? work.heap = new MinHeap(cells) : work.heap;
        heap.clear();
        for (int j = 0; j < n; j++) {
            for (int i = 0; i < n; i++) {
                int c = j * n + i;
                if (idle != null && idle[c]) {
                    seen[c] = true;
                    d.filled[c] = h[c];
                    d.receiver[c] = -1;
                    boolean shore = false;
                    for (int q = 0; q < 8 && !shore; q++) {
                        int ni = i + Grid.DX8[q], nj = j + Grid.DZ8[q];
                        shore = ni >= 0 && nj >= 0 && ni < n && nj < n && !idle[nj * n + ni];
                    }
                    if (shore) heap.push(h[c], c);
                    continue;
                }
                if (h[c] <= 0 && !through[c] || i == 0 || j == 0 || i == n - 1 || j == n - 1) {
                    seen[c] = true;
                    d.filled[c] = h[c];
                    heap.push(h[c], c);
                }
            }
        }
        int k = 0;
        while (!heap.isEmpty()) {
            int c = heap.pop();
            d.order[k++] = c;
            int i = c % n, j = c / n;
            for (int q = 0; q < 8; q++) {
                int ni = i + Grid.DX8[q], nj = j + Grid.DZ8[q];
                if (ni < 0 || nj < 0 || ni >= n || nj >= n) continue;
                int nc = nj * n + ni;
                if (seen[nc]) continue;
                // A plan river is reached only from its own next cell, so that cell always lies below it on the filled surface.
                if (trunk != null && trunk.next[nc] >= 0 && trunk.next[nc] != c) continue;
                seen[nc] = true;
                // Plan rivers lie at their water level. Their long flat reaches get a tiny fall, or they would fill up into lakes.
                d.filled[nc] = trunk != null && trunk.is(nc) ? (float) Math.max(trunk.level[nc], d.filled[c] + TRUNK_FALL)
                        : (float) Math.max(h[nc], d.filled[c] + 0.01 * Grid.DIST8[q]);
                heap.push(d.filled[nc], nc);
            }
        }
        if (k < cells) { // idle cells are left out
            int[] all = d.order;
            d.order = java.util.Arrays.copyOf(all, k);
            work.give(all);
        }
        // Receivers follow the true slope direction (D8-LTD, G1.5.5.7): each cell picks between the two D8 neighbours
        // that bracket the downhill direction, carrying the sideways error from its main upstream donor so the path
        // keeps the true direction on average. Plain steepest-D8 locked rivers onto long straight east-west or
        // north-south reaches on even slopes. Every receiver is strictly lower (filled), so there are no cycles.
        // Cells are visited upstream first (reverse pop order) so a cell's donors are done before it.
        double[] carry = work.doubles(), inherit = work.doubles(), donorArea = work.doubles(), area = work.doubles();
        java.util.Arrays.fill(area, 1);
        for (int kk = k - 1; kk >= 0; kk--) {
            int c = d.order[kk], i = c % n, j = c / n;
            d.receiver[c] = -1;
            if (h[c] <= 0 && !through[c] || i == 0 || j == 0 || i == n - 1 || j == n - 1 || idle != null && idle[c]) continue;
            if (trunk != null && trunk.next[c] >= 0) {
                int r = trunk.next[c];
                d.receiver[c] = r;
                d.recvDist[c] = r % n != i && r / n != j ? Grid.DIST8[4] : 1;
                area[r] += area[c];
                continue;
            }
            double gx = -(d.filled[c + 1] - d.filled[c - 1]) / 2, gz = -(d.filled[c + n] - d.filled[c - n]) / 2;
            double gl = Math.hypot(gx, gz), ux = gx / gl, uz = gz / gl;
            int pick = -1;
            double bestDrop = 0, bestDev = Double.POSITIVE_INFINITY;
            for (int q = 0; q < 8; q++) {
                int nc = (j + Grid.DZ8[q]) * n + i + Grid.DX8[q];
                double drop = (d.filled[c] - d.filled[nc]) / Grid.DIST8[q];
                if (drop <= 0) continue;
                if (gl < LTD_MIN_SLOPE) {
                    if (drop > bestDrop) { bestDrop = drop; pick = q; }
                    continue;
                }
                double vx = Grid.DX8[q], vz = Grid.DZ8[q];
                if ((ux * vx + uz * vz) / Grid.DIST8[q] < BRACKET) continue; // not bracketing
                double dev = Math.abs(inherit[c] + ux * vz - uz * vx);
                if (dev < bestDev - 1e-12 || (Math.abs(dev - bestDev) <= 1e-12 && drop > bestDrop)) { bestDev = dev; bestDrop = drop; pick = q; }
            }
            if (pick < 0) { // the bracketing neighbours aren't lower: steepest drop
                for (int q = 0; q < 8; q++) {
                    int nc = (j + Grid.DZ8[q]) * n + i + Grid.DX8[q];
                    double drop = (d.filled[c] - d.filled[nc]) / Grid.DIST8[q];
                    if (drop > bestDrop) { bestDrop = drop; pick = q; }
                }
            }
            if (pick < 0) continue;
            int r = (j + Grid.DZ8[pick]) * n + i + Grid.DX8[pick];
            d.receiver[c] = r;
            d.recvDist[c] = Grid.DIST8[pick];
            if (gl >= LTD_MIN_SLOPE) carry[c] = LTD_DAMP * (inherit[c] + ux * Grid.DZ8[pick] - uz * Grid.DX8[pick]);
            area[r] += area[c];
            if (area[c] > donorArea[r]) { donorArea[r] = area[c]; inherit[r] = carry[c]; }
        }
        work.give(carry, inherit, donorArea, area);
        work.give(seen);
        return d;
    }

    /**
     * Rivers never cross (G1.9.15.2.12). Two cells of a square of four can drain over its two diagonals, through each other: the slope
     * direction and the error it carries are each cell's own. The plan drew two rivers crossing up to 87 blocks apart in height. The one with
     * the higher receiver takes the other's instead: beside it and lower, so water still only runs down, and a square's fix never
     * makes a new crossing.
     */
    void uncross(int n) {
        for (int j = 0; j + 1 < n; j++) for (int i = 0; i + 1 < n; i++) {
            int a = j * n + i, b = a + 1, c = a + n, d = c + 1;
            int p = receiver[a] == d ? a : receiver[d] == a ? d : -1, q = receiver[b] == c ? b : receiver[c] == b ? c : -1;
            if (p < 0 || q < 0) continue;
            int rp = receiver[p], rq = receiver[q];
            boolean toP = filled[rp] < filled[rq] || filled[rp] == filled[rq] && rp < rq;
            int moved = toP ? q : p;
            receiver[moved] = toP ? rp : rq;
            recvDist[moved] = 1;
        }
    }

    /** A patch at or under sea level smaller than this many cells (0.25 km²) with land all round is a pocket, not the sea. */
    static final int POCKET = 256;

    /**
     * Plan river cells in a small pocket at or under sea level that the river leaves again over land. They pass their water
     * on: taken for the sea they ended the river there and left the rest of it undrawn (G1.9.15.2.7). A patch that touches
     * the grid's edge is followed on outside it ({@link #seaBeyond}), or the region next to it, which sees all of the patch,
     * could judge it differently and the river would stop at their border.
     */
    static boolean[] throughPockets(float[] h, int n, Trunk trunk) {
        boolean[] through = new boolean[n * n];
        if (trunk == null) return through;
        byte[] kind = null; // 0 not looked at, 1 sea, 2 pocket
        int[] queue = null;
        for (int c : trunk.cells) {
            if (h[c] > 0) continue;
            if (kind == null) {
                kind = new byte[n * n];
                queue = new int[n * n];
            }
            if (kind[c] == 0) {
                int head = 0, tail = 0;
                boolean edge = false;
                queue[tail++] = c;
                kind[c] = 1;
                while (head < tail) {
                    int o = queue[head++], i = o % n, j = o / n;
                    if (i == 0 || j == 0 || i == n - 1 || j == n - 1) { edge = true; continue; }
                    for (int q = 0; q < 8; q++) {
                        int nc = o + Grid.DZ8[q] * n + Grid.DX8[q];
                        if (h[nc] <= 0 && kind[nc] == 0) { kind[nc] = 1; queue[tail++] = nc; }
                    }
                }
                if (tail < POCKET && !(edge && seaBeyond(h, n, queue, tail, trunk.beyond))) for (int k = 0; k < tail; k++) kind[queue[k]] = 2;
            }
            if (kind[c] != 2) continue;
            int o = trunk.next[c];
            while (o >= 0 && h[o] <= 0) o = trunk.next[o];
            through[c] = o >= 0;
        }
        return through;
    }

    /** Whether a small patch that touches the grid's edge grows to {@link #POCKET} cells outside it, by the ground before erosion there. */
    private static boolean seaBeyond(float[] h, int n, int[] patch, int size, Rivers.Ground beyond) {
        if (beyond == null) return true;
        java.util.ArrayDeque<int[]> open = new java.util.ArrayDeque<>();
        java.util.HashSet<Long> seen = new java.util.HashSet<>();
        for (int k = 0; k < size; k++) {
            int i = patch[k] % n, j = patch[k] / n;
            seen.add((long) j << 32 ^ i & 0xFFFFFFFFL);
            open.add(new int[]{i, j});
        }
        int wet = size;
        while (!open.isEmpty()) {
            int[] c = open.poll();
            for (int q = 0; q < 8; q++) {
                int i = c[0] + Grid.DX8[q], j = c[1] + Grid.DZ8[q];
                if (!seen.add((long) j << 32 ^ i & 0xFFFFFFFFL)) continue;
                boolean inside = i >= 0 && j >= 0 && i < n && j < n;
                if ((inside ? h[j * n + i] : beyond.at(i, j)) > 0) continue;
                if (++wet >= POCKET) return true;
                open.add(new int[]{i, j});
            }
        }
        return false;
    }

    /** flow = rain * (cell/32)^2 on land, summed downstream. */
    public float[] flow(float[] h, float[] rain, int cellSize) {
        return flow(h, rain, cellSize, new float[h.length]);
    }

    /** As above, into {@code flow}. */
    float[] flow(float[] h, float[] rain, int cellSize, float[] flow) {
        double area = (cellSize / 32.0) * (cellSize / 32.0);
        for (int c = 0; c < h.length; c++) flow[c] = h[c] > 0 ? (float) (rain[c] * area) : 0;
        for (int k = order.length - 1; k >= 0; k--) {
            int c = order[k], r = receiver[c];
            if (r >= 0) flow[r] += flow[c];
        }
        return flow;
    }

    /**
     * Min-heap of (float key, int value of at least 0); ties broken by value for determinism. No two entries are equal, so they come
     * out in one order however the heap is laid out: four children each, and key and value in one long that compares as they do.
     */
    static final class MinHeap {
        private final long[] at;
        private int size;

        MinHeap(int cap) {
            at = new long[cap];
        }

        boolean isEmpty() {
            return size == 0;
        }

        void clear() {
            size = 0;
        }

        void push(float key, int val) {
            int bits = Float.floatToRawIntBits(key + 0f); // + 0: -0 counts as 0
            bits ^= bits >> 31 & 0x7FFFFFFF; // whole numbers in the order of the floats
            long e = (long) bits << 32 | val;
            int i = size++;
            while (i > 0) {
                int p = i - 1 >> 2;
                if (at[p] <= e) break;
                at[i] = at[p];
                i = p;
            }
            at[i] = e;
        }

        int pop() {
            int out = (int) at[0], i = 0;
            long e = at[--size];
            while (true) {
                int child = 4 * i + 1, end = Math.min(child + 4, size);
                if (child >= size) break;
                int m = child;
                long least = at[child];
                for (int k = child + 1; k < end; k++) if (at[k] < least) { least = at[k]; m = k; }
                if (least >= e) break;
                at[i] = least;
                i = m;
            }
            at[i] = e;
            return out;
        }
    }
}
