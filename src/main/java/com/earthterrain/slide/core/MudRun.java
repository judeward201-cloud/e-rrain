package com.earthterrain.slide.core;

import com.earthterrain.gen.core.Grid;
import java.util.Arrays;

/**
 * Where the ground of a slide goes (G4.3.2): it is lifted off its slope, runs over the real heights, picks up loose ground where it is fast and
 * comes to rest in lobes and fans. A thick, stiff flow on a grid of square cells: it only moves where its weight along the slope beats
 * friction and stiffness, and once moving keeps its speed. Blocks are never made or lost: heights and mud are counted in whole {@link #UNIT}s,
 * and {@link #change} gives whole blocks that add up to exactly nothing. The same slide always runs the same way.
 *
 * <p>It only says where the ground goes; it changes no block. Where the land is {@link Land#firm} (builds that must stay, rivers
 * and lakes) nothing breaks off and the mud stops as at a wall.
 */
public final class MudRun {
    /** The land, by column. */
    @FunctionalInterface
    public interface Land {
        /** Y of the highest natural ground block. */
        int height(int x, int z);

        /** Whether the ground of a column stays as it is and stops the mud. */
        default boolean firm(int x, int z) {
            return false;
        }
    }

    /** Parts of a block that heights are counted in. */
    static final int UNIT = 1 << 16;
    private static final double G = 9.81;
    /** Friction (as a slope) of dry rubble and of mud full of water; stiffness (stress over density, m2/s2) dry and wet: a coat this thin / 9.81 sticks. */
    static final double RUB_DRY = 0.36, RUB_WET = 0.07, STIFF_DRY = 0.6, STIFF_WET = 1.6;
    /** Drag that grows with speed squared: higher runs faster (m/s2). */
    static final double SMOOTH = 400;
    /** Fastest it gets (blocks a second), seconds per step, seconds after which it is stopped wherever it is. */
    static final double FASTEST = 28, LONGEST = 240;
    /** From this speed on it tears up loose ground, so many blocks deep a second for each block a second over it, and at most this deep. */
    static final double TEARS = 5, TEAR_RATE = 0.02, TEAR_DEEP = 1.5;
    /** All it picks up on its way is at most this share of what broke off. */
    static final double TEAR_MOST = 0.6;
    /** How high firm ground stands in the mud's way, blocks. */
    private static final int WALL = 100;
    /** Mud thinner than this (blocks) does not count as reaching a place. */
    static final double TRACE = 0.1;

    /** Lowest corner of the grid (blocks), blocks per cell, cells per side. */
    public final int x0, z0, cell, n;
    private final boolean[] firm;
    final int[] before, ground, mud;
    final float[] u, v;
    private final float[] un, vn;
    private final int[] qu, qv;
    private final float[] deepest, fastest;
    private final int[] torn;
    private final double rub, stiff;
    private double time, slow, most, thickest;
    private long broke, picked;
    private int lo0, lo1, hi0, hi1;
    private boolean edge, still;

    /**
     * @param side blocks along the grid's side
     * @param cell blocks per cell: 1, or 2 for large slides
     */
    public MudRun(Slides.Slide s, Land land, int side, int cell) {
        this.cell = cell;
        n = side / cell;
        double dx = 0, dz = 0;
        for (Slides.Cell c : s.cells()) { dx += c.slope().downX(); dz += c.slope().downZ(); }
        double len = Math.max(1e-9, Math.hypot(dx, dz));
        // Most of the grid lies downhill of the slide.
        x0 = Math.floorDiv((int) (s.x() + dx / len * side * 0.25 - side / 2.0), cell) * cell;
        z0 = Math.floorDiv((int) (s.z() + dz / len * side * 0.25 - side / 2.0), cell) * cell;
        int c2 = n * n;
        before = new int[c2]; ground = new int[c2]; mud = new int[c2]; torn = new int[c2];
        u = new float[c2]; v = new float[c2]; un = new float[c2]; vn = new float[c2]; qu = new int[c2]; qv = new int[c2];
        deepest = new float[c2]; fastest = new float[c2]; firm = new boolean[c2];
        for (int j = 0; j < n; j++) for (int i = 0; i < n; i++) {
            long sum = 0;
            boolean wall = false;
            for (int b = 0; b < cell; b++) for (int a = 0; a < cell; a++) {
                sum += land.height(x0 + i * cell + a, z0 + j * cell + b);
                wall |= land.firm(x0 + i * cell + a, z0 + j * cell + b);
            }
            firm[j * n + i] = wall;
            if (wall) sum += WALL * (long) (cell * cell);
            before[j * n + i] = ground[j * n + i] = (int) (sum * UNIT / (cell * cell));
        }
        rub = Grid.lerp(RUB_DRY, RUB_WET, Grid.smoothstep(0.3, 1, s.wet()));
        stiff = Grid.lerp(STIFF_DRY, STIFF_WET, Grid.smoothstep(0.3, 1, s.wet()));
        lo0 = lo1 = n;
        breakOff(s);
        still = broke == 0;
    }

