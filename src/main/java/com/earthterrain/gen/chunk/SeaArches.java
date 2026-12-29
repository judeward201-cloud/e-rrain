package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.Grid;
import com.earthterrain.gen.core.Simplex;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * Sea arches and stacks (G1.7.2.1.3-4), the two later stages of a {@link SeaCaves sea cave}: where {@link WaveWear} reaches
 * through a narrow headland the opening goes from sea to sea. While the crest over it is thick enough for the span the rock holds
 * as a roof: an arch. Where the crest is too low for the span, or the wear is highest, the roof is gone: a channel is left, and the tip of the
 * headland stands off it as a stack, with its foot worn steep all round.
 *
 * <p>An arch is a gap under a roof, like a cave. A stack is real ground: only lower than before, so the height map and far terrain show it.
 */
final class SeaArches {
    /** Widest headland opened (blocks), how far the sea may be from its worn ends, and how far a stack is followed from the channel. */
    static final int WIDEST = 34, OUT = 10, TIP = 34;
    /** Least and highest air over the sea in an arch. */
    static final int LOW = WaveWear.LOW_OPENING, HIGH = 10;
    /** Least columns of a roof, and least columns and height over the sea of a stack. */
    static final int ROOFED = 16, STUMP = 12, STANDS = 3;
    /** How often a side must touch the roof to carry it, and how far round the opening its ground is followed. */
    static final int CARRIES = 3, AROUND = 6;

    private final SeaCaves in;

    SeaArches(SeaCaves in) { this.in = in; }

    /** Roof thickness that holds over a span of twice {@code half}. */
    static int thick(double half) { return WaveWear.ROOF + (int) (half / 2); }

    /** Half the width of the opening: wider the further the wear is through. */
    static double half(WaveWear.Wear w) { return 2.4 + 2.2 * Grid.clamp(w.through / w.width - 1, 0, 1); }

    /** The middle line from sea to sea: points one block apart, and the index of the headland's two worn ends. */
    private record Line(double[] x, double[] z, int a, int b) {}

    private Line line(WaveWear.Wear w) {
        double dx = w.farX - w.x, dz = w.farZ - w.z, l = Math.hypot(dx, dz);
        if (l < 4 || l > WIDEST) return null;
        dx /= l; dz /= l;
        // Beyond the worn ends straight on, or where that runs along the shore, straight out to sea.
        double ax = -dx, az = -dz, bx = dx, bz = dz;
        int before = out(w.x, w.z, ax, az), after = out(w.farX, w.farZ, bx, bz), n = (int) Math.round(l);
        if (before < 0) before = out(w.x, w.z, ax = w.seaX, az = w.seaZ);
        if (after < 0) after = out(w.farX, w.farZ, bx = w.farSeaX, bz = w.farSeaZ);
        if (before < 0 || after < 0) return null;
        // Two blocks out into the sea at both ends, so the mouths are open; bent a little.
        before += 2; after += 2;
        double bow = 0.2 * l * (Simplex.hash01(in.rm.seed(), w.x * 31 + w.z, 72170) - 0.5);
        double[] px = new double[before + n + after + 1], pz = new double[px.length];
        for (int k = 0; k < px.length; k++) {
            double s = k - before, t = Grid.clamp(s / n, 0, 1), o = 4 * bow * t * (1 - t);
            px[k] = s < 0 ? w.x - s * ax : s > n ? w.farX + (s - n) * bx : w.x + t * l * dx - o * dz;
            pz[k] = s < 0 ? w.z - s * az : s > n ? w.farZ + (s - n) * bz : w.z + t * l * dz + o * dx;
        }
        return new Line(px, pz, before, before + n);
    }

    /** Blocks to the sea in a direction, or -1 when it is further than {@link #OUT}. */
    private int out(double x, double z, double dx, double dz) {
        for (int s = 0; s <= OUT; s++) if (in.top(x + s * dx, z + s * dz) == 0) return s;
        return -1;
    }

    /** Distance from a block to the line, and into {@link #along} where on it (0 to 1). */
    private double along;

    private double off(Line l, int x, int z) {
        double best = Double.MAX_VALUE;
        int at = 0;
        for (int k = 0; k < l.x.length; k++) {
            double d = sq(l.x[k] - x) + sq(l.z[k] - z);
            if (d < best) { best = d; at = k; }
        }
        along = (double) at / (l.x.length - 1);
        return Math.sqrt(best);
    }

    /** Half width of the opening at a block: uneven, and wider at the mouths. */
    private double wide(double half, int x, int z) {
        Simplex noise = in.rm.noise().rock;
        return half * (1 + 0.35 * sq(2 * along - 1)) * (1 + 0.18 * noise.noise(x / 11.0 + 70, z / 11.0)) + 0.5 * noise.noise(x / 4.0, z / 4.0 + 130);
    }

