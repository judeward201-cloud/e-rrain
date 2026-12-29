package com.earthterrain.client;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class MapViewTest {
    private static MapView view(int size) {
        MapView v = new MapView();
        v.place(220, 54, size);
        return v;
    }

    @Test
    void theBlockUnderTheCursorFollowsADrag() {
        MapView v = view(301);
        double x = v.worldX(300), z = v.worldZ(100);
        v.pan(35, -12);
        assertEquals(x, v.worldX(335), 1e-6);
        assertEquals(z, v.worldZ(88), 1e-6);
    }

    @Test
    void zoomKeepsTheBlockUnderTheCursorAlsoAtTheLimits() {
        MapView v = view(300);
        v.pan(-500, 900);
        double x = v.worldX(250), z = v.worldZ(330);
        for (int i = 0; i < 40; i++) {
            v.zoom(250, 330, true);
            assertEquals(x, v.worldX(250), 1e-6);
            assertEquals(z, v.worldZ(330), 1e-6);
        }
        assertEquals(MapView.MIN_SCALE, v.scale());
        for (int i = 0; i < 40; i++) v.zoom(250, 330, false);
        assertEquals(v.maxScale(), v.scale());
        assertEquals(x, v.worldX(250), 1e-6);
        assertEquals(z, v.worldZ(330), 1e-6);
    }

    @Test
    void theMapIsNeverEmptyAtAnyWindowSizeOrZoom() {
        for (int size : new int[] {64, 200, 301, 430, 1030, 2050}) {
            MapView v = view(size);
            for (int zoom = 0; zoom < 20; zoom++) {
                for (int pan = 0; pan < 30; pan++) {
                    v.pan(37, -53);
                    int n = v.tiles(MapView.COARSE_TILE, MapView.MAX_COARSE * MapView.MAX_COARSE).size();
                    assertTrue(n > 0, "size " + size + " scale " + v.scale());
                }
                v.zoom(230, 60, false);
            }
        }
    }

    @Test
    void theCentreStopsAtTheWorldEdge() {
        MapView v = view(300);
        for (int i = 0; i < 100; i++) v.pan(-1e6, 1e6);
        assertEquals(MapView.WORLD_EDGE, v.worldX(220 + 150), 1e-6);
        assertEquals(-MapView.WORLD_EDGE, v.worldZ(54 + 150), 1e-6);
        assertFalse(v.tiles(MapView.COARSE_TILE, 25).isEmpty());
        v.reset();
        assertEquals(0, v.worldX(220 + 150), 1e-6);
        assertEquals(MapView.START_SCALE, v.scale());
    }

    @Test
    void tilesCoverTheMapNearestFirstAndTouchOnScreen() {
        MapView v = view(301);
        v.pan(-100, -40);
        List<int[]> t = v.tiles(4096, 25);
        double cx = v.worldX(220 + 150.5), cz = v.worldZ(54 + 150.5);
        assertArrayEquals(new int[] {(int) Math.floor(cx / 4096), (int) Math.floor(cz / 4096)}, t.get(0));
        assertTrue(t.stream().anyMatch(r -> v.screenX(r[0] * 4096.0) <= 220 && v.screenY(r[1] * 4096.0) <= 54));
        assertTrue(t.stream().anyMatch(r -> v.screenX((r[0] + 1) * 4096.0) >= 521 && v.screenY((r[1] + 1) * 4096.0) >= 355));
        assertTrue(v.tiles(4096, t.size() - 1).isEmpty());
    }

    @Test
    void theNextTileIsTheFirstInViewNotAskedForYet() {
        int[] a = {-1, 0}, b = {0, -1};
        assertNotEquals(PreviewTiles.key(a), PreviewTiles.key(b));
        assertSame(b, PreviewTiles.next(List.of(a, b), Set.of(PreviewTiles.key(a))));
        assertNull(PreviewTiles.next(List.of(a), Set.of(PreviewTiles.key(a))));
    }

    @Test
    void contains() {
        MapView v = view(100);
        assertTrue(v.contains(220, 54));
        assertFalse(v.contains(320, 54));
        assertFalse(v.contains(219.9, 60));
    }
}
