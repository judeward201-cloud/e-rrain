package com.earthterrain.volcano.core;

import com.earthterrain.gen.core.Grid;
import com.earthterrain.gen.core.Simplex;
import com.earthterrain.gen.core.Volcanoes.Volcano;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.IntBinaryOperator;

/**
 * Hollows near a volcano where gas out of the ground gathers and kills the trees before an eruption (G4.1.1.24). Not drawn: the gas is heavier than air, so it lies
 * where the land is lower than all round.
 */
public final class BadAir {
    /** A patch of bare trees: middle, and blocks from there to its edge. */
    public record Patch(int x, int z, int radius) {}

    /** Most patches, the least depth of a hollow, blocks between two places looked at, how far round one the land is compared, least room between patches. */
    static final int MOST = 14, STEP = 24, ROUND = 32, APART = 70;
    static final double DEEP = 2.5;
    /** Blocks from the vent beyond which there is none. */
    static final int REACH = 1000;

    private BadAir() {}

    public static double reach(Volcano v) {
        return Math.min(REACH, Math.max(1.6 * v.crater(), 0.6 * v.radius()));
    }

    /** The hollows round a volcano, deepest first. */
    public static List<Patch> of(Volcano v, IntBinaryOperator ground) {
        record Hollow(int x, int z, double deep) {}
        List<Hollow> all = new ArrayList<>();
        int x0 = (int) Math.floor(v.x()), z0 = (int) Math.floor(v.z()), n = (int) (reach(v) / STEP);
        for (int j = -n; j <= n; j++) for (int i = -n; i <= n; i++) {
            double far = Math.hypot(i, j) * STEP;
            if (far > reach(v) || far < 1.15 * v.crater()) continue;
            int x = x0 + i * STEP, z = z0 + j * STEP;
            double sum = 0;
            // Opposite places cancel an even slope out.
            for (int k = 0; k < 8; k++) sum += ground.applyAsInt(x + (int) Math.round(ROUND * Math.cos(k * Math.PI / 4)), z + (int) Math.round(ROUND * Math.sin(k * Math.PI / 4)));
            double deep = sum / 8 - ground.applyAsInt(x, z);
            if (deep >= DEEP) all.add(new Hollow(x, z, deep));
        }
        all.sort(Comparator.comparingDouble(Hollow::deep).reversed().thenComparingInt(Hollow::x).thenComparingInt(Hollow::z));
        List<Patch> out = new ArrayList<>();
        for (Hollow h : all) {
            if (out.size() == MOST) break;
            if (out.stream().allMatch(p -> Math.hypot(p.x - h.x, p.z - h.z) >= APART)) out.add(new Patch(h.x, h.z, (int) Grid.clamp(8 + 1.5 * h.deep, 10, 20)));
        }
        return out;
    }

    /** Whether the leaves of a block have died once a share of the patch has: from the middle outward, each crown thinning out bit by bit. */
    public static boolean dead(Patch p, int x, int y, int z, double share) {
        double r = Math.hypot(x - p.x, z - p.z) / p.radius;
        return r <= 1 && share > 0 && 0.55 * r + 0.45 * Simplex.hash01(0x4C454146L + y, x, z) <= share;
    }
}
