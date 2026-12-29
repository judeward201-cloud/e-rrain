package com.earthterrain.gen.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Map;
import org.junit.jupiter.api.Test;

class GenPresetsTest {
    @Test
    void defaultsAreUnchanged() {
        // The screen writes the full map into level.dat; it must decode to exactly today's world.
        GenSettings round = GenSettings.fromMap(GenSettings.DEFAULT.toMap());
        assertEquals(GenSettings.DEFAULT, round);
        assertEquals(GenSettings.DEFAULT.hash(), round.hash());
        assertEquals(GenSettings.DEFAULT, GenPresets.preset("Default"));
        assertEquals("Default", GenPresets.match(GenSettings.DEFAULT));
    }

    @Test
    void everySettingHasOneSliderAndDefaultsSnapToThemselves() {
        Map<String, Double> d = GenSettings.DEFAULT.toMap();
        assertEquals(d.keySet().size(), GenPresets.SLIDERS.size());
        for (GenPresets.Slider s : GenPresets.SLIDERS) {
            assertTrue(d.containsKey(s.key()), s.key());
            assertEquals(d.get(s.key()), s.snap(d.get(s.key())), 1e-9, s.key());
            assertTrue(GenPresets.PAGES.contains(s.page()));
        }
    }

    @Test
    void presetsApplyTheirValuesAndAreDistinct() {
        assertEquals(11, GenPresets.PRESETS.size());
        for (var e : GenPresets.PRESETS.entrySet()) {
            GenSettings s = GenPresets.preset(e.getKey());
            Map<String, Double> m = s.toMap();
            for (var o : e.getValue().entrySet()) assertEquals(o.getValue(), m.get(o.getKey()), 1e-9, e.getKey() + " " + o.getKey());
            assertEquals(e.getKey(), GenPresets.match(s));
            // values sit on slider steps, so moving nothing keeps the preset
            for (GenPresets.Slider sl : GenPresets.SLIDERS)
                assertEquals(m.get(sl.key()), sl.snap(m.get(sl.key())), 1e-9, e.getKey() + " " + sl.key());
        }
        GenSettings hills = GenPresets.preset("Rolling hills");
        assertEquals(450, hills.maxMountainHeight());
        assertNull(GenPresets.match(GenPresets.with(hills, "landAmount", 0.1)));
    }

    @Test
    @org.junit.jupiter.api.Tag("slow")
    void previewTileCoversItsRegion() {
        GenSettings c = MapPreview.coarse(GenSettings.DEFAULT);
        MapPreview.Tile t = MapPreview.build(new WorldNoise(42, c), c, false, 0, 0, () -> false);
        assertEquals(4096, t.size());
        assertEquals(0, t.x0());
        assertEquals(64, t.px());
        for (String l : MapPreview.LAYERS) assertEquals(64 * 64, t.layers().get(l).length);
        MapPreview.Tile again = MapPreview.build(new WorldNoise(42, c), c, false, 0, 0, () -> false);
        assertArrayEquals(t.layers().get("height"), again.layers().get("height"));
    }
}
