package com.earthterrain.gen.core;

/**
 * Shared river geometry and the river-network water-level solver. Plan rivers and region rivers both use it, so their
 * paths meander the same way and their water never runs uphill: levels are solved over the whole network, not per path.
 */
public final class Rivers {
    private Rivers() {}

    /** Smooth displacement field so river paths meander instead of following straight grid lines. */
    public static final double WARP_AMP = 38, WARP_SCALE = 170;
    /** Steepest water surface (blocks of drop per block along the river) before the bed is cut deeper upstream. */
    public static volatile double MAX_SLOPE = 0.8;
    /** Deepest the bed is cut below the ground to keep a steep river under {@link #MAX_SLOPE}. */
    public static volatile double MAX_CUT = 8;
    /**
     * Where a stream's ground falls so fast that {@link #MAX_CUT} isn't enough, the whole rest of the drop came in one piece, as steps
     * of 3 blocks (seed 8675309 (3179,7345), G1.9.40). There the bed is cut deeper, up to {@link #DEEP_CUT}, until the water falls by
     * this much per block: steps of at most 2.
     */
    public static volatile double STEEPEST = 1.6, DEEP_CUT = 24;
    /**
     * A hillside that falls on so steeply that even {@link #DEEP_CUT} leaves the water more than this per block (measured from {@link #LONG}
     * to {@link #HILLSIDE} blocks up the stream; a short steep piece is worth its cut) only got a deeper trench, as steep as before (seed 777 (-23123,-21214), G1.9.43). There the stream stays near the ground, at most
     * {@link #NEAR_CUT} under it, and falls as evenly as that allows, up to the end of the steep reach.
     */
    public static volatile double HOPELESS = 2, NEAR_CUT = 8, LONG = 40, HILLSIDE = 200;

    public interface Ground {
        double at(double x, double z);
    }

    /**
     * How much of its width a river keeps where its water drops {@code slope} blocks per block: steep reaches narrow to
     * a chute, so the unavoidable steps of a mountain torrent are small cascades, not wide water walls.
     */
    public static double steepNarrowing(double slope) {
        return Grid.clamp(1 - (slope - 0.6) * 1.25, 0.25, 1);
    }

    /** Water drop per block along piece k of a path (layout as in {@link #path}). */
    public static double pieceSlope(double[] path, int pathOff, double[] level, int levelOff, int k) {
        int o = pathOff + 2 * k;
        double l = Math.hypot(path[o + 2] - path[o], path[o + 3] - path[o + 1]);
        return Math.max(0, level[levelOff + k] - level[levelOff + k + 1]) / Math.max(1, l);
    }

    /** A river drawn as straight pieces between warped points (x0, z0, x1, z1, ...) with a water level and drawn half-width at each point. */
    public record Channel(double[] path, double[] level, double[] halfWidth) {
        public double maxHalfWidth() {
            double w = 0;
            for (double v : halfWidth) w = Math.max(w, v);
            return w;
        }
    }

    public static double warpX(WorldNoise wn, double x, double z) {
        return x + WARP_AMP * wn.surface.noise(x / WARP_SCALE + 311.7, z / WARP_SCALE - 71.3)
                + 13 * wn.surface.noise(x / 85 - 9.3, z / 85 + 61.7)
                + 7 * wn.surface.noise(x / 55 - 41.9, z / 55 + 13.1);
    }

    public static double warpZ(WorldNoise wn, double x, double z) {
        return z + WARP_AMP * wn.surface.noise(x / WARP_SCALE - 191.1, z / WARP_SCALE + 517.9)
                + 13 * wn.surface.noise(x / 85 + 151.1, z / 85 - 33.3)
                + 7 * wn.surface.noise(x / 55 + 77.7, z / 55 - 203.3);
    }

    /** Warped points of a path from (ax, az) to (bx, bz) in the given number of pieces: x0, z0, x1, z1, ... */
    public static double[] path(WorldNoise wn, double ax, double az, double bx, double bz, int pieces) {
        double[] p = new double[2 * (pieces + 1)];
        for (int k = 0; k <= pieces; k++) {
            double t = (double) k / pieces;
            double ox = ax + (bx - ax) * t, oz = az + (bz - az) * t;
            p[2 * k] = warpX(wn, ox, oz);
            p[2 * k + 1] = warpZ(wn, ox, oz);
        }
        return p;
    }

