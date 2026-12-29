package com.earthterrain.compat.dh;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Old Distant Horizons settings (enabled + quality) become the one setting far_terrain (G5.6.5). */
class DhOldConfigTest {
    private static String old(String quality, String enabled) {
        return "[distant_horizons]\n\t#comment = x\n\tquality = \"" + quality + "\"\n\ttrees = false\n"
                + (enabled == null ? "" : "\tenabled = " + enabled + "\n") + "\n[other]\n\tquality = \"FULL\"\n\tenabled = false\n";
    }

    private static void becomes(FarTerrain want, String toml) {
        String now = DhOldConfig.update(toml);
        assertTrue(now.startsWith("[distant_horizons]\n\tfar_terrain = \"" + want + "\"\n"), now);
        String section = now.substring(0, now.indexOf("[other]"));
        assertFalse(section.contains("quality") || section.contains("enabled"), now);
        assertTrue(section.contains("trees = false"), "other settings stay: " + now);
        assertTrue(now.endsWith("[other]\n\tquality = \"FULL\"\n\tenabled = false\n"), "other sections stay: " + now);
        assertEquals(now, DhOldConfig.update(now), "a second start changes nothing");
    }

    @Test
    void fullQualityNoLongerTurnsOurTerrainOff() {
        becomes(FarTerrain.E_RRAIN, old("FULL", null));
        becomes(FarTerrain.E_RRAIN, old("FULL", "true"));
        becomes(FarTerrain.E_RRAIN, old("FAST", "true"));
    }

    @Test
    void enabledFalseIsKept() {
        becomes(FarTerrain.DISTANT_HORIZONS, old("FAST", "false"));
        becomes(FarTerrain.DISTANT_HORIZONS, old("FULL", "false # mine"));
    }

    @Test
    void newOrUnrelatedFilesStay() {
        for (String s : new String[] {"", "[other]\n\tenabled = false\n", "[distant_horizons]\r\n\ttrees = true\r\n",
                "[distant_horizons]\n\tfar_terrain = \"DISTANT_HORIZONS\"\n\tquality = \"FAST\"\n"})
            assertEquals(s, DhOldConfig.update(s));
    }

    @Test
    void windowsLineEnds() {
        assertEquals("[distant_horizons]\n\tfar_terrain = \"E_RRAIN\"\n\ttrees = true\n",
                DhOldConfig.update("[distant_horizons]\r\n\tquality = \"FULL\"\r\n\ttrees = true\r\n"));
    }

    @Test
    void messageNamesTheActiveOne() {
        assertTrue(DhStatus.E_RRAIN.message.contains("made by E-rrain"));
        assertTrue(DhStatus.DISTANT_HORIZONS.message.contains("made by Distant Horizons itself"));
        assertTrue(DhStatus.DISTANT_HORIZONS.message.contains(DhOldConfig.KEY));
    }
}
