package com.earthterrain.gen.core;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * World-creation screen data (spec "Settings and defaults" and "Presets"): one slider spec per setting and the
 * named presets. Plain Java so it can be tested without Minecraft.
 */
public final class GenPresets {
    private GenPresets() {}

    /** A slider: key in {@link GenSettings#toMap()}, label, range, step, page. {@code options} non-null = fixed choices. */
    public record Slider(String key, String label, double min, double max, double step, String page, double[] options) {
        public double snap(double v) {
            if (options != null) {
                double best = options[0];
                for (double o : options) if (Math.abs(o - v) < Math.abs(best - v)) best = o;
                return best;
            }
            v = Math.max(min, Math.min(max, v));
            double s = Math.round((v - min) / step) * step + min;
            return Math.round(s * 1e6) / 1e6;
        }

        public String format(double v) {
            if (key.equals("coriolisSpin")) return v > 0 ? "right" : v < 0 ? "left" : "from seed";
            if (step >= 1) return String.format(java.util.Locale.ROOT, "%,d", Math.round(v));
            if (step >= 0.1) return String.format(java.util.Locale.ROOT, "%.1f", v);
            return String.format(java.util.Locale.ROOT, "%.2f", v);
        }
    }

    public static final List<String> PAGES = List.of("Terrain", "Climate", "Water", "Grid");

    public static final List<Slider> SLIDERS = List.of(
            new Slider("landAmount", "Land amount", -0.2, 0.6, 0.01, "Terrain", null),
            new Slider("maxMountainHeight", "Mountain height", 300, 1900, 25, "Terrain", null),
            new Slider("peakSharpness", "Peak sharpness", 1, 3, 0.05, "Terrain", null),
            new Slider("rockStrength", "Rock strength", 0.6, 1.6, 0.05, "Terrain", null),
            new Slider("glacierCarving", "Glacier carving", 0, 1, 0.05, "Terrain", null),
            new Slider("erosionPasses", "Erosion passes", 0, 8, 1, "Terrain", null),
            new Slider("sunZoneSize", "Sun zone size", 3000, 40000, 500, "Climate", null),
            new Slider("globalWarmth", "Warmth", -0.4, 0.4, 0.01, "Climate", null),
            new Slider("oceanModeration", "Ocean moderation", 0, 1, 0.05, "Climate", null),
            new Slider("lapseRate", "Cooling with height", 0.3, 1.2, 0.05, "Climate", null),
            new Slider("coriolisSpin", "Wind spin", -1, 1, 1, "Climate", new double[] {0, 1, -1}),
            new Slider("coriolisStrength", "Wind turn (deg)", 0, 85, 1, "Climate", null),
            new Slider("windCarriesHeat", "Wind carries heat", 0, 0.8, 0.05, "Climate", null),
            new Slider("oceanHumidity", "Ocean humidity", 0.1, 2, 0.01, "Climate", null),
            new Slider("riverCarving", "River carving (K)", 0, 0.12, 0.005, "Water", null),
            new Slider("sourceSpacing", "Source spacing", 128, 768, 16, "Water", null),
            new Slider("sourceThreshold", "Source threshold", 0.05, 0.9, 0.05, "Water", null),
            new Slider("lakeEvaporation", "Lake evaporation", 0, 1.5, 0.05, "Water", null),
            new Slider("cellSize", "Cell size (blocks)", 8, 64, 1, "Grid", new double[] {64, 32, 16, 8}),
            new Slider("regionSize", "Region size (blocks)", 4096, 16384, 1, "Grid", new double[] {4096, 8192, 16384}));

    /** Named presets in spec order: overrides of the defaults. */
    public static final Map<String, Map<String, Double>> PRESETS = new LinkedHashMap<>();

    static {
        PRESETS.put("Default", Map.of());
        PRESETS.put("Welsh valleys", Map.of("landAmount", 0.25, "globalWarmth", 0.14, "maxMountainHeight", 750.0,
                "peakSharpness", 1.4, "rockStrength", 0.8, "oceanHumidity", 1.5, "glacierCarving", 0.3,
                "oceanModeration", 0.3, "sunZoneSize", 9000.0));
        PRESETS.put("Alpine", Map.of("maxMountainHeight", 1800.0, "peakSharpness", 2.4, "rockStrength", 1.1,
                "glacierCarving", 0.9, "globalWarmth", 0.05, "landAmount", 0.3, "lapseRate", 0.75));
        PRESETS.put("Fjords", Map.of("landAmount", -0.05, "maxMountainHeight", 1400.0, "glacierCarving", 1.0,
                "globalWarmth", -0.1, "peakSharpness", 2.2, "rockStrength", 1.2, "riverCarving", 0.06, "oceanHumidity", 1.3));
        PRESETS.put("Frozen north", Map.of("globalWarmth", -0.28, "landAmount", 0.25, "glacierCarving", 1.0,
                "maxMountainHeight", 1300.0, "lapseRate", 0.8));
        PRESETS.put("Desert continent", Map.of("landAmount", 0.55, "globalWarmth", 0.3, "oceanModeration", 1.0,
                "maxMountainHeight", 1300.0, "rockStrength", 1.3, "sunZoneSize", 20000.0, "windCarriesHeat", 0.2,
                "oceanHumidity", 0.12, "glacierCarving", 0.2));
        PRESETS.put("Monsoon", Map.of("landAmount", 0.3, "globalWarmth", 0.38, "oceanModeration", 0.9,
                "coriolisStrength", 20.0, "windCarriesHeat", 0.7, "maxMountainHeight", 1700.0, "oceanHumidity", 2.0));
        PRESETS.put("Tropical archipelago", Map.of("landAmount", -0.15, "maxMountainHeight", 900.0, "globalWarmth", 0.32,
                "oceanModeration", 0.3, "peakSharpness", 1.6, "glacierCarving", 0.2, "oceanHumidity", 1.7));
        PRESETS.put("Rolling hills", Map.of("maxMountainHeight", 450.0, "peakSharpness", 1.2, "rockStrength", 0.65,
                "landAmount", 0.35, "riverCarving", 0.06, "glacierCarving", 0.2, "sunZoneSize", 8000.0, "globalWarmth", 0.1));
        PRESETS.put("Rain shadow", Map.of("landAmount", 0.35, "globalWarmth", 0.2, "maxMountainHeight", 1900.0,
                "peakSharpness", 2.2, "rockStrength", 1.2, "oceanHumidity", 0.7, "coriolisStrength", 30.0));
        PRESETS.put("Patchwork", Map.of("sunZoneSize", 3000.0, "landAmount", 0.25, "oceanModeration", 0.8,
                "windCarriesHeat", 0.2));
    }

    public static GenSettings preset(String name) {
        return GenSettings.fromMap(PRESETS.getOrDefault(name, Map.of()));
    }

    /** Name of the preset these settings equal, or null for custom settings. */
    public static String match(GenSettings s) {
        for (String name : PRESETS.keySet()) if (preset(name).equals(s)) return name;
        return null;
    }

    public static GenSettings with(GenSettings s, String key, double value) {
        Map<String, Double> m = s.toMap();
        m.put(key, value);
        return GenSettings.fromMap(m);
    }
}
