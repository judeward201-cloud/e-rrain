package com.earthterrain.gen.core;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/**
 * The air over the world ({@link ClimateModel}), the same for every region (G1.4.12). Each region used to work out its own from its own
 * eroded ground and lakes, with the ground before erosion around it: two neighbours fed the model different ground and water on both sides of
 * their border, and it ran out at different places, so they disagreed by up to 0.25 (12 C) there. Now the air of a tile, as large as a region,
 * depends only on the ground before erosion, and the tiles are blended across their borders. A region reads the blend, so
 * where two regions overlap they read the same numbers.
 */
final class AirTiles {
    /** Blocks per cell, and how far past its tile a tile's air is worked out. */
    static final int CELL = 64, HALO = 6016;
    /** Tiles blend this far each side of their border. */
    static final int BLEND = 1024;
    /** A tile's air is kept this many cells past its border: the blend and one cell to read between. */
    private static final int KEEP = BLEND / CELL + 1;

    private final WorldNoise wn;
    private final GenSettings s;
    /** Cells per tile side. */
    private final int side;
    /** Finished tiles; a region needs 3x3 of the air and up to 5x5 of the ground, so neighbours made after it find most of theirs. */
    private final Cache<float[]> ground = new Cache<>(128);
    private final Cache<float[][]> air = new Cache<>(40);
    /** {@link ClimateModel#sky} of a tile: a new tile's air reads 3x3 of them, and most are its neighbours' too. */
    private final Cache<float[][]> sky = new Cache<>(40);
    /** Distance of the {@link #points}, and points per side of the squares they are kept in: small ones, or a world's first region pays for far too many. */
    static final int POINT = 128, SQUARE = 16;
    /** A region reads up to 8x8 squares, of 1 KB each. */
    private final Cache<float[]> points = new Cache<>(1024);

    AirTiles(WorldNoise wn, GenSettings s) {
        this.wn = wn;
        this.s = s;
        side = s.regionSize() / CELL;
    }

    /** Fills the region's air maps: sun, sea-level temperature, pressure, wind and {@link RegionMaps#airRain}. */
    void fill(RegionMaps m) {
        // The cells whose centres lie around the region's own cells.
        final int i0 = Math.floorDiv(2 * m.originX + m.cellSize - CELL, 2 * CELL), j0 = Math.floorDiv(2 * m.originZ + m.cellSize - CELL, 2 * CELL);
        final int g = Math.floorDiv(2 * m.originX + (2 * m.n - 1) * m.cellSize - CELL, 2 * CELL) + 2 - i0;
        float[][] at = new float[7][g * g];
        float[][][] tiles = new float[9][][];
        for (int cj = 0; cj < g; cj++) for (int ci = 0; ci < g; ci++) {
            int gi = i0 + ci, gj = j0 + cj, tx = first(gi), tz = first(gj);
            double wx = share(gi, tx), wz = share(gj, tz);
            // Always in the same order, so that every region gets the same sum to the last bit.
            for (int k = 0; k < 4; k++) {
                int x = tx + (k & 1), z = tz + (k >> 1);
                double w = ((k & 1) == 0 ? wx : 1 - wx) * (k >> 1 == 0 ? wz : 1 - wz);
                if (w <= 0) continue;
                int t = (z - m.rz + 1) * 3 + x - m.rx + 1;
                if (tiles[t] == null) tiles[t] = tile(x, z);
                int o = (gj - z * side + KEEP) * (side + 2 * KEEP) + gi - x * side + KEEP;
                for (int q = 0; q < at.length; q++) at[q][cj * g + ci] += (float) (w * tiles[t][q][o]);
            }
        }
        m.airRain = new float[m.n * m.n];
        float[][] to = {m.tsl, m.sun, m.pressure, m.windU, m.windV, m.windSpeed, m.airRain};
        for (int j = 0; j < m.n; j++) for (int i = 0; i < m.n; i++) {
            double x = (m.originX + (i + 0.5) * m.cellSize) / CELL - 0.5 - i0, z = (m.originZ + (j + 0.5) * m.cellSize) / CELL - 0.5 - j0;
            int c = j * m.n + i, xi = (int) x, zi = (int) z;
            for (int q = 0; q < to.length; q++) to[q][c] = (float) Grid.between(at[q], g, zi * g + xi, x - xi, z - zi);
            double l = Math.hypot(m.windU[c], m.windV[c]);
            m.windU[c] = (float) (l > 1e-9 ? m.windU[c] / l : 1);
            m.windV[c] = (float) (l > 1e-9 ? m.windV[c] / l : 0);
        }
    }

    /** The first of the two tiles (along one axis) nearest to a cell. */
    private int first(int cell) {
        return Math.floorDiv(2 * cell + 1 - side, 2 * side);
    }

    /** How much of the first tile a cell takes; the other takes the rest. */
    private double share(int cell, int first) {
        double past = (cell + 0.5 - (first + 1) * side) * CELL; // the border between the two
        return 1 - Grid.smoothstep(-BLEND, BLEND, past);
    }

