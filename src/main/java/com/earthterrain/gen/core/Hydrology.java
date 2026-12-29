package com.earthterrain.gen.core;

/** Lakes, sources, rivers and HAND on the final terrain. */
public final class Hydrology {
    private Hydrology() {}

    public static void finish(RegionMaps m, GenSettings s, Drainage d) {
        finish(m, s, d, null);
    }

    /** As above, with the plan rivers' cells ({@code trunk}, or null), which are rivers along their whole length. */
    public static void finish(RegionMaps m, GenSettings s, Drainage d, Trunk trunk) {
        int n = m.n, cs = m.cellSize, cells = n * n;
        float[] h = m.height;
        float[] flow = d.flow(h, m.rain, cs, m.flow);
        System.arraycopy(d.receiver, 0, m.receiver, 0, cells);
        Grid.slope(h, n, cs, m.slope);

        // Lakes: 4-connected basins of depression cells.
        double area = (cs / 32.0) * (cs / 32.0);
        int[] basin = new int[cells];
        java.util.Arrays.fill(basin, -1);
        int[] queue = new int[cells];
        int basinId = 0;
        for (int start = 0; start < cells; start++) {
            if (basin[start] >= 0 || !(h[start] > 0 && d.filled[start] - h[start] > 1.5)) continue;
            int head = 0, tail = 0;
            queue[tail++] = start;
            basin[start] = basinId;
            double peak = 0, tSum = 0, surface = Double.NEGATIVE_INFINITY;
            while (head < tail) {
                int c = queue[head++];
                peak = Math.max(peak, flow[c]);
                tSum += m.temp[c];
                surface = Math.max(surface, d.filled[c]);
                int i = c % n, j = c / n;
                for (int q = 0; q < 4; q++) {
                    int ni = i + Grid.DX8[q], nj = j + Grid.DZ8[q];
                    if (ni < 0 || nj < 0 || ni >= n || nj >= n) continue;
                    int nc = nj * n + ni;
                    if (basin[nc] < 0 && h[nc] > 0 && d.filled[nc] - h[nc] > 1.5) {
                        basin[nc] = basinId;
                        queue[tail++] = nc;
                    }
                }
            }
            int count = tail;
            double cold = Grid.clamp(tSum / count + 0.3, 0.15, 1);
            if (peak >= count * area * s.lakeEvaporation() * cold) {
                for (int q = 0; q < count; q++) m.lakeSurface[queue[q]] = (float) surface;
            }
            basinId++;
        }

        // Lakes that touch (8-neighbours) share one level, the lowest, so no water wall forms between them.
        boolean changed = true;
        for (int it = 0; changed && it < 64; it++) {
            changed = false;
            for (int c = 0; c < cells; c++) {
                if (!m.isLake(c)) continue;
                int i = c % n, j = c / n;
                for (int q = 0; q < 8; q++) {
                    int ni = i + Grid.DX8[q], nj = j + Grid.DZ8[q];
                    if (ni < 0 || nj < 0 || ni >= n || nj >= n) continue;
                    int nc = nj * n + ni;
                    if (m.isLake(nc) && m.lakeSurface[nc] != m.lakeSurface[c]) {
                        float lo = Math.min(m.lakeSurface[nc], m.lakeSurface[c]);
                        m.lakeSurface[nc] = lo;
                        m.lakeSurface[c] = lo;
                        changed = true;
                    }
                }
            }
        }
        // Cells whose ground is now above the shared level are no longer lake.
        for (int c = 0; c < cells; c++) if (m.isLake(c) && h[c] >= m.lakeSurface[c]) m.lakeSurface[c] = Float.NaN;

        // Sources and rivers.
        int sp = Math.max(1, (int) Math.round(s.sourceSpacing() / cs));
        int from = -Math.floorMod(s.marginCells() - m.margin, sp); // the squares stay where they are, however wide the grid
        for (int sj = from; sj < n; sj += sp) {
            for (int si = from; si < n; si += sp) {
                int best = -1;
                double bestScore = 0;
                for (int j = Math.max(0, sj); j < Math.min(n, sj + sp); j++) {
                    for (int i = Math.max(0, si); i < Math.min(n, si + sp); i++) {
                        int c = j * n + i;
                        if (h[c] <= 80 || m.isLake(c)) continue;
                        double score = Math.sqrt(Math.max(0, m.rain[c])) * (m.temp[c] < 0.25 ? 1.4 : 1) * Grid.smoothstep(80, 700, h[c]);
                        if (score > bestScore) { bestScore = score; best = c; }
                    }
                }
                if (best < 0 || bestScore < s.sourceThreshold()) continue;
                m.sources++;
                int c = best;
                while (true) {
                    if (h[c] <= 0) { m.mouths++; break; }
                    if (m.river[c] != 0) break;
                    if (!m.isLake(c)) m.river[c] = 1;
                    int r = m.receiver[c];
                    if (r < 0) break;
                    c = r;
                }
            }
        }

        // The plan rivers are rivers wherever the region's water runs along them.
        if (trunk != null) {
            boolean[] dry = trunk.dry(m);
            for (int c : trunk.cells) if (h[c] > 0 && !m.isLake(c) && !dry[c]) m.river[c] = 1;
        }

        // HAND: height above the water surface of the first river (or lake / sea) downstream.
        float[] surf = new float[cells];
        for (int k = 0; k < d.order.length; k++) {
            int c = d.order[k];
            float own;
            if (m.river[c] != 0) own = h[c];
            else if (m.isLake(c)) own = m.lakeSurface[c];
            else own = Float.NaN;
            int r = m.receiver[c];
            if (!Float.isNaN(own)) surf[c] = own;
            else if (r >= 0) surf[c] = surf[r];
            else surf[c] = Math.min(0, h[c]); // sea, or the region edge treated as sea level
            m.hand[c] = h[c] > 0 ? Math.max(0, h[c] - surf[c]) : 0;
        }
    }

    public static double riverWidth(double flow) {
        return Math.min(120, 4 + 3 * Math.sqrt(flow));
    }
}
