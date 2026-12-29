package com.earthterrain.client;

import com.earthterrain.gen.core.GenPresets;
import com.earthterrain.gen.core.MapPreview;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Translation keys of {@link WorldSettingsScreen}. Plain Java: a test checks that en_us.json has every one of them. */
final class WorldSettingsTexts {
    private WorldSettingsTexts() {}

    private static final String ROOT = "screen.earth_terrain.world_settings.";
    static final String TITLE = ROOT + "title";
    static final String PRESET = ROOT + "preset", PAGE = ROOT + "page", MAP = ROOT + "map";
    static final String CUSTOM = PRESET + ".custom";
    static final String RESET_VIEW = ROOT + "reset_view";
    static final String SEED = ROOT + "seed", SEED_RANDOM = ROOT + "seed_random";
    static final String GENERATING = ROOT + "generating", ACROSS = ROOT + "blocks_across", POSITION = ROOT + "position";
    private static final String SPIN = ROOT + "wind_spin.";

    static String preset(String name) { return PRESET + "." + slug(name); }

    static String page(String name) { return PAGE + "." + slug(name); }

    static String layer(String name) { return MAP + "." + slug(name); }

    static String slider(GenPresets.Slider s) { return ROOT + "slider." + s.key(); }

    /** Key of a value shown as words, or null for a number ({@link GenPresets.Slider#format}). */
    static String value(GenPresets.Slider s, double v) {
        return s.key().equals("coriolisSpin") ? SPIN + slug(s.format(v)) : null;
    }

    private static String slug(String s) { return s.toLowerCase(Locale.ROOT).replace(' ', '_'); }

    /** Every key the screen can show. */
    static List<String> all() {
        List<String> keys = new ArrayList<>(List.of(TITLE, PRESET, PAGE, MAP, CUSTOM, RESET_VIEW, SEED, SEED_RANDOM,
                GENERATING, ACROSS, POSITION));
        for (String p : GenPresets.PRESETS.keySet()) keys.add(preset(p));
        for (String p : GenPresets.PAGES) keys.add(page(p));
        for (String l : MapPreview.LAYERS) keys.add(layer(l));
        for (GenPresets.Slider s : GenPresets.SLIDERS) {
            keys.add(slider(s));
            if (s.options() != null) for (double o : s.options()) if (value(s, o) != null) keys.add(value(s, o));
        }
        return keys;
    }
}
