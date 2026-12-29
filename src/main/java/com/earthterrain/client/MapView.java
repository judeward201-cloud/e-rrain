package com.earthterrain.client;

import java.util.ArrayList;
import java.util.List;

/**
 * Arithmetic of the preview map on the world screen: a square of {@code size} screen pixels at {@code left, top} that shows
 * the world around a centre block. Plain Java, so pan, zoom and their limits are tested without the game.
 */
final class MapView {
    /** Blocks along one side of a coarse tile. */
    static final int COARSE_TILE = 4096;
    /** Most coarse tiles along one side of the map: a map that shows more would take too long to fill. */
    static final int MAX_COARSE = 5;
    static final double MIN_SCALE = 2, MAX_SCALE = 96, START_SCALE = 32;
    private static final double ZOOM_IN = 0.8, ZOOM_OUT = 1.25;
    /** Farthest the centre goes from 0,0: the vanilla world border. */
    static final double WORLD_EDGE = 30_000_000;

    private int left, top, size = 64;
    private double cx, cz, scale = START_SCALE;

    /** Places the map on the screen; the centre stays, the scale only changes if it no longer fits the new size. */
    void place(int left, int top, int size) {
        this.left = left;
        this.top = top;
        this.size = size;
        scale = clampScale(scale);
    }

    void reset() {
        cx = 0;
        cz = 0;
        scale = clampScale(START_SCALE);
    }

    double scale() { return scale; }

    /** Largest blocks per pixel at which the map still touches at most {@link #MAX_COARSE} coarse tiles a side, wherever it is. */
    double maxScale() {
        return Math.max(MIN_SCALE, Math.min(MAX_SCALE, (MAX_COARSE - 1.0) * COARSE_TILE / size));
    }

    private double clampScale(double s) { return Math.max(MIN_SCALE, Math.min(maxScale(), s)); }

    private static double clampCentre(double c) { return Math.max(-WORLD_EDGE, Math.min(WORLD_EDGE, c)); }

    boolean contains(double mx, double my) {
        return mx >= left && mx < left + size && my >= top && my < top + size;
    }

    double worldX(double mx) { return cx + (mx - left - size / 2.0) * scale; }

    double worldZ(double my) { return cz + (my - top - size / 2.0) * scale; }

    int screenX(double wx) { return (int) Math.floor(left + size / 2.0 + (wx - cx) / scale); }

    int screenY(double wz) { return (int) Math.floor(top + size / 2.0 + (wz - cz) / scale); }

    /** Moves the map with the mouse: the block under the cursor stays under it. */
    void pan(double dx, double dy) {
        cx = clampCentre(cx - dx * scale);
        cz = clampCentre(cz - dy * scale);
    }

    /** One scroll step; the block under the cursor stays under it. */
    void zoom(double mx, double my, boolean in) {
        double wx = worldX(mx), wz = worldZ(my);
        scale = clampScale(scale * (in ? ZOOM_IN : ZOOM_OUT));
        cx = clampCentre(wx - (mx - left - size / 2.0) * scale);
        cz = clampCentre(wz - (my - top - size / 2.0) * scale);
    }

    /** Tiles of {@code tile} blocks a side that the map touches, nearest the centre first; none if there are more than {@code max}. */
    List<int[]> tiles(int tile, int max) {
        double half = size / 2.0 * scale;
        int rx0 = floorTile(cx - half, tile), rx1 = floorTile(cx + half, tile);
        int rz0 = floorTile(cz - half, tile), rz1 = floorTile(cz + half, tile);
        List<int[]> list = new ArrayList<>();
        if ((rx1 - rx0 + 1) * (rz1 - rz0 + 1) > max) return list;
        for (int rz = rz0; rz <= rz1; rz++) for (int rx = rx0; rx <= rx1; rx++) list.add(new int[] {rx, rz});
        list.sort((a, b) -> Double.compare(dist(a, tile), dist(b, tile)));
        return list;
    }

    private static int floorTile(double w, int tile) { return Math.floorDiv((int) Math.floor(w), tile); }

    private double dist(int[] r, int tile) {
        double dx = (r[0] + 0.5) * tile - cx, dz = (r[1] + 0.5) * tile - cz;
        return dx * dx + dz * dz;
    }
}
