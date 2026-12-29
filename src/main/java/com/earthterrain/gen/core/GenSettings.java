package com.earthterrain.gen.core;

import java.util.LinkedHashMap;
import java.util.Map;

/** All world-generation settings. Locked at world creation and hashed into region data. */
public record GenSettings(
        double landAmount,
        double maxMountainHeight,
        double peakSharpness,
        double rockStrength,
        double sunZoneSize,
        double globalWarmth,
        double oceanModeration,
        double lapseRate,
        int coriolisSpin,          // 0 = from seed, 1 = deflect right, -1 = deflect left
        double coriolisStrength,   // degrees
        double windCarriesHeat,
        double oceanHumidity,
        double glacierCarving,
        int erosionPasses,
        double riverCarving,
        double sourceSpacing,
        double sourceThreshold,
        double lakeEvaporation,
        int cellSize,
        int regionSize) {

    public static final GenSettings DEFAULT = new GenSettings(
            0.2, 1500, 1.9, 0.9, 12000, 0, 0.6, 0.65, 0, 45, 0.4, 1.0, 0.6, 4, 0.04, 288, 0.4, 0.4, 32, 8192);

    public Map<String, Double> toMap() {
        Map<String, Double> m = new LinkedHashMap<>();
        m.put("landAmount", landAmount);
        m.put("maxMountainHeight", maxMountainHeight);
        m.put("peakSharpness", peakSharpness);
        m.put("rockStrength", rockStrength);
        m.put("sunZoneSize", sunZoneSize);
        m.put("globalWarmth", globalWarmth);
        m.put("oceanModeration", oceanModeration);
        m.put("lapseRate", lapseRate);
        m.put("coriolisSpin", (double) coriolisSpin);
        m.put("coriolisStrength", coriolisStrength);
        m.put("windCarriesHeat", windCarriesHeat);
        m.put("oceanHumidity", oceanHumidity);
        m.put("glacierCarving", glacierCarving);
        m.put("erosionPasses", (double) erosionPasses);
        m.put("riverCarving", riverCarving);
        m.put("sourceSpacing", sourceSpacing);
        m.put("sourceThreshold", sourceThreshold);
        m.put("lakeEvaporation", lakeEvaporation);
        m.put("cellSize", (double) cellSize);
        m.put("regionSize", (double) regionSize);
        return m;
    }

    public static GenSettings fromMap(Map<String, Double> in) {
        Map<String, Double> d = DEFAULT.toMap();
        d.putAll(in);
        int cell = d.get("cellSize").intValue();
        if (cell != 8 && cell != 16 && cell != 32 && cell != 64) cell = 32;
        int region = d.get("regionSize").intValue();
        if (region != 4096 && region != 8192 && region != 16384) region = 8192;
        return new GenSettings(
                clamp(d.get("landAmount"), -0.2, 0.6),
                clamp(d.get("maxMountainHeight"), 300, 1900),
                clamp(d.get("peakSharpness"), 1, 3),
                clamp(d.get("rockStrength"), 0.6, 1.6),
                clamp(d.get("sunZoneSize"), 3000, 40000),
                clamp(d.get("globalWarmth"), -0.4, 0.4),
                clamp(d.get("oceanModeration"), 0, 1),
                clamp(d.get("lapseRate"), 0.3, 1.2),
                (int) Math.signum(d.get("coriolisSpin")),
                clamp(d.get("coriolisStrength"), 0, 85),
                clamp(d.get("windCarriesHeat"), 0, 0.8),
                clamp(d.get("oceanHumidity"), 0.1, 2),
                clamp(d.get("glacierCarving"), 0, 1),
                (int) clamp(d.get("erosionPasses"), 0, 8),
                clamp(d.get("riverCarving"), 0, 0.12),
                clamp(d.get("sourceSpacing"), 128, 768),
                clamp(d.get("sourceThreshold"), 0.05, 0.9),
                clamp(d.get("lakeEvaporation"), 0, 1.5),
                cell, region);
    }

    private static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    /** Stable hash of every setting, for region-file headers. */
    public long hash() {
        long h = 0x51ED270B;
        for (Map.Entry<String, Double> e : toMap().entrySet()) {
            h = Simplex.mix(h ^ e.getKey().hashCode());
            h = Simplex.mix(h ^ Double.doubleToLongBits(e.getValue()));
        }
        return h;
    }

    /** Overlap margin on each side: 768 blocks (border warp 160 + blend 320 + room for sampling). */
    public int marginCells() {
        return 768 / cellSize;
    }

    public int cellsPerRegion() {
        return regionSize / cellSize;
    }
}
