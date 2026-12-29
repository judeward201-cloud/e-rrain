package com.earthterrain.gen.core;

import java.util.LinkedHashMap;
import java.util.Map;

/** The finished 2D maps of one region. Row-major, index = j * n + i (i along X, j along Z). Read-only once built. */
public final class RegionMaps {
    public final int rx, rz, n, cellSize;
    /** Cells per region side (n = inner + 2 * margin; the margin overlaps neighbouring regions). */
    public final int inner, margin;
    public final int originX, originZ;

    public final float[] preHeight, height, rock;
    public final float[] sun, tsl, temp, rain, pressure, windU, windV, windSpeed;
    /** {@link #height} without the shelf ({@link Shelf}): the shoreline is drawn from it. The same array where there is none. */
    public float[] bare;
    public final float[] flow, slope, hand, lakeSurface;
    public final int[] receiver;
    public final byte[] river, biome;
    public final Map<String, Long> stageMs = new LinkedHashMap<>();
    /** Rain of the shared air ({@link AirTiles}) before windward slopes, while the region is made; the other air maps are filled with it. */
    float[] airRain;
    public int sources, mouths, smoothedEdges;
    /** River network with solved water levels; built on first use by the chunk sampler (not saved). */
    public volatile RiverNetwork rivers;
    /** Lake levels agreed with the neighbour regions ({@link LakeLevels}), worked out on first use; {@link #lakeSurface} is what this region solved alone. */
    public volatile float[] sharedLakes;
    /** Distance of the region's own lake cells to the shore ({@link LakeBeds#shore}), filled in as they are asked for; 0: not yet. */
    public volatile float[] lakeShore;
    /** Cells of a river delta ({@link Deltas}: 1 new land, 2 branch, 3 sandy rim) while the region is made, else null (not saved). */
    byte[] delta;
    /** Distances to far-apart biomes ({@link BiomeGaps}), worked out on first use (not saved). */
    volatile byte[][] biomeGaps;

    public RegionMaps(int rx, int rz, int inner, int margin, int cellSize) {
        this.rx = rx;
        this.rz = rz;
        this.inner = inner;
        this.margin = margin;
        this.n = inner + 2 * margin;
        this.cellSize = cellSize;
        this.originX = (rx * inner - margin) * cellSize;
        this.originZ = (rz * inner - margin) * cellSize;
        int c = n * n;
        preHeight = new float[c]; height = new float[c]; rock = new float[c];
        sun = new float[c]; tsl = new float[c]; temp = new float[c]; rain = new float[c]; pressure = new float[c];
        windU = new float[c]; windV = new float[c]; windSpeed = new float[c];
        flow = new float[c]; slope = new float[c]; hand = new float[c]; lakeSurface = new float[c];
        bare = height;
        receiver = new int[c];
        river = new byte[c]; biome = new byte[c];
        java.util.Arrays.fill(lakeSurface, Float.NaN);
    }

    /** Width in cells of an outer ring that only brings in water and ice, and is cut off in the end ({@link RegionPipeline#REACH}). */
    int ring;

    /** Cells of the ring whose water never comes into the rest of the grid: erosion leaves them out after its first pass. Null: none. */
    boolean[] idle;

    private Scratch work;

    /** Work arrays as large as the maps; the finished maps ({@link #cut}) don't have them. */
    Scratch work() {
        return work == null ? work = new Scratch(n * n) : work;
    }

    /** Drops them. */
    void workDone() {
        work = null;
    }

    /** Finds the {@link #idle} cells; two cells next to the basins that do come in stay in, so that divides can move. */
    void findIdle(Drainage d) {
        if (ring == 0) return;
        boolean[] in = work().flags();
        for (int c : d.order) in[c] = !inRing(c, n, ring) || d.receiver[c] >= 0 && in[d.receiver[c]];
        boolean[] out = new boolean[n * n];
        for (int j = 0; j < n; j++) for (int i = 0; i < n; i++) {
            boolean near = in[j * n + i];
            for (int v = Math.max(0, j - 2); v <= Math.min(n - 1, j + 2) && !near; v++)
                for (int u = Math.max(0, i - 2); u <= Math.min(n - 1, i + 2) && !near; u++) near = in[v * n + u];
            out[j * n + i] = !near;
        }
        work.give(in);
        idle = out;
    }

    /** Whether a cell lies in the {@link #ring}. */
    static boolean inRing(int c, int n, int ring) {
        int i = c % n, j = c / n;
        return i < ring || j < ring || i >= n - ring || j >= n - ring;
    }

    /** The same maps with a smaller margin; water that leaves the smaller grid has no receiver there. */
    RegionMaps cut(int to) {
        int off = margin - to;
        if (off == 0) return this;
        RegionMaps o = new RegionMaps(rx, rz, inner, to, cellSize);
        float[][] a = {preHeight, height, rock, sun, tsl, temp, rain, pressure, windU, windV, windSpeed, flow, slope, hand, lakeSurface};
        float[][] b = {o.preHeight, o.height, o.rock, o.sun, o.tsl, o.temp, o.rain, o.pressure, o.windU, o.windV, o.windSpeed, o.flow, o.slope, o.hand, o.lakeSurface};
        if (delta != null) o.delta = new byte[o.n * o.n];
        for (int j = 0; j < o.n; j++) {
            int p = (j + off) * n + off, q = j * o.n;
            for (int k = 0; k < a.length; k++) System.arraycopy(a[k], p, b[k], q, o.n);
            System.arraycopy(river, p, o.river, q, o.n);
            System.arraycopy(biome, p, o.biome, q, o.n);
            if (delta != null) System.arraycopy(delta, p, o.delta, q, o.n);
            for (int i = 0; i < o.n; i++) {
                int r = receiver[p + i], ri = r % n - off, rj = r / n - off;
                // As in a grid that ends here: its edge cells pass nothing on.
                boolean edge = i == 0 || j == 0 || i == o.n - 1 || j == o.n - 1;
                o.receiver[q + i] = r < 0 || edge || ri < 0 || rj < 0 || ri >= o.n || rj >= o.n ? -1 : rj * o.n + ri;
            }
        }
        o.stageMs.putAll(stageMs);
        o.sources = sources;
        o.mouths = mouths;
        return o;
    }

    /** Local index of a global cell (must lie inside this region or its margin). */
    public int index(int gi, int gj) {
        return (gj - rz * inner + margin) * n + (gi - rx * inner + margin);
    }

    public int globalI(int c) {
        return rx * inner - margin + c % n;
    }

    public int globalJ(int c) {
        return rz * inner - margin + c / n;
    }

    public boolean isLake(int c) {
        return !Float.isNaN(lakeSurface[c]);
    }
}
