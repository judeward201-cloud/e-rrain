package com.earthterrain.gen.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Where a big flood can come and roughly how high it stands (G1.7.1.2): from a river, from the water a narrow place in the valley
 * holds back (a choke point), and from a storm surge at the coast. Worked out from finished region maps when asked for; changes
 * nothing in the world and is not saved.
 *
 * <p>Regions agree exactly: every cell's ground, water and flow come from the one region that owns the cell, and nothing further away
 * than {@link #HALO} can change a cell's answer. So the answer for a cell is the same whichever window it is asked in.
 */
public final class FloodZones {
    /** Kinds of flood; {@link #from} holds them added up. */
    public static final byte NONE = 0, RIVER = 1, BACKWATER = 2, SURGE = 4;

    /** Blocks round a window that are looked at too. At least each of the sums of reaches below. */
    static final int HALO = 6400;

    /** Highest rise of a river in a big flood, and what it loses per block on its way over the land: it ends within 3200 blocks. */
    static final double MAX_RISE = 8, RIVER_LOSS = 0.1 / 32;

    /** Ground less than this over the river counts as valley floor. */
    static final double FLOOR = 6;
    /** Blocks: how far a valley is measured to each side; how far along the river its direction, the basin above and rival narrows are looked for. */
    static final int SIDE = 1024, ALONG = 128, BASIN_FROM = 128, BASIN_TO = 640, RIVALS = 384;
    /** Least width of the basin above, largest share of it the narrows may have, steepest fall of the river through the basin. */
    static final double BASIN_WIDTH = 256, NARROWS = 0.5, BASIN_FALL = 0.012;
    /** Smallest river that is looked at for choke points. */
    static final double CHOKE_FLOW = 8;
    /** Most a choke point multiplies the river's rise by, and the blocks it must add to count as one. */
    static final double MAX_BACKUP = 2.5, LEAST_BACKUP = 1;
    /** Backed-up water follows the rivers this far up (blocks); from POOL_FADE on it gets lower, so that it has no cut-off end. */
    static final double POOL_REACH = 4000, POOL_FADE = 2400;

    /** Storm surge: least height, more with open sea to windward, more again where the land closes round a bay. Together at most 6. */
    static final double SURGE_BASE = 2.5, SURGE_FETCH = 2, SURGE_BAY = 1.5;
    /** Blocks of open sea to windward that give a full surge; half side of the square that tells open sea and bays apart. */
    static final int FETCH = 2048, BAY = 384;
    /** Loss per block over water and over land: a surge ends within 3840 blocks. */
    static final double SEA_LOSS = 0.05 / 32, LAND_LOSS = 0.1 / 32;

    /**
     * A place where the valley narrows so much that a flood backs up behind it.
     *
     * @param x,z    middle of its cell, in blocks
     * @param water  the river's ordinary level
     * @param rise   how far a big flood rises here with the narrows, {@code plain} without
     * @param width  of the valley floor in the narrows, {@code basin} in the basin above, in blocks
     * @param cells  cells the backed-up water covers
     */
    public record Choke(int x, int z, double water, double rise, double plain, double width, double basin, int cells) {}

    /** Global cell of the window's corner, cells per side, blocks per cell. */
    public final int gi0, gj0, n, cellSize;
    /** Per cell: every kind of flood that reaches it, and the kind that stands highest there. 0 on the sea and on safe ground. */
    public final byte[] from, zone;
    /** Highest level (blocks above the sea) and the depth over the ground, or over the ordinary water of a lake or river. 0 where safe. */
    public final float[] level, depth;
    public final List<Choke> chokes = new ArrayList<>();

    private FloodZones(int gi0, int gj0, int n, int cellSize) {
        this.gi0 = gi0;
        this.gj0 = gj0;
        this.n = n;
        this.cellSize = cellSize;
        from = new byte[n * n];
        zone = new byte[n * n];
        level = new float[n * n];
        depth = new float[n * n];
    }

    /** The zones of a region's own cells (no margin). Needs its eight neighbours. */
    public static FloodZones of(RegionMaps m, RiverNetwork.Regions regions) {
        return window((rx, rz) -> rx == m.rx && rz == m.rz ? m : regions.at(rx, rz), m.inner, m.cellSize, m.rx * m.inner, m.rz * m.inner, m.inner);
    }

    /** The zones of any square of cells: {@code gi0, gj0} is its first global cell, {@code inner} the cells per region side. */
    public static FloodZones window(RiverNetwork.Regions regions, int inner, int cellSize, int gi0, int gj0, int size) {
        FloodZones out = new FloodZones(gi0, gj0, size, cellSize);
        new Work(regions, inner, cellSize, gi0, gj0, size).into(out);
        return out;
    }

    /** How far a big flood of a river with this flow rises over its ordinary level, in blocks. */
    public static double rise(double flow) {
        return Math.min(MAX_RISE, 1.2 * Math.pow(Math.max(0, flow), 0.3));
    }

    /** The window with its halo, and the steps of the work. */
    private static final class Work {
        final int n, cs, halo, gi0, gj0;
        /** Ground; the level of a cell's own water: a lake's surface, or the river it drains to; the ground or lake surface water stands on. */
        final float[] h, water, top;
        final float[] flow, windU, windV;
        final int[] down, up;
        final boolean[] river, lake;

        Work(RiverNetwork.Regions regions, int inner, int cs, int wi, int wj, int size) {
            this.cs = cs;
            halo = (HALO + cs - 1) / cs;
            n = size + 2 * halo;
            gi0 = wi - halo;
            gj0 = wj - halo;
            int cells = n * n;
            h = new float[cells]; water = new float[cells]; top = new float[cells];
            flow = new float[cells]; windU = new float[cells]; windV = new float[cells];
            down = new int[cells]; up = new int[cells];
            river = new boolean[cells]; lake = new boolean[cells];
            for (int rz = Math.floorDiv(gj0, inner); rz <= Math.floorDiv(gj0 + n - 1, inner); rz++)
                for (int rx = Math.floorDiv(gi0, inner); rx <= Math.floorDiv(gi0 + n - 1, inner); rx++) copy(regions.at(rx, rz));
            java.util.Arrays.fill(up, -1);
            for (int c = 0; c < cells; c++) {
                int r = down[c];
                if (r < 0 || !stem(c)) continue;
                if (up[r] < 0 || flow[c] > flow[up[r]]) up[r] = c;
            }
        }

        /** Takes over the cells a region owns. */
        private void copy(RegionMaps m) {
            int i0 = Math.max(gi0, m.rx * m.inner), i1 = Math.min(gi0 + n, (m.rx + 1) * m.inner);
            int j0 = Math.max(gj0, m.rz * m.inner), j1 = Math.min(gj0 + n, (m.rz + 1) * m.inner);
            for (int gj = j0; gj < j1; gj++) for (int gi = i0; gi < i1; gi++) {
                int s = m.index(gi, gj), c = (gj - gj0) * n + gi - gi0, r = m.receiver[s];
                h[c] = m.height[s];
                lake[c] = h[c] > 0 && m.isLake(s);
                river[c] = h[c] > 0 && !lake[c] && m.river[s] != 0;
                water[c] = lake[c] ? m.lakeSurface[s] : river[c] ? h[c] : h[c] - m.hand[s];
                top[c] = lake[c] ? m.lakeSurface[s] : h[c];
                flow[c] = m.flow[s];
                windU[c] = m.windU[s];
                windV[c] = m.windV[s];
                int ri = r < 0 ? -1 : m.globalI(r) - gi0, rj = r < 0 ? -1 : m.globalJ(r) - gj0;
                down[c] = ri < 0 || rj < 0 || ri >= n || rj >= n ? -1 : rj * n + ri;
            }
        }

        boolean stem(int c) {
            return river[c] || lake[c];
        }

        void into(FloodZones out) {
            float[] byRiver = rivers(), pool = new float[n * n], surge = surge();
            java.util.Arrays.fill(pool, Float.NEGATIVE_INFINITY);
            for (Found f : chokes()) {
                int cells = backUp(f, pool), i = f.c % n - halo, j = f.c / n - halo;
                if (i < 0 || j < 0 || i >= out.n || j >= out.n) continue;
                out.chokes.add(new Choke((out.gi0 + i) * cs + cs / 2, (out.gj0 + j) * cs + cs / 2, water[f.c], f.rise, rise(flow[f.c]), f.width, f.basin, cells));
            }
            for (int j = 0; j < out.n; j++) for (int i = 0; i < out.n; i++) {
                int o = j * out.n + i, c = (j + halo) * n + i + halo;
                if (h[c] <= 0) continue;
                float best = top[c];
                float[] levels = {byRiver[c] > 0 ? water[c] + byRiver[c] : Float.NEGATIVE_INFINITY, pool[c], surge[c]};
                for (int k = 0; k < 3; k++) {
                    if (!(levels[k] > top[c])) continue;
                    out.from[o] |= (byte) (1 << k);
                    if (levels[k] > best) {
                        best = levels[k];
                        out.zone[o] = (byte) (1 << k);
                    }
                }
                if (out.zone[o] == NONE) continue;
                out.level[o] = best;
                out.depth[o] = best - top[c];
            }
        }

        /**
         * River floods: blocks over each cell's own water, 0 where none comes. The water spreads from every river cell to its neighbours, as far
         * as it is higher than their height over their river, a little lower with every step, and never up. The result is the highest
         * value over all ways, so the order of the work doesn't matter.
         */
        private float[] rivers() {
            float[] v = new float[n * n];
            Queue q = new Queue(n * n);
            for (int c = 0; c < v.length; c++) if (river[c]) {
                v[c] = (float) rise(flow[c]);
                q.add(c);
            }
            double loss = RIVER_LOSS * cs;
            while (!q.isEmpty()) {
                int c = q.poll(), i = c % n, j = c / n;
                for (int k = 0; k < 8; k++) {
                    int ni = i + Grid.DX8[k], nj = j + Grid.DZ8[k];
                    if (ni < 0 || nj < 0 || ni >= n || nj >= n) continue;
                    int nc = nj * n + ni;
                    if (h[nc] <= 0) continue;
                    float w = (float) Math.min(v[c] - loss * Grid.DIST8[k], (double) water[c] + v[c] - water[nc]);
                    if (w > v[nc] && w > top[nc] - water[nc]) {
                        v[nc] = w;
                        q.add(nc);
                    }
                }
            }
            return v;
        }

        private record Found(int c, double rise, double width, double basin) {}

        private List<Found> chokes() {
            int cells = n * n, along = ALONG / cs, b0 = BASIN_FROM / cs, b1 = BASIN_TO / cs, rivals = RIVALS / cs;
            float[] width = new float[cells], share = new float[cells], basin = new float[cells], narrow = new float[cells];
            for (int c = 0; c < cells; c++) if (stem(c) && flow[c] >= CHOKE_FLOW / 2) width[c] = (float) width(c, along);
            for (int c = 0; c < cells; c++) {
                share[c] = Float.POSITIVE_INFINITY;
                if (!river[c] || flow[c] < CHOKE_FLOW || down[c] < 0 || up[c] < 0) continue;
                if (width[down[c]] == 0 || width[up[c]] == 0) continue; // the sea, or a much smaller stream
                narrow[c] = (width[c] + width[down[c]] + width[up[c]]) / 3;
                double sum = 0, len = 0;
                float first = 0;
                int o = c, k = 0;
                while (k < b1 && up[o] >= 0 && width[up[o]] > 0) {
                    int p = o;
                    o = up[o];
                    k++;
                    if (k == b0) first = water[o];
                    if (k <= b0) continue;
                    sum += width[o];
                    len += p % n != o % n && p / n != o / n ? cs * Math.sqrt(2) : cs;
                }
                if (k < b1) continue;
                basin[c] = (float) (sum / (b1 - b0));
                if (basin[c] < BASIN_WIDTH || narrow[c] > NARROWS * basin[c] || water[o] - first > BASIN_FALL * len) continue;
                share[c] = narrow[c] / basin[c];
            }
            List<Found> out = new ArrayList<>();
            for (int c = 0; c < cells; c++) {
                if (share[c] == Float.POSITIVE_INFINITY || beaten(c, share, down, rivals) || beaten(c, share, up, rivals)) continue;
                double rise = backedUp(c, along, b0, b1);
                if (rise >= rise(flow[c]) + LEAST_BACKUP) out.add(new Found(c, rise, narrow[c], basin[c]));
            }
            return out;
        }

        /** Whether a narrower place lies close by along the river; of two alike the one with the smaller cell number counts. */
        private boolean beaten(int c, float[] share, int[] way, int steps) {
            int o = c;
            for (int k = 0; k < steps; k++) {
                o = way[o];
                if (o < 0 || o == c) return false;
                if (share[o] < share[c] || share[o] == share[c] && o < c) return true;
            }
            return false;
        }

        /**
         * How high the water must stand in the narrows to let through what the basin above brings: as much as flows there at the plain rise.
         * Found on the ground itself, so narrows with gentle sides, where a higher flood gets wide, hold back little.
         */
        private double backedUp(int c, int along, int b0, int b1) {
            double plain = rise(flow[c]), brings = 0;
            int o = c;
            for (int k = 1; k <= b1; k++) {
                o = up[o];
                if (k > b0) brings += carries(o, along, plain) / (b1 - b0);
            }
            double lo = plain, hi = plain * MAX_BACKUP;
            for (int k = 0; k < 12; k++) {
                double mid = (lo + hi) / 2;
                if ((carries(c, along, mid) + carries(down[c], along, mid) + carries(up[c], along, mid)) / 3 < brings) lo = mid; else hi = mid;
            }
            return hi;
        }

        /** What a flood with this rise carries through the valley's cross-section: width x depth^(5/3) (Manning), without the slope and roughness. */
        private double carries(int c, int along, double rise) {
            double[] across = across(c, along);
            double sum = Math.pow(rise, 5 / 3.0);
            if (across == null) return sum;
            for (int side = -1; side <= 1; side += 2) for (int k = 1; k <= SIDE / cs; k++) {
                int o = beside(c, across, side * k);
                if (o < 0) break;
                if (h[o] <= 0) { sum += (SIDE / cs - k + 1) * Math.pow(rise, 5 / 3.0); break; }
                double depth = Math.min(rise, water[c] + rise - top[o]);
                if (depth <= 0) break;
                sum += Math.pow(depth, 5 / 3.0);
            }
            return sum;
        }

        /** Direction across the valley at a river or lake cell, or null. */
        private double[] across(int c, int along) {
            int a = c, b = c;
            for (int k = 0; k < along; k++) {
                if (down[a] >= 0 && stem(down[a])) a = down[a];
                if (up[b] >= 0) b = up[b];
            }
            double dx = a % n - b % n, dz = a / n - b / n, l = Math.hypot(dx, dz);
            return l == 0 ? null : new double[]{-dz / l, dx / l};
        }

        /** The cell k steps across the valley from c, or -1 outside the window. */
        private int beside(int c, double[] across, int k) {
            int i = (int) Math.round(c % n + k * across[0]), j = (int) Math.round(c / n + k * across[1]);
            return i < 0 || j < 0 || i >= n || j >= n ? -1 : j * n + i;
        }

        /** Width of the valley floor across the river at a river or lake cell, in blocks. */
        private double width(int c, int along) {
            double[] across = across(c, along);
            if (across == null) return cs;
            int cells = 1;
            for (int side = -1; side <= 1; side += 2) for (int k = 1; k <= SIDE / cs; k++) {
                int o = beside(c, across, side * k);
                if (o < 0) break;
                // The sea is as wide as can be: a river mouth is no basin's end.
                if (h[o] <= 0) { cells += SIDE / cs - k + 1; break; }
                if (top[o] - water[o] >= FLOOR || top[o] >= water[c] + FLOOR) break;
                cells++;
            }
            return cells * cs;
        }

        /** Raises the water behind a choke point: up along everything that drains through it, until the ground is higher. Returns the cells covered. */
        private int backUp(Found f, float[] pool) {
            double full = water[f.c] + f.rise;
            ArrayList<int[]> open = new ArrayList<>();
            java.util.HashMap<Integer, Double> far = new java.util.HashMap<>();
            open.add(new int[]{f.c});
            far.put(f.c, 0.0);
            for (int k = 0; k < open.size(); k++) {
                int c = open.get(k)[0], i = c % n, j = c / n;
                double at = far.get(c);
                pool[c] = Math.max(pool[c], poolLevel(full, at));
                for (int q = 0; q < 8; q++) {
                    int ni = i + Grid.DX8[q], nj = j + Grid.DZ8[q];
                    if (ni < 0 || nj < 0 || ni >= n || nj >= n) continue;
                    int nc = nj * n + ni;
                    double d = at + Grid.DIST8[q] * cs;
                    // Receivers of two regions can point at each other on their border: each cell counts once.
                    if (down[nc] != c || h[nc] <= 0 || d > POOL_REACH || poolLevel(full, d) <= top[nc] || far.containsKey(nc)) continue;
                    far.put(nc, d);
                    open.add(new int[]{nc});
                }
            }
            return open.size();
        }

        private static float poolLevel(double full, double far) {
            return (float) (full - MAX_RISE * MAX_BACKUP * Math.max(0, far - POOL_FADE) / (POOL_REACH - POOL_FADE));
        }

        /** Storm surge: the level at each cell, or minus infinity. Starts at the shores of the open sea and runs into inlets, river mouths and low land. */
        private float[] surge() {
            int bay = BAY / cs, side = 2 * bay + 1;
            int[] sum = new int[(n + 1) * (n + 1)];
            for (int j = 0; j < n; j++) for (int i = 0; i < n; i++)
                sum[(j + 1) * (n + 1) + i + 1] = sum[j * (n + 1) + i + 1] + sum[(j + 1) * (n + 1) + i] - sum[j * (n + 1) + i] + (h[j * n + i] <= 0 ? 1 : 0);
            float[] v = new float[n * n];
            java.util.Arrays.fill(v, Float.NEGATIVE_INFINITY);
            Queue q = new Queue(n * n);
            for (int j = bay; j < n - bay; j++) for (int i = bay; i < n - bay; i++) {
                int c = j * n + i;
                if (h[c] > 0 || !shore(i, j)) continue;
                int a = (j - bay) * (n + 1) + i - bay, b = (j + bay + 1) * (n + 1) + i - bay;
                double sea = (double) (sum[b + side] - sum[b] - sum[a + side] + sum[a]) / (side * side);
                if (sea < 0.41) continue; // a pocket under sea level or a narrow inlet: the surge comes in from outside or not at all
                double fetch = fetch(i, j), closed = Grid.clamp((0.6 - sea) / 0.19, 0, 1);
                v[c] = (float) (SURGE_BASE + SURGE_FETCH * fetch + SURGE_BAY * fetch * closed);
                q.add(c);
            }
            while (!q.isEmpty()) {
                int c = q.poll(), i = c % n, j = c / n;
                for (int k = 0; k < 8; k++) {
                    int ni = i + Grid.DX8[k], nj = j + Grid.DZ8[k];
                    if (ni < 0 || nj < 0 || ni >= n || nj >= n) continue;
                    int nc = nj * n + ni;
                    float w = (float) (v[c] - (h[nc] <= 0 ? SEA_LOSS : LAND_LOSS) * cs * Grid.DIST8[k]);
                    if (w > v[nc] && w > Math.max(0, top[nc])) {
                        v[nc] = w;
                        q.add(nc);
                    }
                }
            }
            return v;
        }

        private boolean shore(int i, int j) {
            for (int k = 0; k < 8; k++) if (h[(j + Grid.DZ8[k]) * n + i + Grid.DX8[k]] > 0) return true;
            return false;
        }

        /** Open sea to windward, 0 to 1: straight against the wind and 45 degrees to both sides. */
        private double fetch(int i, int j) {
            int c = j * n + i, reach = FETCH / cs;
            double u = windU[c], w = windV[c], l = Math.hypot(u, w);
            if (l < 1e-6) return 0;
            double all = 0, r = Math.sqrt(0.5);
            for (int t = -1; t <= 1; t++) {
                double dx = -(t == 0 ? u : r * (u - t * w)) / l, dz = -(t == 0 ? w : r * (w + t * u)) / l;
                int k = 1;
                for (; k <= reach; k++) {
                    int x = (int) Math.round(i + k * dx), z = (int) Math.round(j + k * dz);
                    if (x < 0 || z < 0 || x >= n || z >= n || h[z * n + x] > 0) break;
                }
                all += (double) (k - 1) / reach;
            }
            return all / 3;
        }
    }

    /** Cells waiting for work, each at most once at a time. */
    private static final class Queue {
        private final int[] at;
        private final boolean[] in;
        private int head, size;

        Queue(int cells) {
            at = new int[cells];
            in = new boolean[cells];
        }

        boolean isEmpty() {
            return size == 0;
        }

        void add(int c) {
            if (in[c]) return;
            in[c] = true;
            at[(head + size++) % at.length] = c;
        }

        int poll() {
            int c = at[head];
            head = (head + 1) % at.length;
            size--;
            in[c] = false;
            return c;
        }
    }
}