    /** How far (blocks) a river node may move to reach the valley floor. */
    public static volatile double NODE_SNAP = 12;
    /** How far (blocks) a point between nodes may move sideways to reach the valley floor. */
    public static volatile double SIDE_SNAP = 6;
    /** Share of the meander warp kept on steep ground (full on flat ground). */
    public static volatile double STEEP_MEANDER = 0.45;

    /** The lowest ground within {@link #NODE_SNAP} of a point (a slight pull back breaks ties). */
    public static double[] valleyNode(Ground g, double x, double z) {
        double r = NODE_SNAP, bx = x, bz = z, best = g.at(x, z);
        for (double dz = -r; dz <= r; dz += 2.5) {
            for (double dx = -r; dx <= r; dx += 2.5) {
                double d2 = dx * dx + dz * dz;
                if (d2 > r * r || d2 == 0) continue;
                double v = g.at(x + dx, z + dz) + 0.03 * Math.sqrt(d2);
                if (v < best) { best = v; bx = x + dx; bz = z + dz; }
            }
        }
        return new double[]{bx, bz};
    }

    /** The meander warp at a point, weaker on steep ground (where the valley decides where the river goes). */
    static double[] meander(Ground g, WorldNoise wn, Ground share, double x, double z) {
        double gx = (g.at(x + 8, z) - g.at(x - 8, z)) / 16, gz = (g.at(x, z + 8) - g.at(x, z - 8)) / 16;
        double flat = 1 - Grid.smoothstep(0.05, 0.4, Math.hypot(gx, gz));
        double s = (STEEP_MEANDER + (1 - STEEP_MEANDER) * flat) * (share == null ? 1 : share.at(x, z));
        return new double[]{x + s * (warpX(wn, x, z) - x), z + s * (warpZ(wn, x, z) - z)};
    }

    /**
     * A river path between two cell centres that follows the ground. Every point takes the world-space meander warp
     * (continuous, so paths bend smoothly through nodes), weaker on steep ground. The end nodes then move to the
     * lowest ground nearby and the points between follow them, each moving sideways to the lowest ground within
     * {@link #SIDE_SNAP} blocks, so the river sits on the valley floor instead of climbing the valley side. The ends
     * depend only on the cell centres, so every edge meeting at a node agrees, in every region. Layout as {@link #path}.
     */
    public static double[] valleyPath(Ground g, WorldNoise wn, double ax, double az, double bx, double bz, int pieces) {
        return valleyPath(g, wn, null, ax, az, bx, bz, pieces);
    }

    /** As above, with the share of the meander warp kept at each point (null: all of it). */
    static double[] valleyPath(Ground g, WorldNoise wn, Ground share, double ax, double az, double bx, double bz, int pieces) {
        double[] p = new double[2 * (pieces + 1)];
        for (int k = 0; k <= pieces; k++) {
            double t = (double) k / pieces;
            double[] q = meander(g, wn, share, ax + (bx - ax) * t, az + (bz - az) * t);
            p[2 * k] = q[0];
            p[2 * k + 1] = q[1];
        }
        double[] na = valleyNode(g, p[0], p[1]), nb = valleyNode(g, p[2 * pieces], p[2 * pieces + 1]);
        double dax = na[0] - p[0], daz = na[1] - p[1], dbx = nb[0] - p[2 * pieces], dbz = nb[1] - p[2 * pieces + 1];
        for (int k = 0; k <= pieces; k++) {
            double t = (double) k / pieces;
            p[2 * k] += dax + (dbx - dax) * t;
            p[2 * k + 1] += daz + (dbz - daz) * t;
        }
        // The points between move sideways together, as one smooth bulge (sin profile, zero at the nodes) toward the
        // lowest ground. Moving each point on its own made zigzags every piece (~10 blocks) that read as kinks.
        double[] px = new double[pieces + 1], pz = new double[pieces + 1], bump = new double[pieces + 1];
        for (int k = 1; k < pieces; k++) {
            double dx = p[2 * k + 2] - p[2 * k - 2], dz = p[2 * k + 3] - p[2 * k - 1], dl = Math.hypot(dx, dz);
            if (dl == 0) continue;
            px[k] = -dz / dl;
            pz[k] = dx / dl;
            bump[k] = Math.sin(Math.PI * k / pieces);
        }
        double bestA = 0, best = Double.POSITIVE_INFINITY;
        for (double a = -SIDE_SNAP; a <= SIDE_SNAP + 1e-9; a += 1) {
            double v = 0.08 * Math.abs(a) * (pieces - 1);
            for (int k = 1; k < pieces; k++) v += g.at(p[2 * k] + px[k] * a * bump[k], p[2 * k + 1] + pz[k] * a * bump[k]);
            if (v < best - 1e-9 || (Math.abs(v - best) <= 1e-9 && Math.abs(a) < Math.abs(bestA))) { best = v; bestA = a; }
        }
        double[] out = p.clone();
        for (int k = 1; k < pieces; k++) {
            out[2 * k] = p[2 * k] + px[k] * bestA * bump[k];
            out[2 * k + 1] = p[2 * k + 1] + pz[k] * bestA * bump[k];
        }
        return out;
    }

