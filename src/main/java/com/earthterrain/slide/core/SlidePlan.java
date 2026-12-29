package com.earthterrain.slide.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * One slide worked out from start to end (G4.3.4): a film of how high the ground stands every half second while it runs, in whole blocks, and
 * where it lies in the end. The heights of the end add up to exactly 0. Cells of {@code cell} x {@code cell} blocks, only the part of the land the slide touches.
 */
public final class SlidePlan {
    /** Seconds between two pictures. */
    public static final double FRAME = 0.5;
    /** Mud thinner than this (blocks) is not seen, and slower than this (blocks a second) it counts as lying still. */
    static final double SEEN = 0.5, MOVES = 1;

    /**
     * The cells that changed since the picture before: which, how many blocks higher the ground stands than before the slide, half blocks of
     * mud on it, and how it moves: speed (blocks a second, 0 to 31) in the upper bits, which way in the lower three (0 = east, 2 = south, ...).
     */
    public record Frame(int[] cells, byte[] level, byte[] mud, byte[] motion) {}

    /** Lowest corner (blocks), blocks per cell, cells along x and z. */
    public final int x0, z0, cell, w, h;
    /** Blocks by which each cell ends up higher. */
    public final byte[] end;
    /** Cells over which mud ever ran, and those where the slide broke off. */
    public final boolean[] touched, source;
    public final List<Frame> film;
    /** Blocks that broke off and that were picked up; whether it reached the edge of the grid it was worked out on. */
    public final double broke, picked;
    public final boolean atEdge;

    private SlidePlan(MudRun r, List<Frame> frames, boolean[] seen, boolean[] from) {
        int n = r.n, i0 = n, j0 = n, i1 = -1, j1 = -1;
        int[] change = r.change();
        for (int c = 0; c < n * n; c++) {
            if (!seen[c] && change[c] == 0) continue;
            i0 = Math.min(i0, c % n); i1 = Math.max(i1, c % n);
            j0 = Math.min(j0, c / n); j1 = Math.max(j1, c / n);
        }
        if (i1 < 0) i0 = j0 = 0;
        cell = r.cell;
        x0 = r.x0 + i0 * cell;
        z0 = r.z0 + j0 * cell;
        w = i1 - i0 + 1 > 0 ? i1 - i0 + 1 : 0;
        h = j1 - j0 + 1 > 0 ? j1 - j0 + 1 : 0;
        end = new byte[w * h];
        touched = new boolean[w * h];
        source = new boolean[w * h];
        for (int c = 0; c < w * h; c++) {
            int o = (j0 + c / w) * n + i0 + c % w;
            end[c] = level(change[o]);
            touched[c] = seen[o];
            source[c] = from[o];
        }
        film = new ArrayList<>(frames.size());
        for (Frame f : frames) {
            int[] cells = new int[f.cells.length];
            for (int k = 0; k < cells.length; k++) cells[k] = (f.cells[k] / n - j0) * w + f.cells[k] % n - i0;
            film.add(new Frame(cells, f.level, f.mud, f.motion));
        }
        broke = r.broke();
        picked = r.picked();
        atEdge = r.atEdge();
    }

    /** No slide is anywhere near so deep; a column that were would only lose the rest to the balance the writer keeps. */
    private static byte level(int blocks) {
        return (byte) Math.max(-120, Math.min(120, blocks));
    }

    /** Lets a slide run over the land. {@code side}: blocks along the grid's side. */
    public static SlidePlan of(Slides.Slide s, MudRun.Land land, int side, int cell) {
        MudRun r = new MudRun(s, land, side, cell);
        int n2 = r.n * r.n;
        byte[] level = new byte[n2], mud = new byte[n2], motion = new byte[n2];
        boolean[] seen = new boolean[n2], from = new boolean[n2];
        for (int c = 0; c < n2; c++) from[c] = r.mud[c] > 0;
        List<Frame> film = new ArrayList<>();
        int[] cells = new int[n2];
        for (int f = 1; !r.still(); f++) {
            while (!r.still() && r.seconds() < f * FRAME) r.step();
            int k = 0;
            for (int c = 0; c < n2; c++) {
                if (r.mud[c] == 0 && mud[c] == 0 && level[c] == 0) continue;
                double up = (r.ground[c] + r.mud[c] - r.before[c]) / (double) MudRun.UNIT, deep = r.mud[c] / (double) MudRun.UNIT;
                // A height counts as changed only well past the half, so that ripples cost no blocks.
                byte l = Math.abs(up - level[c]) > 0.7 ? level((int) Math.round(up)) : level[c];
                byte m = (byte) Math.min(127, (int) (deep * 2 + 0.01)), v = 0;
                if (deep >= SEEN) {
                    float vx = Math.abs(r.u[c]) > Math.abs(r.u[c + 1]) ? r.u[c] : r.u[c + 1], vz = Math.abs(r.v[c]) > Math.abs(r.v[c + r.n]) ? r.v[c] : r.v[c + r.n];
                    int speed = (int) Math.min(31, Math.hypot(vx, vz));
                    if (speed >= MOVES) v = (byte) (speed << 3 | (int) Math.round(Math.atan2(vz, vx) / (Math.PI / 4)) & 7);
                    seen[c] = true;
                }
                if (l == level[c] && m == mud[c] && v == motion[c]) continue;
                level[c] = l; mud[c] = m; motion[c] = v;
                cells[k++] = c;
                if (l != 0) seen[c] = true;
            }
            int[] at = Arrays.copyOf(cells, k);
            byte[] l = new byte[k], m = new byte[k], v = new byte[k];
            for (int q = 0; q < k; q++) { l[q] = level[at[q]]; m[q] = mud[at[q]]; v[q] = motion[at[q]]; seen[at[q]] = true; }
            film.add(new Frame(at, l, m, v));
        }
        return new SlidePlan(r, film, seen, from);
    }

    /** Speed (blocks a second) and direction of a motion byte. */
    public static int speed(byte motion) {
        return (motion & 255) >> 3;
    }

    public static double wayX(byte motion) {
        return Math.cos((motion & 7) * Math.PI / 4);
    }

    public static double wayZ(byte motion) {
        return Math.sin((motion & 7) * Math.PI / 4);
    }

    /** Seconds from the breaking off until all lies still. */
    public double seconds() {
        return film.size() * FRAME;
    }
}