    /** The same for an arch: only wide, soft bends. */
    private double smooth(double half, int x, int z) {
        return half * (1 + 0.35 * sq(2 * along - 1)) * (1 + 0.1 * in.rm.noise().rock.noise(x / 24.0 + 70, z / 24.0));
    }

    /** The arch at a place, or null when the crest is too low for the span or the roof would not hold at both ends. */
    SeaCaves.Cave arch(WaveWear.Wear w) {
        Line l = line(w);
        if (l == null) return null;
        double half = half(w);
        int crest = 0;
        for (int k = l.a; k <= l.b; k++) crest = Math.max(crest, in.top(l.x[k], l.z[k]) - ColumnSampler.SEA_TOP);
        int thick = thick(half), high = Math.min(HIGH, Math.min(crest - thick, LOW + Math.max(0, crest - LOW - thick) / 2 + 1));
        if (high < LOW) return null;
        int m = (int) (half * 1.6) + 3;
        double loX = Arrays.stream(l.x).min().getAsDouble(), loZ = Arrays.stream(l.z).min().getAsDouble();
        double hiX = Arrays.stream(l.x).max().getAsDouble(), hiZ = Arrays.stream(l.z).max().getAsDouble();
        int x0 = (int) Math.floor(loX) - m, z0 = (int) Math.floor(loZ) - m, n = (int) Math.ceil(Math.max(hiX - loX, hiZ - loZ)) + 2 * m + 1;
        int[] roof = new int[n * n], floor = new int[n * n], tops = new int[n * n];
        Arrays.fill(roof, SeaCaves.NONE);
        Arrays.fill(tops, SeaCaves.NONE);
        // A round vault as smooth as blocks can be (G1.7.2.1.10): its height changes only along the opening, and slowly.
        double[] round = new double[n * n], where = new double[n * n], room = new double[l.x.length];
        Arrays.fill(room, high);
        for (int i = 0; i < n * n; i++) {
            int x = x0 + i % n, z = z0 + i / n;
            double d = off(l, x, z), wide = smooth(half, x, z);
            if (d >= wide) continue;
            int top = in.top(x, z);
            if (top == 0) continue; // the sea itself
            double across = Math.sqrt(1 - d * d / (wide * wide));
            tops[i] = top;
            floor[i] = ColumnSampler.SEA_TOP - 1 - (int) Math.round(2.6 * across);
            round[i] = 0.35 + 0.65 * across;
            where[i] = along * (l.x.length - 1);
            // The height the thickness of the rock leaves here. Under a much lower top there is no roof at all: that doesn't press the rest down.
            double fits = (top - thick - ColumnSampler.SEA_TOP) / round[i];
            int k = (int) Math.round(where[i]);
            if (fits >= high - 2) room[k] = Math.min(room[k], fits);
        }
        double[] vault = new double[room.length];
        for (int k = 0; k < room.length; k++) {
            double sum = 0, all = 0;
            for (int o = -4; o <= 4; o++) {
                double low = high;
                for (int q = Math.max(0, k + o - 2); q <= Math.min(room.length - 1, k + o + 2); q++) low = Math.min(low, room[q]);
                sum += low * (5 - Math.abs(o)); all += 5 - Math.abs(o);
            }
            vault[k] = sum / all;
        }
        for (int i = 0; i < n * n; i++) {
            if (round[i] == 0) continue;
            int lo = ColumnSampler.SEA_TOP + 1 + Math.max(2, (int) Math.round(vault[(int) Math.round(where[i])] * round[i]));
            roof[i] = tops[i] - lo + 1 >= thick - 1 ? lo : SeaCaves.OPEN;
        }
        in.hold(roof, tops, x0, z0, n);
        if (!spans(roof, tops, n, beside(roof, x0, z0, n)) || in.reach(roof, x0, z0, n) == 0 || !through(l, roof, x0, z0, n)) return null;
        return new SeaCaves.Cave(WaveWear.ARCH, w.x, w.z, w.through, l.b - l.a, x0, z0, n, roof, floor);
    }