    /** Ground this far above the valley floor ends the floor a river may spread over. */
    public static volatile double FLOOR_RISE = 5;

    /**
     * Half-width of the valley floor across a river at a point (direction ux, uz along the river): the mean distance on
     * the two sides to where the ground first rises {@link #FLOOR_RISE} blocks above the lowest ground there, at least
     * 1.5. A river wider than this would cut its banks deep into the valley sides.
     */
    public static double valleyFloorHalfWidth(Ground g, double x, double z, double ux, double uz) {
        double px = -uz, pz = ux, floor = g.at(x, z), sum = 0;
        for (int side = -1; side <= 1; side += 2) {
            double d = 2;
            for (; d < 90; d += 2) {
                double v = g.at(x + side * px * d, z + side * pz * d);
                floor = Math.min(floor, v);
                if (v > floor + FLOOR_RISE) break;
            }
            sum += d;
        }
        return Math.max(1.5, sum / 2);
    }

    /** Lowest ground across a channel at a point, minus one: water at this level sits below both banks, in the rock. */
    public static double channelLevel(Ground g, double x, double z, double ux, double uz, double halfWidth) {
        double px = -uz, pz = ux; // perpendicular
        double m = g.at(x, z);
        for (double f : new double[]{-1, -0.5, 0.5, 1}) m = Math.min(m, g.at(x + px * halfWidth * f, z + pz * halfWidth * f));
        return m - 1;
    }

    /**
     * Water levels over a river network. Edge e runs from its own node through {@code pieces} straight pieces to the node
     * where edge {@code next[e]} starts (or -1: the river ends there). {@code cap[e * (pieces + 1) + k]} is the highest
     * allowed level at point k of edge e (point {@code pieces} is the receiving node, seen from this edge) and
     * {@code len[e * pieces + k]} the length of piece k. The result, in the same layout as cap:
     * <ul>
     *   <li>never above the cap anywhere (the water stays in the rock);</li>
     *   <li>never rising downstream, along an edge or from one edge into the next;</li>
     *   <li>one level per node: every edge ending at a node ends at the level the next edge starts at, so tributaries
     *       descend to the river they join instead of meeting it at a wall;</li>
     *   <li>where the ground falls faster than {@code maxSlope} per block, the water upstream is lowered (the bed cuts
     *       in, by at most {@code maxCut} below the cap) so neighbouring water columns step at most about one block.</li>
     * </ul>
     */
    public static double[] solve(int[] next, double[] cap, double[] len, int pieces, double maxSlope, double maxCut) {
        return solve(next, cap, len, pieces, maxSlope, maxCut, null);
    }

    /**
     * As above; points flagged in {@code keep} (e.g. a river passing under a lake) are never lowered by the slope
     * limit, so a lake's outlet leaves at the lake level and the drop happens downstream of it.
     */
    public static double[] solve(int[] next, double[] cap, double[] len, int pieces, double maxSlope, double maxCut, boolean[] keep) {
        return solve(next, cap, len, pieces, maxSlope, maxCut, keep, null);
    }

    /** As above; {@code lip} (or null): the water level at the top of a vertical fall at a point, NaN where there is none. The result there is the level below the fall. */
    static double[] solve(int[] next, double[] cap, double[] len, int pieces, double maxSlope, double maxCut, boolean[] keep, double[] lip) {
        return solve(next, cap, len, pieces, maxSlope, maxCut, keep, lip, Double.POSITIVE_INFINITY, maxCut);
    }