    private float[][] tile(int tx, int tz) {
        return air.get(tx, tz, () -> {
            final int halo = HALO / CELL, g = side + 2 * halo, reach = Math.ceilDiv(halo, side);
            float[] h = new float[g * g];
            float[][] sky = new float[2][g * g];
            for (int z = -reach; z <= reach; z++) for (int x = -reach; x <= reach; x++) {
                float[] from = ground(tx + x, tz + z);
                float[][] above = sky(tx + x, tz + z);
                int i0 = Math.max(0, halo + x * side), i1 = Math.min(g, halo + (x + 1) * side);
                for (int j = Math.max(0, halo + z * side); j < Math.min(g, halo + (z + 1) * side); j++) {
                    int at = (j - halo - z * side) * side + i0 - halo - x * side;
                    System.arraycopy(from, at, h, j * g + i0, i1 - i0);
                    for (int q = 0; q < 2; q++) System.arraycopy(above[q], at, sky[q], j * g + i0, i1 - i0);
                }
            }
            boolean[] water = new boolean[g * g];
            for (int c = 0; c < h.length; c++) water[c] = h[c] <= 0;
            float[][] all = ClimateModel.solve(s, wn, g, CELL, sky, h, water, true).fields();
            int k = side + 2 * KEEP;
            float[][] out = new float[all.length][k * k];
            for (int q = 0; q < all.length; q++) for (int j = 0; j < k; j++) System.arraycopy(all[q], (j + halo - KEEP) * g + halo - KEEP, out[q], j * k, k);
            return out;
        });
    }

    private float[][] sky(int tx, int tz) {
        return sky.get(tx, tz, () -> ClimateModel.sky(s, wn, side, CELL, tx * side * (double) CELL, tz * side * (double) CELL));
    }

    /** Ground before erosion on a square of g x g cells from cell (i0, j0) on, read from the tiles. */
    float[] ground(int i0, int j0, int g) {
        float[] h = new float[g * g];
        for (int z = Math.floorDiv(j0, side); z * side < j0 + g; z++) for (int x = Math.floorDiv(i0, side); x * side < i0 + g; x++) {
            float[] from = ground(x, z);
            int a = Math.max(i0, x * side), b = Math.min(i0 + g, (x + 1) * side);
            for (int j = Math.max(j0, z * side); j < Math.min(j0 + g, (z + 1) * side); j++) System.arraycopy(from, (j - z * side) * side + a - x * side, h, (j - j0) * g + a - i0, b - a);
        }
        return h;
    }

    /** Ground before erosion at k x k points {@link #POINT} blocks apart from point (i0, j0) on; block = point * POINT. */
    float[] points(int i0, int j0, int k) {
        int x0 = Math.floorDiv(i0, SQUARE), z0 = Math.floorDiv(j0, SQUARE), w = Math.floorDiv(i0 + k - 1, SQUARE) - x0 + 1, d = Math.floorDiv(j0 + k - 1, SQUARE) - z0 + 1;
        float[] h = new float[k * k];
        Helpers.rows(w * d, q -> { // the squares fill parts of h that don't overlap
            int x = x0 + q % w, z = z0 + q / w;
            float[] from = points(x, z);
            int a = Math.max(i0, x * SQUARE), b = Math.min(i0 + k, (x + 1) * SQUARE);
            for (int j = Math.max(j0, z * SQUARE); j < Math.min(j0 + k, (z + 1) * SQUARE); j++) System.arraycopy(from, (j - z * SQUARE) * SQUARE + a - x * SQUARE, h, (j - j0) * k + a - i0, b - a);
        });
        return h;
    }

    private float[] points(int sx, int sz) {
        return points.get(sx, sz, () -> {
            float[] h = new float[SQUARE * SQUARE];
            for (int j = 0; j < SQUARE; j++) for (int i = 0; i < SQUARE; i++) {
                h[j * SQUARE + i] = (float) Terrain.heightAt(wn, s, (sx * SQUARE + i) * (double) POINT, (sz * SQUARE + j) * (double) POINT, 0);
            }
            return h;
        });
    }

    /** Ground before erosion at the cell centres of a tile. */
    private float[] ground(int tx, int tz) {
        return ground.get(tx, tz, () -> {
            float[] h = new float[side * side];
            Helpers.rows(side, j -> {
                for (int i = 0; i < side; i++) h[j * side + i] = (float) Terrain.heightAt(wn, s, (tx * side + i + 0.5) * CELL, (tz * side + j + 0.5) * CELL, 0);
            });
            return h;
        });
    }

    /** The last tiles asked for. A tile is worked out once, by the first thread that wants it; others wait for it. */
    private static final class Cache<T> {
        private final Map<Long, CompletableFuture<T>> kept;

        Cache(int most) {
            kept = new LinkedHashMap<>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<Long, CompletableFuture<T>> e) {
                    return size() > most;
                }
            };
        }

        T get(int tx, int tz, Supplier<T> make) {
            long key = (long) tx << 32 ^ tz & 0xFFFFFFFFL;
            CompletableFuture<T> mine = new CompletableFuture<>(), f;
            synchronized (kept) {
                f = kept.putIfAbsent(key, mine);
            }
            if (f != null) return f.join();
            try {
                mine.complete(make.get());
            } catch (Throwable t) {
                synchronized (kept) {
                    kept.remove(key, mine);
                }
                mine.completeExceptionally(t);
                throw t;
            }
            return mine.join();
        }
    }
}