    /**
     * Roof that rests on only one side of the opening falls. False when none is left that reaches from side to side. A side is a piece of dry ground
     * with water between it and the other, and it carries where one crag of it, as high as an arch is open, touches the roof {@link #CARRIES} times:
     * a lone low block beside an overhang is no pier.
     */
    static boolean spans(int[] roof, int[] tops, int n, int[] ground) {
        int w = n + 2 * AROUND;
        int[] side = pieces(ground, w, 1), crag = pieces(ground, w, ColumnSampler.SEA_TOP + LOW);
        int[] part = new int[n * n], queue = new int[n * n];
        int kept = 0;
        for (int s = 0; s < n * n; s++) {
            if (part[s] != 0 || !roofed(roof[s])) continue;
            int count = 0, first = 0;
            boolean both = false;
            Map<Integer, Integer> touch = new HashMap<>();
            queue[count++] = s;
            part[s] = 1;
            for (int k = 0; k < count; k++) for (int q = 0; q < 4; q++) {
                int i = queue[k], b = SeaCaves.beside(i, q, n);
                if (b < 0) continue;
                if (roofed(roof[b])) {
                    if (part[b] == 0 && Math.max(roof[i], roof[b]) <= Math.min(tops[i], tops[b])) { part[b] = 1; queue[count++] = b; }
                    continue;
                }
                int g = (b / n + AROUND) * w + b % n + AROUND;
                if (crag[g] == 0 || ground[g] < roof[i] || touch.merge(crag[g], 1, Integer::sum) != CARRIES) continue;
                if (first == 0) first = side[g];
                else both |= side[g] != first;
            }
            if (both && count >= ROOFED) kept += count;
            else for (int k = 0; k < count; k++) roof[queue[k]] = SeaCaves.OPEN;
        }
        return kept > 0;
    }

    /** Ground beside the opening, {@link #AROUND} blocks further out than its square: 0 in the opening and in the sea. */
    private int[] beside(int[] roof, int x0, int z0, int n) {
        int w = n + 2 * AROUND;
        int[] ground = new int[w * w];
        for (int i = 0; i < w * w; i++) {
            int x = i % w - AROUND, z = i / w - AROUND;
            if (x < 0 || z < 0 || x >= n || z >= n || roof[z * n + x] == SeaCaves.NONE) ground[i] = in.top(x0 + x, z0 + z);
        }
        return ground;
    }

    /** Numbers, from 1, the pieces of ground at least {@code least} high in a square; 0 elsewhere. */
    private static int[] pieces(int[] ground, int w, int least) {
        int[] piece = new int[w * w], queue = new int[w * w];
        int parts = 0;
        for (int s = 0; s < w * w; s++) {
            if (piece[s] != 0 || ground[s] < least) continue;
            int count = 0;
            queue[count++] = s;
            piece[s] = ++parts;
            for (int k = 0; k < count; k++) for (int q = 0; q < 4; q++) {
                int b = SeaCaves.beside(queue[k], q, w);
                if (b < 0 || piece[b] != 0 || ground[b] < least) continue;
                piece[b] = parts;
                queue[count++] = b;
            }
        }
        return piece;
    }

    private static boolean roofed(int r) { return r != SeaCaves.NONE && r != SeaCaves.OPEN; }

    private static double sq(double v) { return v * v; }

    /** Whether one can swim from the sea at one end through to the sea at the other. */
    private boolean through(Line l, int[] roof, int x0, int z0, int n) {
        boolean[] seen = new boolean[n * n];
        int[] queue = new int[n * n];
        int count = 0, e = l.x.length - 1;
        for (int k = 0; k <= e && count == 0; k++) { // the first cut column from the near end
            int i = ((int) Math.round(l.z[k]) - z0) * n + (int) Math.round(l.x[k]) - x0;
            if (roof[i] != SeaCaves.NONE) { seen[i] = true; queue[count++] = i; }
        }
        for (int k = 0; k < count; k++) for (int q = 0; q < 4; q++) {
            int b = SeaCaves.beside(queue[k], q, n);
            if (b < 0 || seen[b]) continue;
            int x = x0 + b % n, z = z0 + b / n;
            if (roof[b] == SeaCaves.NONE && in.top(x, z) != 0) continue;
            off(l, x, z);
            if (roof[b] == SeaCaves.NONE) { if (along > 0.6) return true; continue; }
            seen[b] = true;
            queue[count++] = b;
        }
        return false;
    }

