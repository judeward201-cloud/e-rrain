package com.earthterrain.compat.dh;

import java.util.ArrayList;
import java.util.List;

/**
 * Config files from before G5.6.5 had two settings that both turned E-rrain's far terrain off: {@code enabled = false}
 * and {@code quality = "FULL"}. {@code enabled = false} said so and is kept as DISTANT_HORIZONS; FULL read like a better
 * version of our terrain, so it becomes E_RRAIN. Plain Java, works on the file's text.
 */
final class DhOldConfig {
    static final String SECTION = "distant_horizons", KEY = "far_terrain";

    private DhOldConfig() {}

    /** The file's text with the old keys replaced by {@code far_terrain}; the same text if there is nothing to do. */
    static String update(String toml) {
        List<String> out = new ArrayList<>();
        boolean in = false, old = false, off = false;
        int header = -1;
        for (String line : toml.split("\\R", -1)) {
            String s = line.strip();
            if (s.startsWith("[")) {
                in = s.replaceAll("\\s*#.*", "").equals("[" + SECTION + "]");
                if (in) header = out.size();
            } else if (in && s.contains("=") && !s.startsWith("#")) {
                String key = s.substring(0, s.indexOf('=')).strip();
                if (key.equals(KEY)) return toml;
                if (key.equals("enabled") || key.equals("quality")) {
                    old = true;
                    off |= key.equals("enabled") && s.substring(s.indexOf('=') + 1).replaceAll("#.*", "").strip().equals("false");
                    continue;
                }
            }
            out.add(line);
        }
        if (!old) return toml;
        out.add(header + 1, "\t" + KEY + " = \"" + (off ? FarTerrain.DISTANT_HORIZONS : FarTerrain.E_RRAIN) + "\"");
        return String.join("\n", out);
    }
}
