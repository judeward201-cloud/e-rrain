package com.earthterrain.compat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** The air pressure file for the Sable mod (G2.6.3): sea level as in plain Sable, then a slow, smooth fall to the world's top. */
class AirPressureTest {
    private static final String FILE = "/data/earth_terrain/dimension_physics/overworld.json";

    private static final Pattern POINT = Pattern.compile(
            "\"altitude\": ([-0-9.eE]+),[^}]*?\"value\": ([-0-9.eE]+),[^}]*?\"slope\": ([-0-9.eE]+)");

    private static String file() throws Exception {
        try (var in = Objects.requireNonNull(AirPressureTest.class.getResourceAsStream(FILE))) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /** {altitude, value, slope} of every point (no JSON library on the unit tests' class path). */
    private static List<double[]> points() throws Exception {
        List<double[]> out = new ArrayList<>();
        Matcher m = POINT.matcher(file());
        while (m.find()) out.add(new double[] {Double.parseDouble(m.group(1)), Double.parseDouble(m.group(2)), Double.parseDouble(m.group(3))});
        return out;
    }

    @Test
    void onlyThePressureChanges() throws Exception {
        Set<String> keys = new TreeSet<>();
        Matcher m = Pattern.compile("\"([a-z_]+)\":").matcher(file());
        while (m.find()) keys.add(m.group(1));
        assertEquals(Set.of("dimension", "priority", "pressure_function", "altitude", "value", "slope"), keys);
        assertTrue(file().contains("\"dimension\": \"minecraft:overworld\""));
    }

    @Test
    void curveFallsSmoothlyOverTheWholeWorld() throws Exception {
        List<double[]> p = points();
        assertEquals(6, p.size());
        assertTrue(p.get(0)[0] <= -512 && p.get(5)[0] >= 2032, "covers the world's height");
        double last = Double.MAX_VALUE;
        for (int y = -512; y <= 2032; y++) {
            double v = at(p, y);
            assertTrue(v < last, "not falling at y " + y);
            last = v;
        }
        assertEquals(1, at(p, 63), 1e-6);
        assertEquals(0.45, at(p, 1900), 0.01);
    }

    /** Cubic through the points with their slopes, as Sable reads them. */
    private static double at(List<double[]> p, double y) {
        int i = 0;
        while (i < p.size() - 2 && p.get(i + 1)[0] <= y) i++;
        double[] a = p.get(i), b = p.get(i + 1);
        double h = b[0] - a[0], t = (y - a[0]) / h, t2 = t * t, t3 = t2 * t;
        return (2 * t3 - 3 * t2 + 1) * a[1] + (t3 - 2 * t2 + t) * a[2] * h + (3 * t2 - 2 * t3) * b[1] + (t3 - t2) * b[2] * h;
    }
}
