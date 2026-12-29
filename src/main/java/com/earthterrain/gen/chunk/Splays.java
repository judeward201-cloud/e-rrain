package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.Grid;
import com.earthterrain.gen.core.Simplex;
import java.util.ArrayList;
import java.util.List;

/**
 * Crevasse splays (G1.7.1.1): where a flood broke through the levee on the outside of a bend, a gap with a shallow dry channel leads
 * out of it, and behind it lies a low fan of the sand and silt the water dropped, cut by the furrows it ran in. The river presses hardest
 * just below the sharpest place of its bends, so that is where levees break; not every bend has had such a flood. Found once per
 * region together with the {@link Oxbows}.
 */
final class Splays {
    /** Tools and tests switch this off to compare. */
    static volatile boolean ENABLED = true;

    /** Bends (half-width over radius) from which a levee may break, and share of the sharpest ones that did. */
    private static final double BEND_LO = 0.1, BEND_HI = 0.3, OFTEN = 0.6;
    /** Half-width of a fan as a share of its length, and half-width of the gap in the levee. */
    private static final double WIDE = 0.42, GAP = 5;
    /** From here on (blocks from the river's edge) the fan is spread; the gap ends at the second. */
    private static final double FAN = 12, OUT = 58;
    /** The shortest fan. */
    private static final double SHORTEST = 55;

    /** A fan: where the river's edge broke, the way it runs, how far, and the river's level there. */
    record Splay(double x, double z, double ux, double uz, double length, double level) {
        boolean touches(double minX, double minZ, double maxX, double maxZ) {
            double r = 1.25 * length;
            return x + r > minX && x - r < maxX && z + r > minZ && z - r < maxZ;
        }
    }

    /** What {@link #shape} found: sand on the column, 0 to 1. */
    double sand;
    /** Share of the column that is the gap's, 0 to 1. */
    double gap;

    /** The ground with the fan on it. {@code strength}: the floodplain's. {@code e}: distance from the nearest river's edge. */
    double shape(Splay s, double px, double pz, double h, double e, double strength, Simplex noise) {
        sand = gap = 0;
        double dx = px - s.x, dz = pz - s.z, r = Math.sqrt(dx * dx + dz * dz);
        if (r > 1.25 * s.length || strength <= 0) return h;
        double along = dx * s.ux + dz * s.uz, across = dz * s.ux - dx * s.uz;
        if (along < -4) return h;
        across += 3 * noise.noise(px / 26 + 140, pz / 26 - 55) * Grid.smoothstep(4, 25, r);
        double angle = Math.atan2(across, Math.max(0.1, along)), far = r / s.length;
        // A rounded body with lobes, as the sheets of sand of one flood came to lie beside each other.
        double u = (along - 0.5 * s.length) / (0.5 * s.length), v = across / (WIDE * s.length);
        double body = Math.sqrt(u * u + v * v) + 0.3 * noise.noise(px / 27 - 210, pz / 27 + 630) + 0.12 * noise.noise(px / 9 + 70, pz / 9 - 415);
        double fan = (1 - Grid.smoothstep(0.7, 1.05, body)) * Grid.smoothstep(FAN, FAN + 16, r) * Grid.smoothstep(3, 12, e);
        double narrow = (1 - Grid.smoothstep(0.5 * GAP, 1.7 * GAP, Math.abs(across))) * (1 - Grid.smoothstep(32, OUT, r));
        double some = Grid.smoothstep(0.1, 0.45, strength) * (1 - Grid.smoothstep(6, 12, h - s.level));
        fan *= some;
        gap = narrow * some;
        // Highest behind the gap, falling to the wet plain at its toe; furrows spread from the gap.
        double furrow = Math.pow(0.5 + 0.5 * Math.cos(angle * 9 + 1.5 * noise.noise(px / 30, pz / 30 + 88)), 4) * Grid.smoothstep(25, 50, r);
        double base = Math.floor(s.level) - 1; // flush with the water
        double top = base + 0.4 + 2.3 * Math.max(0, 1 - far) - 0.9 * furrow, floor = base + 0.25 + 0.006 * r;
        fan *= 1 - Grid.smoothstep(0.8, 2.5, h - top); // no sand on ground the flood did not reach
        if (top > h) h += fan * (top - h);
        if (floor < h) h += gap * (floor - h);
        sand = Math.max(fan * (0.55 + 0.45 * (1 - Math.min(1, far))), gap * Grid.smoothstep(2, 10, r));
        return h;
    }

