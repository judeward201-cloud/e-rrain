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

    private final int[] z = new int[W * W], h = new int[W * W], mx = new int[W * W], mz = new int[W * W];
    private final float[] u = new float[W * W], v = new float[W * W];
    private final float[] un = new float[W * W], vn = new float[W * W];
    private final int[] nx = new int[W * W], nz = new int[W * W];
    private final long[] out = new long[W * W];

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
        for (int j = -1; j <= N; j++) for (int i = -1, k = at(-1, j); i <= N; i++, k++) {
            out[k] = 0L + Math.max(0, -nx[k]) + Math.max(0, nx[k + 1]) + Math.max(0, -nz[k]) + Math.max(0, nz[k + W]);
        }
        limit(1, nx, un, N, N - 1);
        limit(W, nz, vn, N - 1, N);
        store(near[4]);
    }

    private static int at(int i, int j) {
        return (j + P) * W + i + P;
    }

    private void load(FloodTile[] near) {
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
                } else {
                    System.arraycopy(t.ground, s, z, d, len);
                    System.arraycopy(t.water, s, h, d, len);
                    System.arraycopy(t.now.u, s, u, d, len);
                    System.arraycopy(t.now.v, s, v, d, len);
                    System.arraycopy(t.now.moveX, s, mx, d, len);
                    System.arraycopy(t.now.moveZ, s, mz, d, len);
                }
            }
        }
    }

    /**
     * New speed and moved water for the faces across one direction; written for east-west (a = 1 along the flow, b = W across it).
     * The shallow-water equations on staggered faces, with the momentum the water carries along (Stelling and Duinmeijer 2003).
     * Friction is taken at the new speed, so no step is too large for it.
     */
    private void faces(int a, int b, float[] u, float[] v, int[] mu, int[] mv, float[] uNew, int[] move, int iEnd, int jEnd) {
        for (int j = -1; j <= jEnd; j++) for (int i = -1, k = at(-1, j); i <= iEnd; i++, k++) {
            int l = k - a, hl = h[l], hr = h[k];
            uNew[k] = 0;
            move[k] = 0;
            if ((hl | hr) == 0) continue;
            int zl = z[l], zr = z[k], sill = Math.max(zl, zr), el = zl + hl, er = zr + hr;
            int over = Math.max(el, er) - sill;
            if (over <= FloodSim.FILM) continue;
            // Over a sill the water falls freely: the level behind it no longer matters.
            int drop = Math.max(el, sill) - Math.max(er, sill);

            float s = 0, m = 0; // water coming into the face's surroundings, and the speed it brings
            float c = 0.5f * ((float) mu[l] + mu[k]);
            if (c > 0) { s += c; m += c * u[l]; }
            c = 0.5f * ((float) mu[k] + mu[k + a]);
            if (c < 0) { s -= c; m -= c * u[k + a]; }
            c = 0.5f * ((float) mv[l] + mv[k]);
            if (c > 0) { s += c; m += c * u[k - b]; }
            c = 0.5f * ((float) mv[l + b] + mv[k + b]);
            if (c < 0) { s -= c; m -= c * u[k + b]; }
            float share = keep / (0.5f * ((float) hl + hr)); // the mean depth, not the one over the sill: only so momentum adds up
            s *= share;
            m *= share;

            float old = u[k], side = 0.25f * (v[l] + v[k] + v[l + b] + v[k + b]), sp2 = old * old + side * side;
            float depth = over * (float) FloodSim.UNIT;
            float drag = rough * (float) Math.sqrt(sp2) * DRAG[Float.floatToRawIntBits(depth) >>> SHIFT] + dt * CREEP * CREEP_SPEED2 / (CREEP_SPEED2 + sp2);
            float room = 1 - Math.min(0.75f, (Math.abs(old) + Math.abs(side)) * perCell); // less where the water itself runs fast
            float in = Math.max(1, mass * over / (room * room));
            // What comes in dilutes the old speed. Taken at the old speed it keeps momentum exactly (else a dam break's front lags);
            // only what is more than the step can bear is taken at the new one.
            float exact = Math.min(s, in);
            float speed = ((in - exact) * old + m + push * drop) / (in + s - exact + drag);
            if (Math.abs(speed) < 1e-6f) continue; // dying speeds would become denormal numbers, which are very slow to compute with
            int deep = (speed > 0 ? el : er) - sill;
            if (deep <= 0) continue;
            uNew[k] = speed;
            move[k] = (int) Math.max(-1e9f, Math.min(1e9f, speed * perCell * deep));
        }
    }

    private void limit(int a, int[] move, float[] speed, int iEnd, int jEnd) {
        for (int j = 0; j <= jEnd; j++) for (int i = 0, k = at(0, j); i <= iEnd; i++, k++) {
            int m = move[k];
            if (m == 0) continue;
            int from = m > 0 ? k - a : k;
            long o = out[from];
            if (o <= h[from]) continue;
            move[k] = (int) ((long) m * h[from] / o);
            speed[k] *= (float) ((double) h[from] / o);
        }
    }

    private void store(FloodTile t) {
        FloodTile.Flow f = t.next;
        boolean moved = false;
        float fastest = 0;
        int deepest = 0;
        for (int j = 0; j < N; j++) for (int i = 0, k = at(0, j), q = j * N; i < N; i++, k++, q++) {
            int w = h[k] + nx[k] - nx[k + 1] + nz[k] - nz[k + W];
            f.water[q] = w;
            f.u[q] = un[k];
            f.v[q] = vn[k];
            f.moveX[q] = nx[k];
            f.moveZ[q] = nz[k];
            deepest = Math.max(deepest, w);
            fastest = Math.max(fastest, Math.abs(un[k]) + Math.abs(vn[k]));
            moved |= moves(un[k], nx[k]) || moves(vn[k], nz[k]);
        }
        for (int j = 0; j < N && !moved; j++) moved = moves(un[at(N, j)], nx[at(N, j)]) || moves(vn[at(j, N)], nz[at(j, N)]);
        t.moved = moved;
        t.wet = deepest > 0;
        t.deepest = deepest;
        t.fastest = fastest;
    }

    private static boolean moves(float speed, int move) {
        return Math.abs(speed) > FloodSim.STILL_SPEED && Math.abs(move) > FloodSim.STILL_MOVE;
    }
}