    /** The stack at a place, or null when the channel cuts off nothing, or more than a stack. */
    SeaCaves.Cave stack(WaveWear.Wear w) {
        Line l = line(w);
        if (l == null) return null;
        double half = half(w) + 0.8; // the fallen roof took some of the sides with it
        int e = l.x.length - 1, n = 2 * TIP + 1, x0 = (int) Math.round((l.x[0] + l.x[e]) / 2) - TIP, z0 = (int) Math.round((l.z[0] + l.z[e]) / 2) - TIP;
        int[] tops = new int[n * n], part = new int[n * n], queue = new int[n * n];
        double[] gap = new double[n * n];
        for (int i = 0; i < n * n; i++) {
            int x = x0 + i % n, z = z0 + i / n;
            tops[i] = in.top(x, z);
            double d = off(l, x, z);
            gap[i] = d > 20 ? d - half : d - wide(half, x, z);
        }
        // What the channel leaves in pieces: a piece that ends within the square and touches the channel is the stack; the largest if there are more.
        int parts = 0, best = 0, size = 0, land = 0, landSize = 0;
        for (int s = 0; s < n * n; s++) {
            if (part[s] != 0 || tops[s] == 0 || gap[s] < 0) continue;
            int count = 0;
            boolean edge = false, near = false;
            queue[count++] = s;
            part[s] = ++parts;
            for (int k = 0; k < count; k++) {
                near |= gap[queue[k]] < 1.5;
                for (int q = 0; q < 4; q++) {
                    int b = SeaCaves.beside(queue[k], q, n);
                    if (b < 0) { edge = true; continue; }
                    if (part[b] != 0 || tops[b] == 0 || gap[b] < 0) continue;
                    part[b] = parts;
                    queue[count++] = b;
                }
            }
            if (!near) continue;
            if (edge) { land = parts; landSize = Integer.MAX_VALUE; }
            else if (count > size) {
                if (size > landSize) { land = best; landSize = size; }
                best = parts; size = count;
            } else if (count > landSize) { land = parts; landSize = count; }
        }
        if (land == 0 || best == 0) return null;
        if (landSize < size) best = land; // an islet cut in two: the smaller piece
        Simplex noise = in.rm.noise().rock;
        double steep = 2.6 + 1.4 * Grid.clamp((w.hard - 0.9) / 0.45, 0, 1);
        for (double eat = 2.4; ; eat /= 2) {
            int[] roof = new int[n * n], floor = new int[n * n];
            Arrays.fill(roof, SeaCaves.NONE);
            int stands = 0, high = 0;
            for (int i = 0; i < n * n; i++) {
                if (tops[i] == 0) continue;
                int x = x0 + i % n, z = z0 + i / n;
                double rough = 1.2 * noise.noise(x / 6.0, z / 6.0 - 77);
                int g = Math.min(tops[i], wall(gap[i] + rough * Grid.smoothstep(0, 2, gap[i]), steep, 3.4));
                if (part[i] == best) {
                    // The foot is worn off all round, so the sides stand steep out of the water.
                    double shore = shore(tops, i, n) - eat - rough;
                    g = Math.min(g, wall(shore, steep, 2.4));
                    if (g >= ColumnSampler.SEA_TOP) { stands++; high = Math.max(high, g - ColumnSampler.SEA_TOP); }
                } else if (g == tops[i]) continue;
                roof[i] = SeaCaves.OPEN;
                floor[i] = g;
            }
            if (stands >= STUMP && high >= (w.through < w.width ? 2 * STANDS : STANDS)) return trim(new SeaCaves.Cave(WaveWear.STACK, w.x, w.z, w.through, l.b - l.a, x0, z0, n, roof, floor));
            if (eat < 1) return null;
        }
    }

    /** Ground at a distance from the water's edge: {@code deep} under the sea, then a wall that gets steeper. */
    private static int wall(double d, double steep, double deep) {
        return ColumnSampler.SEA_TOP + (int) Math.floor(d <= 0 ? -deep : Math.min(300, -deep + d * steep + 0.05 * d * d));
    }

    /** Distance from a land column to the sea, up to 9 blocks. */
    private static double shore(int[] tops, int i, int n) {
        double best = 81;
        for (int dz = -8; dz <= 8; dz++) for (int dx = -8; dx <= 8; dx++) {
            int x = i % n + dx, z = i / n + dz, d = dx * dx + dz * dz;
            if (d < best && x >= 0 && z >= 0 && x < n && z < n && tops[z * n + x] == 0) best = d;
        }
        return Math.sqrt(best);
    }

    /** Only the part of the square that is changed. */
    private static SeaCaves.Cave trim(SeaCaves.Cave v) {
        int n = v.n(), x0 = n, z0 = n, x1 = 0, z1 = 0;
        for (int i = 0; i < n * n; i++) if (v.roof()[i] != SeaCaves.NONE) { x0 = Math.min(x0, i % n); x1 = Math.max(x1, i % n); z0 = Math.min(z0, i / n); z1 = Math.max(z1, i / n); }
        int m = Math.max(x1 - x0, z1 - z0) + 1;
        int[] roof = new int[m * m], floor = new int[m * m];
        Arrays.fill(roof, SeaCaves.NONE);
        for (int z = z0; z <= z1; z++) for (int x = x0; x <= x1; x++) { roof[(z - z0) * m + x - x0] = v.roof()[z * n + x]; floor[(z - z0) * m + x - x0] = v.floor()[z * n + x]; }
        return new SeaCaves.Cave(v.kind(), v.x(), v.z(), v.wear(), v.length(), v.x0() + x0, v.z0() + z0, m, roof, floor);
    }
}