    /** What a river has to tell about a place beside it. */
    interface Ground {
        /** Whether a fan can lie on the point: soft low plain away from any river, lake or delta. */
        boolean open(double x, double z, double level);
    }

    /** The breaks along one river; its points are x, z, half-width and level, evenly {@code spacing} apart, downstream. */
    static List<Splay> along(List<double[]> p, double spacing, long seed, Ground ground, java.util.Map<String, Integer> why) {
        List<Splay> out = new ArrayList<>();
        int n = p.size();
        double[] bend = new double[n];
        for (int i = 0; i < n; i++) {
            double[] b = p.get(i);
            int d = (int) Math.ceil(Grid.clamp(1.6 * b[2], 27, 81) / spacing);
            if (i < d || i >= n - d) continue;
            double[] a = p.get(i - d), c = p.get(i + d);
            double ux = b[0] - a[0], uz = b[1] - a[1], vx = c[0] - b[0], vz = c[1] - b[1];
            bend[i] = b[2] * Math.atan2(ux * vz - uz * vx, ux * vx + uz * vz) / (d * spacing);
        }
        int near = (int) Math.ceil(120 / spacing), last = -1000;
        for (int i = 2; i < n - 2; i++) {
            double sharp = Math.abs(bend[i]);
            if (sharp < BEND_LO) continue;
            if (p.get(i)[3] < 3) { why.merge("splay: low river", 1, Integer::sum); continue; }
            boolean top = true;
            for (int k = Math.max(0, i - near); k <= Math.min(n - 1, i + near) && top; k++) top = k == i || Math.abs(bend[k]) < sharp || Math.abs(bend[k]) == sharp && k > i;
            if (!top || i - last < 2 * near) continue;
            why.merge("splay: bends", 1, Integer::sum);
            double[] b = p.get(i);
            int bx = (int) Math.floor(b[0]), bz = (int) Math.floor(b[1]);
            if (Simplex.hash01(seed ^ 0x5B1A7L, bx, bz) > OFTEN * Grid.smoothstep(BEND_LO, BEND_HI, sharp) + 0.1) { why.merge("splay: held", 1, Integer::sum); continue; }
            int at = Math.min(n - 2, i + (int) Math.round(0.6 * b[2] / spacing));
            double[] q = p.get(at), q0 = p.get(at - 1), q1 = p.get(at + 1);
            double tx = q1[0] - q0[0], tz = q1[1] - q0[1], l = Math.max(1e-6, Math.sqrt(tx * tx + tz * tz)), away = -Math.signum(bend[i]);
            tx /= l;
            tz /= l;
            // Out of the bend, carried a little downstream.
            double ux = -tz * away * 0.92 + 0.39 * tx, uz = tx * away * 0.92 + 0.39 * tz;
            double length = Math.min(140, 62 + 1.3 * q[2]) * (0.8 + 0.4 * Simplex.hash01(seed ^ 0x5B1A8L, bx, bz));
            // The fan spreads as far as there is room for it: up to rising ground or another river.
            Splay s = null;
            for (; s == null && length >= SHORTEST; length *= 0.8) {
                s = new Splay(q[0] - tz * away * q[2], q[1] + tx * away * q[2], ux, uz, length, q[3]);
                for (int k = 0; k < 9 && s != null; k++) {
                    double r = k < 3 ? 0.4 * length : k < 6 ? 0.7 * length : length, a = (k % 3 - 1) * 0.5;
                    if (!ground.open(s.x + r * (ux * Math.cos(a) - uz * Math.sin(a)), s.z + r * (uz * Math.cos(a) + ux * Math.sin(a)), q[3])) s = null;
                }
            }
            if (s == null) { why.merge("splay: no room", 1, Integer::sum); continue; }
            out.add(s);
            last = i;
        }
        return out;
    }
}