    /** Lifts the slide off its slope: as thick as its cells say in the middle, running out to nothing at its edge. */
    private void breakOff(Slides.Slide s) {
        java.util.Map<Long, Double> thick = new java.util.HashMap<>();
        for (Slides.Cell c : s.cells()) thick.put((long) c.i() << 32 ^ c.j() & 0xFFFFFFFFL, c.slope().thick());
        int size = s.cellSize();
        for (int j = 0; j < n; j++) for (int i = 0; i < n; i++) {
            // Between the middles of the four cells around; a cell that holds counts as 0.
            double x = (x0 + (i + 0.5) * cell) / size - 0.5, z = (z0 + (j + 0.5) * cell) / size - 0.5;
            int ci = (int) Math.floor(x), cj = (int) Math.floor(z);
            double fx = x - ci, fz = z - cj, t = 0;
            for (int k = 0; k < 4; k++) {
                Double w = thick.get((long) (ci + (k & 1)) << 32 ^ (cj + (k >> 1)) & 0xFFFFFFFFL);
                if (w != null) t += w * ((k & 1) == 0 ? 1 - fx : fx) * (k >> 1 == 0 ? 1 - fz : fz);
            }
            int d = (int) (t * UNIT), c = j * n + i;
            if (t < 0.25 || firm[c]) continue;
            ground[c] -= d;
            mud[c] = d;
            broke += d;
            deepest[c] = (float) t;
            thickest = Math.max(thickest, t);
            grow(i, j);
        }
    }

    private void grow(int i, int j) {
        if (i < lo0) lo0 = i;
        if (j < lo1) lo1 = j;
        if (i > hi0) hi0 = i;
        if (j > hi1) hi1 = j;
        if (i < 2 || j < 2 || i > n - 3 || j > n - 3) edge = true;
    }

    /** Runs until everything lies still. */
    public MudRun run() {
        while (!still) step();
        return this;
    }

    /** One step; how long it is depends on the speed, so that mud moves less than half a cell. */
    public void step() {
        if (still) return;
        // Neither the mud nor a wave on it crosses half a cell in a step; near the end, when all is slow, steps get long.
        double dt = Math.min(0.1, 0.4 * cell / Math.min(FASTEST + 14, 1 + 1.2 * most + Math.sqrt(G * thickest)));
        int i0 = Math.max(1, lo0 - 1), i1 = Math.min(n - 2, hi0 + 1), j0 = Math.max(1, lo1 - 1), j1 = Math.min(n - 2, hi1 + 1);
        // u[c]: speed through the side between c - 1 and c; v[c]: between c - n and c.
        most = 0;
        for (int j = j0; j <= j1; j++) for (int i = i0; i <= i1; i++) {
            int c = j * n + i;
            un[c] = i == 1 ? 0 : side(c, 1, n, u, v, dt);
            vn[c] = j == 1 ? 0 : side(c, n, 1, v, u, dt);
            most = Math.max(most, Math.max(Math.abs(un[c]), Math.abs(vn[c])));
        }
        for (int j = j0; j <= j1; j++) for (int i = i0; i <= i1; i++) {
            int c = j * n + i;
            u[c] = un[c];
            v[c] = vn[c];
            qu[c] = flux(un[c], c, 1, dt);
            qv[c] = flux(vn[c], c, n, dt);
        }
        // No cell gives more than it has. All shares come from the depths before the step.
        for (int j = j0; j <= j1; j++) for (int i = i0; i <= i1; i++) {
            int c = j * n + i;
            long out = (long) Math.max(0, -qu[c]) + Math.max(0, -qv[c]) + (i < i1 ? Math.max(0, qu[c + 1]) : 0) + (j < j1 ? Math.max(0, qv[c + n]) : 0);
            if (out <= mud[c]) continue;
            double f = mud[c] / (double) out;
            if (qu[c] < 0) qu[c] = (int) (qu[c] * f);
            if (qv[c] < 0) qv[c] = (int) (qv[c] * f);
            if (i < i1 && qu[c + 1] > 0) qu[c + 1] = (int) (qu[c + 1] * f);
            if (j < j1 && qv[c + n] > 0) qv[c + n] = (int) (qv[c + n] * f);
        }
        for (int j = j0; j <= j1; j++) for (int i = i0; i <= i1; i++) {
            int c = j * n + i;
            if (qu[c] != 0) { mud[c - 1] -= qu[c]; mud[c] += qu[c]; }
            if (qv[c] != 0) { mud[c - n] -= qv[c]; mud[c] += qv[c]; }
        }
        thickest = 0;
        for (int j = j0; j <= j1; j++) for (int i = i0; i <= i1; i++) {
            int c = j * n + i;
            if (mud[c] == 0) continue;
            grow(i, j);
            float d = mud[c] / (float) UNIT;
            if (d < TRACE) continue;
            if (d > thickest) thickest = d;
            if (d > deepest[c]) deepest[c] = d;
            float sp = speed(c);
            if (sp > fastest[c]) fastest[c] = sp;
            tear(c, d, sp, dt);
        }
        time += dt;
        slow = most < 0.05 ? slow + dt : 0;
        still = most == 0 || slow > 2 || time >= LONGEST;
    }

