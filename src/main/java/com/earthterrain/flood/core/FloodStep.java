package com.earthterrain.flood.core;

import java.util.Arrays;

/**
 * Works out one step of one tile. It copies the tile with a rim of its neighbours and works out the flows on the rim again, so no tile
 * waits for another and the result is the same in any order and on any number of threads. One object per thread.
 */
final class FloodStep {
    private static final int N = FloodSim.TILE, P = 3, W = N + 2 * P;
    private static final int WALL = 1 << 30;
    private static final float G = 9.81f;
    /** Slow water loses its last speed at this rate a second, so that a lake comes to rest; no matter from about 0.5 blocks a second. */
    private static final float CREEP = 0.05f, CREEP_SPEED2 = 0.01f;

    /** h^(-4/3) by the top bits of h: Math.cbrt and Math.pow may differ from one machine to another, StrictMath is slow. */
    private static final int SHIFT = 17;
    private static final float[] DRAG = new float[(Float.floatToRawIntBits(8192f) >>> SHIFT) + 1];
    static {
        for (int i = 0; i < DRAG.length; i++) {
            double h = Math.max(1e-4, Float.intBitsToFloat((i << SHIFT) + (1 << SHIFT - 1)));
            DRAG[i] = (float) (1 / (h * StrictMath.cbrt(h)));
        }
    }

    /** Whether a row (rim included) has water: nothing happens elsewhere. */
    private final boolean[] wetRow = new boolean[W];
    /** Depth of the river under the flood, all 0 when {@link #rivers} is false. */
    private final int[] d = new int[W * W];
    private boolean rivers;
    private final int[] z = new int[W * W], h = new int[W * W], mx = new int[W * W], mz = new int[W * W];
    private final float[] u = new float[W * W], v = new float[W * W];
    private final float[] un = new float[W * W], vn = new float[W * W];
    private final int[] nx = new int[W * W], nz = new int[W * W];
    private final int[] out = new int[W * W];
    /** Most water through a face in a step (950 blocks deep): what four faces take from a cell still fits an int. */
    private static final float MOST = 5e8f;

    private float dt, perCell, push, mass, rough, keep;

    /** @param near the 3 x 3 tiles round this one, row by row; those that take no part in the step are null */
    void run(FloodTile[] near, float dt, float lastDt, float cell, float manning) {
        this.dt = dt;
        perCell = dt / cell;
        push = G * dt / cell * (float) FloodSim.UNIT;
        // Extra inertia where waves are too fast for the step (over 0.63 cells in still water): they are slowed to that instead of blowing up.
        mass = 2.5f * G * dt * dt / (cell * cell) * (float) FloodSim.UNIT;
        rough = G * manning * manning * dt;
        keep = dt / lastDt;
        load(near);
        faces(1, W, u, v, mx, mz, un, nx, N + 1, N);
        faces(W, 1, v, u, mz, mx, vn, nz, N, N + 1);
        // No cell gives more than it has.
        boolean tooMuch = false;
        for (int j = -1; j <= N; j++) if (wetRow[j + P]) tooMuch |= leaves(at(-1, j), at(N, j), nx, nz, h, out);
        if (tooMuch) {
            limit(1, nx, un, N, N - 1);
            limit(W, nz, vn, N - 1, N);
        }
        store(near[4]);
    }

    private static int at(int i, int j) {
        return (j + P) * W + i + P;
    }

    private void load(FloodTile[] near) {
        rivers = false;
        for (FloodTile t : near) rivers |= t != null && t.river != null;
        for (int b = 0; b < 9; b++) {
            FloodTile t = near[b];
            int bi = b % 3, bj = b / 3;
            int i0 = bi == 0 ? N - P : 0, i1 = bi == 2 ? P : N, j0 = bj == 0 ? N - P : 0, j1 = bj == 2 ? P : N;
            for (int j = j0; j < j1; j++) {
                int d = at((bi - 1) * N + i0, (bj - 1) * N + j), s = j * N + i0, len = i1 - i0;
                if (t == null) {
                    Arrays.fill(z, d, d + len, WALL);
                    Arrays.fill(h, d, d + len, 0);
                    Arrays.fill(u, d, d + len, 0);
                    Arrays.fill(v, d, d + len, 0);
                    Arrays.fill(mx, d, d + len, 0);
                    Arrays.fill(mz, d, d + len, 0);
                    if (rivers) Arrays.fill(this.d, d, d + len, 0);
                } else {
                    System.arraycopy(t.ground, s, z, d, len);
                    System.arraycopy(t.water, s, h, d, len);
                    System.arraycopy(t.now.u, s, u, d, len);
                    System.arraycopy(t.now.v, s, v, d, len);
                    System.arraycopy(t.now.moveX, s, mx, d, len);
                    System.arraycopy(t.now.moveZ, s, mz, d, len);
                    if (rivers && t.river != null) System.arraycopy(t.river, s, this.d, d, len);
                    else if (rivers) Arrays.fill(this.d, d, d + len, 0);
                }
            }
        }
        for (int j = 0; j < W; j++) {
            int k = j * W, e = k + W;
            while (k < e && h[k] == 0) k++;
            wetRow[j] = k < e;
        }
    }