    /** As above; where {@code maxCut} leaves the water steeper than {@code steepest} per block it is cut deeper, by at most {@code deepCut}, down to that slope. */
    static double[] solve(int[] next, double[] cap, double[] len, int pieces, double maxSlope, double maxCut, boolean[] keep, double[] lip, double steepest, double deepCut) {
        int edges = next.length, kp = pieces + 1;
        double[] lv = new double[edges * kp];
        int[] indeg = new int[edges];
        for (int e = 0; e < edges; e++) if (next[e] >= 0) indeg[next[e]]++;
        int[] order = new int[edges];
        int head = 0, tail = 0;
        for (int e = 0; e < edges; e++) if (indeg[e] == 0) order[tail++] = e;
        boolean[] done = new boolean[edges];
        double[] arrival = new double[edges];
        java.util.Arrays.fill(arrival, Double.POSITIVE_INFINITY);
        while (true) {
            while (head < tail) {
                int e = order[head++];
                done[e] = true;
                int b = e * kp;
                double l = Math.min(cap[b], arrival[e]);
                lv[b] = l;
                for (int k = 1; k < pieces; k++) {
                    l = Math.min(l, cap[b + k]);
                    lv[b + k] = l;
                }
                l = Math.min(l, cap[b + pieces]);
                lv[b + pieces] = l;
                int nx = next[e];
                if (nx >= 0 && !done[nx]) {
                    arrival[nx] = Math.min(arrival[nx], l);
                    if (--indeg[nx] == 0) order[tail++] = nx;
                }
            }
            if (tail == edges) break;
            // A cycle (never expected from Priority-Flood receivers): break it at the lowest-index edge left.
            for (int e = 0; e < edges; e++) {
                if (!done[e] && indeg[e] > 0) {
                    indeg[e] = 0;
                    order[tail++] = e;
                    break;
                }
            }
        }
        // Downstream first: tie each edge's end to its next edge's start, then limit the slope by lowering upstream.
        boolean[] near = new boolean[lv.length]; // on a hillside no cut evens out
        int[] first = null, other = null; // the edges ending at each edge's start: one, and the next one ending where that one does
        for (int q = edges - 1; q >= 0; q--) {
            int e = order[q], b = e * kp, nx = next[e];
            if (nx >= 0) {
                lv[b + pieces] = Math.min(lv[b + pieces], lv[nx * kp]);
                near[b + pieces] = near[nx * kp];
            }
            for (int k = pieces - 1; k >= 0; k--) {
                double l = lv[b + k];
                if (keep != null && keep[b + k]) continue;
                // Never raised, never below what the next point allows, and cut at most maxCut below the cap.
                double end = lip == null || Double.isNaN(lip[b + k + 1]) ? lv[b + k + 1] : Math.max(lv[b + k + 1], Math.min(l, lip[b + k + 1]));
                double run = len[e * pieces + k], deepest = cap[b + k] - maxCut;
                if (Math.min(l, deepest) > end + steepest * run) {
                    if (first == null) {
                        first = new int[edges];
                        other = new int[edges];
                        java.util.Arrays.fill(first, -1);
                        for (int u = 0; u < edges; u++) if (next[u] >= 0) {
                            other[u] = first[next[u]];
                            first[next[u]] = u;
                        }
                    }
                    near[b + k] = near[b + k + 1] || deepCut > maxCut && hillside(first, other, cap, len, pieces, keep, e, k, end, 0, deepCut, LONG) > HOPELESS;
                    double fall = near[b + k] ? Math.max(steepest, hillside(first, other, cap, len, pieces, keep, e, k, end, 0, NEAR_CUT, 0)) : steepest;
                    deepest = Math.min(deepest, Math.max(cap[b + k] - deepCut, end + fall * run));
                }
                lv[b + k] = Math.max(Math.min(l, end + maxSlope * run), Math.min(l, deepest));
            }
        }
        // A node's level is the lowest level any edge arrives with (the forward pass already made it so); make every
        // edge ending at a node end exactly there.
        for (int e = 0; e < edges; e++) {
            int nx = next[e];
            if (nx >= 0) lv[e * kp + pieces] = lv[nx * kp];
        }
        return lv;
    }

    /**
     * How much the water has to fall per block, from point k of edge e on up all streams that come down to it, to be at most {@code cut} below the
     * cap everywhere from {@code from} blocks up; {@code end}: the level {@code dist} blocks down from point k + 1.
     */
    private static double hillside(int[] first, int[] other, double[] cap, double[] len, int pieces, boolean[] keep, int e, int k, double end, double dist, double cut, double from) {
        double most = 0;
        for (; k >= 0; k--) {
            int i = e * (pieces + 1) + k;
            dist += len[e * pieces + k];
            if (dist > HILLSIDE || keep != null && keep[i]) return most;
            if (dist >= from) most = Math.max(most, (cap[i] - cut - end) / Math.max(1, dist));
        }
        for (int u = first[e]; u >= 0; u = other[u]) most = Math.max(most, hillside(first, other, cap, len, pieces, keep, u, pieces - 1, end, dist, cut, from));
        return most;
    }
}