    /** New speed through one side: pushed by the slope of the mud's surface, held back by friction. {@code a}: step across, b: step along the side. */
    private float side(int c, int a, int b, float[] s, float[] t, double dt) {
        int l = c - a, hl = ground[l] + mud[l], hr = ground[c] + mud[c];
        int open = Math.max(hl, hr) - Math.max(ground[l], ground[c]);
        if (open <= UNIT / 200 || mud[hl > hr ? l : c] == 0) return 0;
        double h = open / (double) UNIT, was = s[c];
        // Speed carried along with the flow, from upstream.
        double across = 0.25 * (t[c] + t[l] + t[c + b] + t[l + b]);
        was -= dt / cell * (was > 0 ? was * (was - s[c - a]) : was * (s[c + a] - was));
        was -= dt / cell * (across > 0 ? across * (s[c] - s[c - b]) : across * (s[c + b] - s[c]));
        // On ground steeper than 45 degrees it falls no faster than freely.
        double now = was - dt * G * Grid.clamp((hr - hl) / (double) UNIT / cell, -1, 1);
        double all = Math.hypot(now, across), share = all < 1e-9 ? 1 : Math.abs(now) / all;
        double hold = dt * (rub * G + stiff / h) * share;
        if (Math.abs(now) <= hold) return 0;
        now -= Math.signum(now) * hold;
        now /= 1 + dt * G * all / (SMOOTH * h);
        return (float) Grid.clamp(now, -FASTEST, FASTEST);
    }

    /** Units of depth that pass a side in a step. */
    private int flux(float s, int c, int a, double dt) {
        if (s == 0) return 0;
        int from = s > 0 ? c - a : c, open = Math.min(mud[from], Math.max(ground[c - a] + mud[c - a], ground[c] + mud[c]) - Math.max(ground[c - a], ground[c]));
        return open <= 0 ? 0 : (int) (s * dt / cell * open);
    }

    private float speed(int c) {
        return (float) Math.hypot(Math.abs(u[c]) > Math.abs(u[c + 1]) ? u[c] : u[c + 1], Math.abs(v[c]) > Math.abs(v[c + n]) ? v[c] : v[c + n]);
    }

    private void tear(int c, double d, double sp, double dt) {
        if (sp <= TEARS || d < 0.3 || picked >= TEAR_MOST * broke) return;
        int up = (int) Math.min(TEAR_RATE * (sp - TEARS) * dt * UNIT, TEAR_DEEP * UNIT - torn[c]);
        if (up <= 0) return;
        torn[c] += up;
        ground[c] -= up;
        mud[c] += up;
        picked += up;
    }

    /**
     * Whole blocks by which each column ends up higher (or lower), row by row for the whole grid; every column of a cell gets the same.
     * They add up to exactly 0: nothing is made or lost.
     */
    public int[] change() {
        int[] out = new int[n * n];
        long sum = 0;
        for (int c = 0; c < out.length; c++) {
            int d = ground[c] + mud[c] - before[c];
            out[c] = Math.floorDiv(d, UNIT);
            sum += out[c];
        }
        // Rounded down so far: the blocks left over go where the most of one is missing.
        int missing = (int) -sum;
        long[] order = new long[n * n];
        int k = 0;
        for (int c = 0; c < out.length; c++) {
            int part = Math.floorMod(ground[c] + mud[c] - before[c], UNIT);
            if (part > 0) order[k++] = (long) (UNIT - part) << 32 | c;
        }
        Arrays.sort(order, 0, k);
        for (int q = 0; q < missing; q++) out[(int) order[q]]++;
        return out;
    }

    /** Volume of all ground and mud against before, in units of a cell's depth: always 0. */
    long drift() {
        long d = 0;
        for (int c = 0; c < mud.length; c++) d += (long) ground[c] + mud[c] - before[c];
        return d;
    }

    /** Blocks that broke off, and that were picked up on the way. */
    public double broke() {
        return broke / (double) UNIT * cell * cell;
    }

    public double picked() {
        return picked / (double) UNIT * cell * cell;
    }

    public double seconds() {
        return time;
    }

    public boolean still() {
        return still;
    }

    /** Whether mud came to the edge of the grid, which stops it like a wall: ask again with a larger one. */
    public boolean atEdge() {
        return edge;
    }

    private int at(int x, int z) {
        int i = Math.floorDiv(x - x0, cell), j = Math.floorDiv(z - z0, cell);
        return i < 0 || j < 0 || i >= n || j >= n ? -1 : j * n + i;
    }

    /** Blocks of mud on a column now; the most there has been; the fastest it went (blocks a second). */
    public double depth(int x, int z) {
        int c = at(x, z);
        return c < 0 ? 0 : mud[c] / (double) UNIT;
    }

    public double deepest(int x, int z) {
        int c = at(x, z);
        return c < 0 ? 0 : deepest[c];
    }

    public double fastest(int x, int z) {
        int c = at(x, z);
        return c < 0 ? 0 : fastest[c];
    }
}
