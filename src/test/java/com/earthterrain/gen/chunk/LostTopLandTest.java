package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.*;

import com.earthterrain.gen.core.GenSettings;
import com.earthterrain.gen.core.LostTop;
import com.earthterrain.gen.core.RegionMaps;
import com.earthterrain.gen.core.RegionSource;
import com.earthterrain.gen.core.WorldNoise;
import com.earthterrain.volcano.core.EruptionClock;
import com.earthterrain.volcano.core.LavaFlow;
import com.earthterrain.volcano.core.PyroFlow;
import com.earthterrain.volcano.core.TopLoss;
import com.earthterrain.volcano.core.Vents;
import com.earthterrain.volcano.run.Beds;
import com.earthterrain.volcano.run.MadeGround;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Land made after a volcano lost its top (G4.1.1.12): the steep one at seed 777, -12707, 17942. */
@Tag("slow")
class LostTopLandTest {
    private static final RegionSource OLD = RiverScan.Source.shared(777);

    private static RegionSource without(LostTop t) {
        return new RegionSource() {
            @Override public long seed() { return OLD.seed(); }
            @Override public GenSettings settings() { return OLD.settings(); }
            @Override public WorldNoise noise() { return OLD.noise(); }
            @Override public RegionMaps region(int rx, int rz) { return OLD.region(rx, rz); }
            @Override public List<LostTop> lostTops() { return List.of(t); }
        };
    }

    private static final com.earthterrain.gen.core.Volcanoes.Volcano V = OLD.noise().volcanoes.in(-12800, 17800, -12600, 18100).get(0);

    private static LostTop shape() {
        ColumnSampler was = new ColumnSampler(OLD);
        ColumnSampler.Column a = new ColumnSampler.Column();
        return LostTop.of(V, 7, (x, z) -> {
            was.sample(x, z, a);
            return Math.max(a.surfaceY, a.waterTop);
        });
    }

    /** What streams can be filled and come back is read from the new land: none in the bowl, and none that has rubble on it. */
    @Test
    void aBedHasOneOwner() {
        LostTop t = shape();
        ColumnSampler now = new ColumnSampler(without(t));
        ColumnSampler.Column c = new ColumnSampler.Column();
        Beds beds = new Beds(new ColumnSampler(without(t)), k -> true);
        int far = (int) t.far() >> 4, wet = 0;
        for (int j = -far; j <= far; j += 3) for (int i = -far; i <= far; i += 3) {
            int cx = ((int) V.x() >> 4) + i, cz = ((int) V.z() >> 4) + j;
            var plan = beds.plan(cx, cz);
            for (int k = 0; k < 256; k += 3) {
                if (!plan.lavaFills(k) && !plan.flowFills(k, 1000)) continue;
                int x = (cx << 4) + (k & 15), z = (cz << 4) + (k >> 4);
                wet++;
                now.sample(x, z, c);
                assertEquals(0, c.blown, "rubble in the stream at " + x + " " + z);
                assertEquals(c.surfaceY, plan.bed[k]);
                assertTrue(plan.top[k] <= t.cap(x, z), "in the air at " + x + " " + z);
            }
        }
        assertTrue(wet > 0, "streams round it");
    }

