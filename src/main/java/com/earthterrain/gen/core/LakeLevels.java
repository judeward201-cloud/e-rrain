package com.earthterrain.gen.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

/**
 * One level for a lake that lies across region borders (G1.5.5.27). Each region solves its lakes from the ground it
 * sees, so the two halves of one lake could differ by several blocks: a wall of water straight along the border (seed
 * 8675309 (4002,8197): 416 and 409). Every part takes the lowest level any of the regions found: the water there has an
 * outlet that low. Reads only finished maps, so the result doesn't depend on the order regions are built in.
 */
public final class LakeLevels {
    private LakeLevels() {}

    /** Parts further apart than this are two lakes, not one. */
    static final float MAX_DIFF = 24;

    /** Within this many cells of a border the lakes both regions' maps have at a cell are one lake (see {@link #overlapping}). */
    public static final int SEEN = 4;

    /** A connected lake in one region's map: its cells (margin included). */
    private record Part(RegionMaps m, int[] cells, float level) {}

    /** The region's lake levels, NaN where there is no lake. */
    public static float[] of(RegionMaps m, RiverNetwork.Regions regions) {
        float[] done = m.sharedLakes;
        if (done != null) return done;
        float[] out = m.lakeSurface;
        Map<RegionMaps, Part[]> partOf = new HashMap<>();
        HashSet<Part> handled = new HashSet<>();
        for (int c : borderLakes(m)) {
            Part p = part(partOf, m, c);
            if (handled.contains(p)) continue;
            // All parts of this lake, from region to region.
            HashSet<Part> seen = new HashSet<>();
            ArrayDeque<Part> queue = new ArrayDeque<>();
            seen.add(p);
            queue.add(p);
            float low = p.level;
            while (!queue.isEmpty()) {
                Part a = queue.poll();
                low = Math.min(low, a.level);
                for (Part b : touching(partOf, a, regions)) if (seen.add(b)) queue.add(b);
                for (Part b : overlapping(partOf, a, regions)) if (seen.add(b)) queue.add(b);
            }
            for (Part a : seen) {
                if (a.m != m) continue;
                handled.add(a);
                if (low >= a.level) continue;
                if (out == m.lakeSurface) out = out.clone();
                for (int q : a.cells) out[q] = low;
            }
        }
        m.sharedLakes = out;
        return out;
    }

    /** The region's own lake cells within {@link #SEEN} cells of its border. */
    private static List<Integer> borderLakes(RegionMaps m) {
        List<Integer> l = new ArrayList<>();
        int a = m.margin, b = m.margin + m.inner - 1;
        for (int d = 0; d < SEEN; d++) for (int k = a; k <= b; k++) {
            for (int c : new int[]{(a + d) * m.n + k, (b - d) * m.n + k, k * m.n + a + d, k * m.n + b - d}) if (m.isLake(c)) l.add(c);
        }
        return l;
    }

    /** Parts in other regions whose own cells touch this part's own cells. */
    private static List<Part> touching(Map<RegionMaps, Part[]> partOf, Part a, RiverNetwork.Regions regions) {
        List<Part> l = new ArrayList<>();
        RegionMaps m = a.m;
        for (int c : a.cells) {
            int i = c % m.n - m.margin, j = c / m.n - m.margin;
            if (i < 0 || j < 0 || i >= m.inner || j >= m.inner) continue;
            if (i > 0 && j > 0 && i < m.inner - 1 && j < m.inner - 1) continue;
            int gi = m.globalI(c), gj = m.globalJ(c);
            for (int dj = -1; dj <= 1; dj++) for (int di = -1; di <= 1; di++) {
                int rx = Math.floorDiv(gi + di, m.inner), rz = Math.floorDiv(gj + dj, m.inner);
                if (rx == m.rx && rz == m.rz) continue;
                RegionMaps o = regions.at(rx, rz);
                int q = o.index(gi + di, gj + dj);
                if (!o.isLake(q)) continue;
                Part b = part(partOf, o, q);
                if (Math.abs(a.level - b.level) <= MAX_DIFF) l.add(b);
            }
        }
        return l;
    }

    /**
     * Parts that lie over this one in another region's map, near the border between the two. A lake can end at the border
     * on one side only: the region beyond has the same lake lower, in its margin, and none in its own cells, only the outlet.
     * The upper region's lake then stood 4 blocks over that outlet (seed -2581685313789953974 (11500,-20): 58.9 and 56.6,
     * river 54, G1.5.5.29). A cell counts for both maps or for neither, so every region finds the same parts.
     */
    private static List<Part> overlapping(Map<RegionMaps, Part[]> partOf, Part a, RiverNetwork.Regions regions) {
        List<Part> l = new ArrayList<>();
        RegionMaps m = a.m;
        for (int c : a.cells) {
            int gi = m.globalI(c), gj = m.globalJ(c), in = m.inner;
            int rx0 = Math.floorDiv(gi - SEEN, in), rx1 = Math.floorDiv(gi + SEEN, in);
            int rz0 = Math.floorDiv(gj - SEEN, in), rz1 = Math.floorDiv(gj + SEEN, in);
            if (rx0 == rx1 && rz0 == rz1 || m.rx < rx0 || m.rx > rx1 || m.rz < rz0 || m.rz > rz1) continue;
            for (int rz = rz0; rz <= rz1; rz++) for (int rx = rx0; rx <= rx1; rx++) {
                if (rx == m.rx && rz == m.rz) continue;
                RegionMaps o = regions.at(rx, rz);
                int q = o.index(gi, gj);
                if (!o.isLake(q)) continue;
                Part b = part(partOf, o, q);
                if (Math.abs(a.level - b.level) <= MAX_DIFF) l.add(b);
            }
        }
        return l;
    }

    private static Part part(Map<RegionMaps, Part[]> partOf, RegionMaps m, int c) {
        Part[] of = partOf.computeIfAbsent(m, k -> new Part[k.n * k.n]);
        if (of[c] != null) return of[c];
        boolean[] seen = new boolean[of.length];
        int[] cells = new int[64];
        int n = 0;
        cells[n++] = c;
        seen[c] = true;
        for (int p = 0; p < n; p++) {
            int i = cells[p] % m.n, j = cells[p] / m.n;
            for (int dj = -1; dj <= 1; dj++) for (int di = -1; di <= 1; di++) {
                int ii = i + di, jj = j + dj;
                if (ii < 0 || jj < 0 || ii >= m.n || jj >= m.n) continue;
                int q = jj * m.n + ii;
                if (seen[q] || !m.isLake(q) || m.lakeSurface[q] != m.lakeSurface[c]) continue;
                seen[q] = true;
                if (n == cells.length) cells = java.util.Arrays.copyOf(cells, 2 * n);
                cells[n++] = q;
            }
        }
        Part r = new Part(m, java.util.Arrays.copyOf(cells, n), m.lakeSurface[c]);
        for (int q : r.cells) of[q] = r;
        return r;
    }
}