    /**
     * New speed and moved water for the faces across one direction; written for east-west (a = 1 along the flow, b = W across it).
     * The shallow-water equations on staggered faces, with the momentum the water carries along (Stelling and Duinmeijer 2003).
     * Friction is taken at the new speed, so no step is too large for it.
     * On a river the flood is no thin sheet that rubs over the ground: friction is that of the whole depth, and the river below speeds up too.
     * What a cell gives away is still only flood water.
     */
    private void faces(int a, int b, float[] u, float[] v, int[] mu, int[] mv, float[] uNew, int[] move, int iEnd, int jEnd) {
        for (int j = -1; j <= jEnd; j += ROWS) {
            int end = Math.min(jEnd, j + ROWS - 1), k = at(-1, j), n = at(iEnd, end) - k + 1;
            boolean any = false;
            for (int row = a == 1 ? j : j - 1; row <= end; row++) any |= wetRow[row + P];
            if (any) {
                strip(k, n, a, b, u, v, mu, mv, uNew, move);
            } else {
                Arrays.fill(uNew, k, k + n, 0);
                Arrays.fill(move, k, k + n, 0);
            }
        }
    }

    // A few rows at a time, in short loops over arrays that all start at the same face: the compiler turns those into vector instructions,
    // and this is where nine tenths of a flood's time go. What they work out for dry and closed faces is nonsense, and finish leaves it out.
    private static final int ROWS = 8, ROOM = ROWS * W;
    private final int[] i1 = new int[ROOM], i2 = new int[ROOM], i3 = new int[ROOM], i4 = new int[ROOM];
    private final float[] f1 = new float[ROOM], f2 = new float[ROOM], f3 = new float[ROOM], f4 = new float[ROOM], f5 = new float[ROOM];
    /** Water levels of both sides over the higher ground, the higher of them, and by how much the water falls. */
    private final int[] left = new int[ROOM], right = new int[ROOM], over = new int[ROOM], drop = new int[ROOM];
    /** Mean depth; what of the river counts as moving with the flood; depth for the friction; water that comes in and the speed it brings. */
    private final float[] mean = new float[ROOM], more = new float[ROOM], depth = new float[ROOM], comes = new float[ROOM], brings = new float[ROOM];
    private final float[] fast = new float[ROOM], drag = new float[ROOM], speed = new float[ROOM];

    /** The n faces from k on. */
    private void strip(int k, int n, int a, int b, float[] u, float[] v, int[] mu, int[] mv, float[] uNew, int[] move) {
        System.arraycopy(z, k - a, i1, 0, n);
        System.arraycopy(z, k, i2, 0, n);
        System.arraycopy(h, k - a, i3, 0, n);
        System.arraycopy(h, k, i4, 0, n);
        levels(n, i1, i2, i3, i4, left, right, over, drop);
        depths(n, i3, i4, over, mean, depth);
        if (rivers) {
            System.arraycopy(d, k - a, i1, 0, n);
            System.arraycopy(d, k, i2, 0, n);
            river(n, i1, i2, over, more, depth);
        } else {
            Arrays.fill(more, 0, n, 0);
        }

        Arrays.fill(comes, 0, n, 0);
        Arrays.fill(brings, 0, n, 0);
        System.arraycopy(mu, k - a, i1, 0, n);
        System.arraycopy(mu, k, i2, 0, n);
        System.arraycopy(u, k - a, f1, 0, n);
        from(n, i1, i2, f1, comes, brings);
        System.arraycopy(mu, k + a, i1, 0, n);
        System.arraycopy(u, k + a, f1, 0, n);
        back(n, i2, i1, f1, comes, brings);
        System.arraycopy(mv, k - a, i1, 0, n);
        System.arraycopy(mv, k, i2, 0, n);
        System.arraycopy(u, k - b, f1, 0, n);
        from(n, i1, i2, f1, comes, brings);
        System.arraycopy(mv, k - a + b, i1, 0, n);
        System.arraycopy(mv, k + b, i2, 0, n);
        System.arraycopy(u, k + b, f1, 0, n);
        back(n, i1, i2, f1, comes, brings);

        System.arraycopy(u, k, f1, 0, n);
        System.arraycopy(v, k - a, f2, 0, n);
        System.arraycopy(v, k, f3, 0, n);
        System.arraycopy(v, k - a + b, f4, 0, n);
        System.arraycopy(v, k + b, f5, 0, n);
        speeds(n, f1, f2, f3, f4, f5, perCell, drag, fast);
        for (int i = 0; i < n; i++) depth[i] = DRAG[Float.floatToRawIntBits(Math.max(0, depth[i])) >>> SHIFT];
        solve(n, f1);
        finish(n, k, uNew, move);
    }

