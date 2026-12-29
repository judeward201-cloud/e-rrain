package com.earthterrain.client;

import static org.junit.jupiter.api.Assertions.*;

import com.earthterrain.gen.core.GenPresets;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import org.junit.jupiter.api.Test;

class WorldSettingsTextsTest {
    private static JsonObject english() throws Exception {
        try (var in = WorldSettingsTextsTest.class.getResourceAsStream("/assets/earth_terrain/lang/en_us.json")) {
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    @Test
    void everyKeyOfTheScreenHasAnEnglishTextAndNoneIsLeftOver() throws Exception {
        JsonObject en = english();
        List<String> keys = WorldSettingsTexts.all();
        assertEquals(keys.size(), new HashSet<>(keys).size(), "two texts share a key");
        for (String k : keys) assertTrue(en.has(k), "missing in en_us.json: " + k);
        for (String k : en.keySet())
            if (k.startsWith("screen.earth_terrain.world_settings.")) assertTrue(keys.contains(k), "not used by the screen: " + k);
    }

    @Test
    void theEnglishMatchesTheNamesInGenPresets() throws Exception {
        JsonObject en = english();
        for (String p : GenPresets.PRESETS.keySet()) assertEquals(p, en.get(WorldSettingsTexts.preset(p)).getAsString());
        for (String p : GenPresets.PAGES) assertEquals(p, en.get(WorldSettingsTexts.page(p)).getAsString());
        for (GenPresets.Slider s : GenPresets.SLIDERS) {
            assertEquals(s.label(), en.get(WorldSettingsTexts.slider(s)).getAsString());
            if (s.key().equals("coriolisSpin"))
                for (double o : s.options()) assertEquals(s.format(o), en.get(WorldSettingsTexts.value(s, o)).getAsString());
        }
    }
}
