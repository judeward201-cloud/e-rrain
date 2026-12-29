package com.earthterrain.client;

import com.earthterrain.gen.core.GenSettings;
import com.earthterrain.gen.core.MapPreview;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Hands the world screen's tiles to {@link MapPreview} one at a time per grid, so the order always follows the map as it is
 * now: a tile scrolled out of view before its turn is never built. New settings start on a fresh preview, because a region
 * that is being built can't be stopped and would hold up the first new tile.
 */
final class PreviewTiles implements AutoCloseable {
    private MapPreview preview = new MapPreview();
    /** The preview of older settings, perhaps still finishing its last region. Never more than one, to bound the memory. */
    private MapPreview retired;
    private final Grid coarse = new Grid(false), fine = new Grid(true);

    private static final class Grid {
        final boolean fine;
        final Set<Long> asked = new HashSet<>();
        int[] last;
        boolean missing;

        Grid(boolean fine) { this.fine = fine; }

        void clear() {
            asked.clear();
            last = null;
            missing = false;
        }
    }

    void configure(long seed, GenSettings settings) {
        if (preview.queuedJobs() > 0 && (retired == null || retired.queuedJobs() == 0)) {
            preview.close();
            retired = preview;
            preview = new MapPreview();
        }
        coarse.clear();
        fine.clear();
        preview.configure(seed, settings);
    }

    /** Call every tick with the tiles in view, most wanted first. */
    void want(boolean fineGrid, List<int[]> tiles) {
        Grid g = fineGrid ? fine : coarse;
        // no job left at all means the last tile failed: go on with the next instead of waiting for ever
        boolean busy = g.last != null && tile(fineGrid, g.last[0], g.last[1]) == null && preview.queuedJobs() > 0;
        int[] next = next(tiles, g.asked);
        g.missing = busy || next != null;
        if (busy || next == null) return;
        g.asked.add(key(next));
        g.last = next;
        preview.request(fineGrid, next[0], next[1]);
    }

    /** The first tile not asked for yet, or null. */
    static int[] next(List<int[]> tiles, Set<Long> asked) {
        for (int[] t : tiles) if (!asked.contains(key(t))) return t;
        return null;
    }

    static long key(int[] t) { return (long) t[0] << 32 ^ t[1] & 0xFFFFFFFFL; }

    MapPreview.Tile tile(boolean fineGrid, int rx, int rz) { return preview.tile(fineGrid, rx, rz); }

    boolean working() { return coarse.missing || fine.missing; }

    @Override
    public void close() { preview.close(); }
}