    private static void levels(int n, int[] zl, int[] zr, int[] hl, int[] hr, int[] left, int[] right, int[] over, int[] drop) {
        for (int i = 0; i < n; i++) {
            int sill = Math.max(zl[i], zr[i]);
            left[i] = zl[i] + hl[i] - sill;
            right[i] = zr[i] + hr[i] - sill;
        }
        for (int i = 0; i < n; i++) over[i] = Math.max(left[i], right[i]);
        // Over a sill the water falls freely: the level behind it no longer matters.
        for (int i = 0; i < n; i++) drop[i] = Math.max(left[i], 0) - Math.max(right[i], 0);
    }

    private static void depths(int n, int[] hl, int[] hr, int[] over, float[] mean, float[] depth) {
        for (int i = 0; i < n; i++) mean[i] = Math.max(1, 0.5f * ((float) hl[i] + hr[i])); // never 0: a NaN is slow to turn into a whole number
        for (int i = 0; i < n; i++) depth[i] = over[i] * (float) FloodSim.UNIT;
    }

    private static void river(int n, int[] dl, int[] dr, int[] over, float[] more, float[] depth) {
        for (int i = 0; i < n; i++) {
            float under = Math.min(dl[i], dr[i]), o = Math.max(1, over[i]);
            // What a river carries more than usual: v (over + under) - v0 under, with v and v0 by Manning, comes to v (over + more).
            more[i] = 2 / 3f * o * (under / (under + o));
            depth[i] = (o + under) * (float) FloodSim.UNIT;
        }
    }

    /** Water that comes in with the flow (from the left or above), and the speed it brings. */
    private static void from(int n, int[] m1, int[] m2, float[] u, float[] comes, float[] brings) {
        for (int i = 0; i < n; i++) {
            float c = Math.max(0, 0.5f * ((float) m1[i] + m2[i]));
            comes[i] += c;
            brings[i] += c * u[i];
        }
    }

    /** The same against it (from the right or below). */
    private static void back(int n, int[] m1, int[] m2, float[] u, float[] comes, float[] brings) {
        for (int i = 0; i < n; i++) {
            float c = Math.min(0, 0.5f * ((float) m1[i] + m2[i]));
            comes[i] -= c;
            brings[i] -= c * u[i];
        }
    }

    /** The speed for the friction and the creep, and the share of a cell that is left to waves (less where the water itself runs fast). */
    private static void speeds(int n, float[] u, float[] v1, float[] v2, float[] v3, float[] v4, float perCell, float[] sp2, float[] room) {
        for (int i = 0; i < n; i++) {
            float side = 0.25f * (v1[i] + v2[i] + v3[i] + v4[i]);
            sp2[i] = u[i] * u[i] + side * side;
            room[i] = 1 - Math.min(0.75f, (Math.abs(u[i]) + Math.abs(side)) * perCell);
        }
    }

    private void solve(int n, float[] old) {
        float dt = this.dt, mass = this.mass, rough = this.rough, keep = this.keep, push = this.push;
        float[] mean = this.mean, more = this.more, table = depth, comes = this.comes, brings = this.brings, sp2 = drag, room = fast, speed = this.speed;
        int[] over = this.over, drop = this.drop;
        for (int i = 0; i < n; i++) {
            float share = keep / (mean[i] + more[i]); // the mean depth, not the one over the sill: only so momentum adds up
            comes[i] *= share;
            brings[i] *= share;
        }
        for (int i = 0; i < n; i++) sp2[i] = rough * (float) Math.sqrt(sp2[i]) * table[i] + dt * CREEP * CREEP_SPEED2 / (CREEP_SPEED2 + sp2[i]);
        for (int i = 0; i < n; i++) room[i] = Math.max(1, mass * (over[i] + more[i]) / (room[i] * room[i]));
        for (int i = 0; i < n; i++) {
            // What comes in dilutes the old speed. Taken at the old speed it keeps momentum exactly (else a dam break's front lags);
            // only what is more than the step can bear is taken at the new one.
            float in = room[i], s = comes[i], exact = Math.min(s, in);
            speed[i] = ((in - exact) * old[i] + brings[i] + push * drop[i]) / (in + s - exact + sp2[i]);
        }
    }

