package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.earthterrain.gen.core.Falls;
import com.earthterrain.gen.core.RegionMaps;
import com.earthterrain.gen.core.RiverNetwork;
import com.earthterrain.gen.core.RockField;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Staircase falls: a drop over several hard beds comes down in steps with a pool on each (G1.9.15.2.10). */
@Tag("slow")
class FallStairsTest {
    private static final int KP = RiverNetwork.PIECES + 1;
    private static RiverScan.Source src;
    private static RegionMaps m;
    private static RiverNetwork net, plain;
    private static final List<List<Falls.Fall>> stairs = new ArrayList<>();
    private static int single;

    @BeforeAll
    static void build() {
        load(42, 0, 0);
    }

    static void load(long seed, int rx, int rz) {
        stairs.clear();
        src = new RiverScan.Source(seed, null);
        m = src.region(rx, rz);
        net = new ColumnSampler(src).network(m);
        Falls.STAIRS = false;
        try {
            ColumnSampler cs = new ColumnSampler(src);
            var trunk = com.earthterrain.gen.core.Trunk.of(m, src.noise());
            plain = RiverNetwork.build(m, src.noise(), cs::smoothGround, trunk, net.river, cs.lakes(m), RiverNetwork.planFlow(m, trunk, src::region));
        } finally {
            Falls.STAIRS = true;
        }
        List<Falls.Fall> on = null;
        for (Falls.Fall f : net.falls) {
            if (f.step() == 0) on = new ArrayList<>();
            on.add(f);
            if (f.step() == 1) stairs.add(on);
        }
        single = (int) net.falls.stream().filter(f -> f.step() == 0).count() - stairs.size();
    }

    /** Some falls are staircases, most keep their one drop, and the falls themselves are the same ones. */
    @Test
    void someFallsOnly() {
        assertTrue(stairs.size() >= 2, "only " + stairs.size());
        assertTrue(single > stairs.size(), single + " single, " + stairs.size() + " staircases");
        for (Falls.Fall f : plain.falls) assertEquals(0, f.step());
    }

    /** Each lower lip is the top of a bed clearly harder than what lay on it; basement rock has none. */
    @Test
    void eachStepIsAHardBed() {
        RockField rf = new RockField(src.noise());
        for (List<Falls.Fall> s : stairs) for (Falls.Fall f : s) {
            if (f.step() == 0) continue;
            rf.column((int) Math.floor(f.x()), (int) Math.floor(f.z()));
            int y = 61 + (int) Math.round(f.top());
            double most = 0;
            for (int q = y - 4; q <= y + 12; q++) {

                most = Math.max(most, rf.blockHardness(q) / rf.blockHardness(q + 1));
            }
            assertTrue(most >= 1.3, "no hard bed at " + f);
        }
    }

    /** Every step drops clearly, the pools between lie on one another's level and leave room, and water never rises downstream. */
    @Test
    void levelsComeDownInSteps() {
        for (List<Falls.Fall> s : stairs) for (int i = 1; i < s.size(); i++) {
            Falls.Fall a = s.get(i - 1), b = s.get(i);
            assertTrue(b.top() <= a.foot() + 1e-6 && b.top() > a.foot() - 3, a + " -> " + b);
            assertTrue(b.top() - b.foot() >= Falls.MIN_STEP - 1, b.toString());
            assertTrue(a.beyond(b.x(), b.z()) > a.pool(), "no room for the pool: " + a + " -> " + b);
        }
        for (int e = 0; e < net.edges(); e++) for (int k = 1; k < KP; k++) {
            assertTrue(net.level[e * KP + k] + net.drop[e * KP + k] <= net.level[e * KP + k - 1] + 1e-6);
        }
    }

    /** In blocks: falling water at every step, straight down into a pool of its own, and no water standing over lower ground. */
    @Test
    void drawnAsFallsWithPoolsBetween() {
        int good = 0, all = 0;
        for (List<Falls.Fall> s : stairs.subList(0, Math.min(8, stairs.size()))) for (Falls.Fall f : s) {
            all++;
            ColumnSampler cs = new ColumnSampler(src);
            int x0 = (int) Math.floor(f.x()), z0 = (int) Math.floor(f.z()), r = 9, w = 2 * r + 1;
            cs.prepareRivers(x0 - r, z0 - r, x0 + r, z0 + r);
            ColumnSampler.Column[] c = new ColumnSampler.Column[w * w];
            for (int i = 0; i < c.length; i++) cs.sample(x0 - r + i % w, z0 - r + i / w, c[i] = new ColumnSampler.Column());
            int curtain = 0, deepest = 0;
            for (int j = 1; j < w - 1; j++) for (int i = 1; i < w - 1; i++) {
                ColumnSampler.Column a = c[j * w + i];
                if (a.waterTop <= a.surfaceY) continue;
                if (a.fallTop != Integer.MIN_VALUE && Math.abs(a.fallTop - 62 - f.top()) <= 2) curtain++;
                if (Math.abs(a.waterTop - 62 - f.foot()) <= 2) deepest = Math.max(deepest, a.waterTop - a.surfaceY);
                for (int q : new int[]{-1, 1, -w, w}) {
                    ColumnSampler.Column b = c[j * w + i + q];
                    boolean falls = b.fallTop >= a.waterTop - 1;
                    assertTrue(falls || Math.max(b.surfaceY, b.waterTop) >= a.waterTop - 1, "water spills at " + (x0 - r + i) + "," + (z0 - r + j) + " beside " + f);
                }
            }
            if (curtain > 0 && deepest >= 2) good++;
            else System.out.printf("not drawn: %d falling, deep %d: %s%n", curtain, deepest, f);
        }
        assertTrue(good >= 0.9 * all, good + " of " + all);
    }
}