    @Test
    void lavaAndFlowsGoByTheNewGround() {
        LostTop t = shape();
        RegionSource land = without(t);
        ColumnSampler now = new ColumnSampler(land);
        ColumnSampler.Column c = new ColumnSampler.Column();
        EruptionClock.Eruption e = new EruptionClock(777).eruption(V, 0), rest = TopLoss.rest(e, (e.start() + e.end()) / 2);
        MadeGround ground = new MadeGround(new ColumnSampler(land), k -> true);
        int[] vent = Vents.find(V, rest, ground);
        assertNotNull(vent);
        LavaFlow lava = new LavaFlow(ground, vent[0], vent[1], rest.lava(), false, rest.seed());
        java.util.Set<Long> seen = new java.util.HashSet<>();
        for (int n = 0; n < 10_000 && !lava.ended(); n++) lava.step(100_000, Integer.MAX_VALUE, 0, (x, y, z) -> {
            if (!seen.add(PyroFlow.key(x, z))) return;
            now.sample(x, z, c);
            assertEquals(c.surfaceY + 1, y, "the first lava lies on the new ground at " + x + " " + z);
        });
        assertTrue(seen.size() > 100, "columns: " + seen.size());

        java.util.Map<Long, Float> asked = new java.util.HashMap<>();
        PyroFlow flow = new PyroFlow(V, 5, (x, z) -> asked.computeIfAbsent(PyroFlow.key(x, z), k -> {
            now.sample(x * 4 + 2, z * 4 + 2, c);
            return (float) Math.max(c.surfaceY, c.waterTop);
        }), LostTop.DEEP * V.height());
        while (flow.step(1_000_000)) { }
        assertTrue(flow.done());
        // Out through the opening, not up over the walls.
        double out = 0, way = 0;
        int n = flow.tracks().size();
        for (PyroFlow.Track k : flow.tracks()) {
            double u = (k.at()[k.at().length - 3] - V.x()) * t.ux() + (k.at()[k.at().length - 1] - V.z()) * t.uz();
            out += Math.signum(u) / n;
            way += u / n;
        }
        System.out.println("FLOW after the loss: " + out + " out, " + way + " blocks toward the opening, which ends at " + t.open());
        assertTrue(out > 0.8 && way > t.open(), "through the opening: " + out + ", " + way + " blocks, the opening is " + t.open());
    }

    @Test
    void theLandGoesByTheNewShape() {
        var v = V;
        ColumnSampler was = new ColumnSampler(OLD);
        ColumnSampler.Column a = new ColumnSampler.Column(), b = new ColumnSampler.Column(), n = new ColumnSampler.Column();
        LostTop t = shape();
        ColumnSampler now = new ColumnSampler(without(t));
        int cut = 0, piled = 0, highWas = 0, highNow = 0, far = (int) t.far() + 40;
        for (int j = -far; j < far; j += 9) for (int i = -far; i < far; i += 9) {
            int x = (int) v.x() + i, z = (int) v.z() + j, cap = t.cap(x, z);
            was.sample(x, z, a);
            now.sample(x, z, b);
            String at = x + " " + z;
            if (Math.hypot(i, j) < 2 * v.crater()) { highWas = Math.max(highWas, a.surfaceY); highNow = Math.max(highNow, b.surfaceY); }
            assertTrue(b.surfaceY <= cap && b.waterTop <= cap, "over the bowl at " + at);
            if (a.surfaceY > cap || a.waterTop > cap) {
                cut++;
                assertTrue(b.blown != 0 && b.waterTop == Integer.MIN_VALUE && b.roofLo == Integer.MIN_VALUE, "dry, bare and whole at " + at);
                assertTrue(b.surfaceY >= cap - 90, "no pit at " + at + ": " + b.surfaceY + " under " + cap);
            } else if (b.blown == 0) {
                assertEquals(a.surfaceY, b.surfaceY, "ground beside it at " + at);
                assertEquals(a.waterTop, b.waterTop, "water beside it at " + at);
                if (b.waterTop > b.surfaceY) for (int k = 0; k < 4; k++) {
                    now.sample(x + (k - 1) % 2, z + (k - 2) % 2, n);
                    assertTrue(n.blown == 0 || n.surfaceY >= b.waterTop, "water stands open at " + at);
                }
            } else {
                piled++;
                assertTrue(b.surfaceY >= a.surfaceY && b.surfaceY - Math.max(a.surfaceY, a.waterTop) <= LostTop.HUMMOCK, "rubble at " + at);
            }
        }
        assertTrue(cut > 500 && piled > 50, cut + " cut, " + piled + " piled");
        assertTrue(highNow < highWas - 10, "lower: " + highWas + " to " + highNow);
    }
}