    private void finish(int n, int k, float[] uNew, int[] move) {
        moves(n, speed, perCell, left, right, more, f2, i1);
        for (int i = 0; i < n; i++) {
            float s = speed[i];
            int bits = Float.floatToRawIntBits(s), deep = s > 0 ? left[i] : right[i];
            // All ones where the face is open, else 0; no branches, which would be guessed wrong half the time.
            // Dying speeds count as none: they would become denormal numbers, which are very slow to compute with.
            int open = (FloodSim.FILM - over[i] & -deep & SLOWEST - (bits & 0x7fffffff) - 1) >> 31;
            uNew[k + i] = Float.intBitsToFloat(bits & open);
            move[k + i] = i1[i] & open;
        }
    }

    private static final int SLOWEST = Float.floatToRawIntBits(1e-6f);

    private static void moves(int n, float[] speed, float perCell, int[] left, int[] right, float[] more, float[] go, int[] move) {
        for (int i = 0; i < n; i++) go[i] = Math.max(0, speed[i]) * perCell * (left[i] + more[i]) + Math.min(0, speed[i]) * perCell * (right[i] + more[i]);
        for (int i = 0; i < n; i++) go[i] = Math.max(-MOST, Math.min(MOST, go[i]));
        for (int i = 0; i < n; i++) move[i] = (int) go[i];
    }

    /** What the cells from k to e give away; whether one gives more than it has. */
    private static boolean leaves(int k, int e, int[] nx, int[] nz, int[] h, int[] out) {
        for (int i = k; i <= e; i++) out[i] = Math.max(0, -nx[i]) + Math.max(0, nx[i + 1]) + Math.max(0, -nz[i]) + Math.max(0, nz[i + W]);
        int most = 0;
        for (int i = k; i <= e; i++) most = Math.max(most, out[i] - h[i]);
        return most > 0;
    }

    private void limit(int a, int[] move, float[] speed, int iEnd, int jEnd) {
        for (int j = 0; j <= jEnd; j++) for (int k = at(0, j), e = at(iEnd, j); k <= e; k++) {
            int m = move[k];
            if (m == 0) continue;
            int from = m > 0 ? k - a : k, o = out[from];
            if (o <= h[from]) continue;
            move[k] = (int) ((long) m * h[from] / o);
            speed[k] *= (float) ((double) h[from] / o);
        }
    }

    private void store(FloodTile t) {
        FloodTile.Flow f = t.next;
        int[] water = t.nextWater;
        boolean moved = false;
        int wet = 0;
        float need = 0;
        for (int j = 0; j < N; j++) {
            int k = at(0, j), q = j * N;
            System.arraycopy(un, k, f.u, q, N);
            System.arraycopy(vn, k, f.v, q, N);
            System.arraycopy(nx, k, f.moveX, q, N);
            System.arraycopy(nz, k, f.moveZ, q, N);
            if (!wetRow[j + P - 1] && !wetRow[j + P] && !wetRow[j + P + 1]) {
                Arrays.fill(water, q, q + N, 0);
                continue;
            }
            for (int i = 0; i < N; i++) wet |= water[q + i] = h[k + i] + nx[k + i] - nx[k + i + 1] + nz[k + i] - nz[k + i + W];
            for (int i = 0; i < N; i++) {
                float speed = Math.abs(un[k + i]) + Math.abs(vn[k + i]), rest = need - speed;
                if (rest < 0 || FloodTile.WAVE * water[q + i] > rest * rest) need = speed + FloodTile.wave(water[q + i]); // the root only where it counts
            }
            for (int i = 0; i < N && !moved; i++) moved = moves(un[k + i], nx[k + i]) || moves(vn[k + i], nz[k + i]);
        }
        for (int j = 0; j < N && !moved; j++) moved = moves(un[at(N, j)], nx[at(N, j)]) || moves(vn[at(j, N)], nz[at(j, N)]);
        t.moved = moved;
        t.wet = wet != 0;
        t.need = need;
    }

    private static boolean moves(float speed, int move) {
        return Math.abs(speed) > FloodSim.STILL_SPEED && Math.abs(move) > FloodSim.STILL_MOVE;
    }
}
