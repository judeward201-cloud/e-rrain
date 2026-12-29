package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.earthterrain.gen.core.GenSettings;
import com.earthterrain.gen.core.WorldNoise;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** G1.7.2.1.1: waves open weak spots on exposed hard headlands, nothing in sheltered bays or soft rock, the same in any order. */
class WaveWearTest {
    /** A drawn coast: land north of z = 0 with a headland of a given width reaching 300 blocks south into the sea. */
    private static class Drawn implements WaveWear.Place {
        double half = 60, hardness = 1.35, bed = 0, exposure = 0.6;
        int top = 30;
        boolean massive = true, bay;

        boolean land(int x, int z) {
            if (z < 0 || z < 300 && Math.abs(x) < half) return true;
            // Closed in all round from 100 blocks out.
            return bay && (z > 400 || Math.abs(x) > half + 100);
        }
        @Override public int ground(int x, int z) { return land(x, z) ? ColumnSampler.SEA_TOP + top : 0; }
        @Override public boolean farSea(int x, int z) { return !land(x, z); }
        @Override public double exposure(int x, int z) { return exposure; }
        @Override public double hardness(int x, int z) { return hardness; }
        @Override public boolean massive(int x, int z) { return massive; }
        @Override public double bedStep(int x, int z) { return bed; }
    }

    private static WaveWear on(Drawn d) {
        return new WaveWear(d, 42, new WorldNoise(42, GenSettings.DEFAULT).rock);
    }

    /** Shore blocks of the headland by kind, and the deepest wear in the last slot. */
    private static double[] kinds(Drawn d) {
        WaveWear w = on(d);
        double[] n = new double[5];
        for (int z = 20; z < 302; z++) for (int x = (int) -d.half - 2; x <= d.half + 2; x++) {
            WaveWear.Wear a = w.at(x, z);
            if (a == null) continue;
            n[a.kind]++;
            n[4] = Math.max(n[4], a.depth);
        }
        return n;
    }

    @Test
    void cavesOpenAlongCracksOfAHardHeadland() {
        Drawn d = new Drawn();
        double[] n = kinds(d);
        assertTrue(n[WaveWear.CAVE] > 10, "no caves");
        assertTrue(n[4] <= WaveWear.DEEPEST);
        // Only at the cracks, and only at the shore.
        WaveWear w = on(d);
        for (int z = 20; z < 302; z++) for (int x = -60; x <= 60; x++) {
            WaveWear.Wear a = w.at(x, z);
            if (a == null) continue;
            // A crack may cut off the corner at the point, but nothing goes through 120 blocks.
            assertTrue(a.kind < WaveWear.ARCH || z > 300 - WaveWear.WIDEST, "through at " + x + "," + z);
            assertTrue(w.crack(x, z) > 0, "opened without a crack at " + x + "," + z);
            assertTrue(Math.abs(x) >= 60 - WaveWear.SHORE - 1 || z >= 300 - WaveWear.SHORE - 1, "inland at " + x + "," + z);
        }
    }

    @Test
    void narrowHeadlandsBreakThroughAndLowOnesFall() {
        Drawn d = new Drawn();
        d.half = 12;
        double[] n = kinds(d);
        assertTrue(n[WaveWear.ARCH] > 0, "no arch through 24 blocks");
        d.half = 5;
        d.top = WaveWear.LOW_OPENING + WaveWear.ROOF - 1;
        n = kinds(d);
        assertEquals(0, n[WaveWear.ARCH], "a roof with too little rock holds");
        // A thin, high rib is worn through more than twice: its roof is gone.
        d.half = 3;
        d.top = 30;
        n = kinds(d);
        assertTrue(n[WaveWear.STACK] > 0, "no stack");
    }

    @Test
    void nothingInShelterSoftRockSoundRockOrLowShores() {
        Drawn d = new Drawn();
        d.exposure = 0.2;
        assertEquals(0, kinds(d)[4], "sheltered on the map");
        d = new Drawn();
        d.bay = true;
        assertEquals(0, kinds(d)[4], "a closed bay");
        d = new Drawn();
        d.hardness = 0.85;
        assertEquals(0, kinds(d)[4], "chalk");
        d = new Drawn();
        d.top = 4;
        assertEquals(0, kinds(d)[4], "low shore");
        d = new Drawn();
        d.massive = false;
        assertEquals(0, kinds(d)[4], "beds without a soft layer");
        d.bed = 0.5;
        assertTrue(kinds(d)[4] > WaveWear.LEAST, "a soft layer at the waterline");
    }

    @Test
    void harderRockAndLessOpenWaterMeanLessWear() {
        Drawn d = new Drawn();
        double hard = kinds(d)[4];
        d.hardness = 1.6;
        assertTrue(kinds(d)[4] < hard);
        WaveWear w = on(d);
        assertTrue(w.open(0, 299) > w.open(60, 20), "the point lies more open than the corner by the coast");
    }

    /** A coast along z = 0 with a cove cut in it, 24 wide and 40 deep; the sea to the south, or only a pond of 60 blocks. */
    private static Drawn cove(boolean pond) {
        return new Drawn() {
            @Override boolean land(int x, int z) { return z < 0 && !(Math.abs(x) < 12 && z > -40) || pond && (z > 60 || Math.abs(x) > 60); }
        };
    }

    @Test
    void wavesRunRoundCornersButNotIntoClosedWater() {
        WaveWear sea = on(cove(false)), pond = on(cove(true));
        // At the head of the cove and at its side little open water is seen straight; the waves come in through the mouth.
        for (int[] q : new int[][]{{0, -41}, {13, -20}}) {
            assertTrue(sea.waves(q[0], q[1]) > sea.open(q[0], q[1]) + 0.1, "no waves at " + q[0] + "," + q[1]);
            assertTrue(sea.waves(q[0], q[1]) < sea.waves(0, 20), "stronger than outside");
            assertTrue(pond.waves(q[0], q[1]) < WaveWear.OPEN_LO, "waves on a pond");
        }
        // On an open straight coast there is hardly more than what comes straight.
        assertTrue(sea.waves(300, -1) < sea.open(300, -1) + 0.15);
    }

    @Test
    void aLowCrestFallsWhereASlightlyHigherOneHolds() {
        Drawn d = new Drawn();
        d.half = 4; // waves cut little into so low a cliff: only a thin rib opens
        d.top = WaveWear.LOW_OPENING + WaveWear.ROOF;
        double[] holds = kinds(d);
        d.top--;
        double[] falls = kinds(d);
        assertEquals(0, falls[WaveWear.ARCH], "arch without room for a roof");
        assertTrue(holds[WaveWear.ARCH] > 0, "no arch under a crest that holds");
    }

    /** Real shore on a region border: two samplers that come to it from opposite ends, and one that starts in the middle. */
    @Test
    @Tag("slow")
    void sameAcrossARegionBorderInAnyOrder() {
        RiverScan.Source src = new RiverScan.Source(777, null);
        ColumnSampler cs = new ColumnSampler(src);
        WaveWear a = new WaveWear(cs), b = new WaveWear(new ColumnSampler(src));
        int x0 = 12, z0 = -3040, w = 80, h = 80, step = 2, found = 0;
        WaveWear.Wear[] first = new WaveWear.Wear[w * h];
        Set<Integer> owners = new HashSet<>();
        for (int k = 0; k < w * h; k++) {
            int x = x0 + k % w * step, z = z0 + k / w * step;
            first[k] = a.at(x, z);
            owners.add(java.util.Arrays.hashCode(cs.ownerRegion(x, z)));
            if (first[k] != null) found++;
        }
        assertTrue(owners.size() > 1, "no region border here");
        assertTrue(found > 20, "too little wear to compare: " + found);
        for (int k = w * h - 1; k >= 0; k--) {
            int x = x0 + k % w * step, z = z0 + k / w * step;
            WaveWear.Wear q = b.at(x, z), p = first[k];
            if (p == null) { assertNull(q, "only one order wears " + x + "," + z); continue; }
            assertNotNull(q, "only one order wears " + x + "," + z);
            assertEquals(p.depth, q.depth, "depth at " + x + "," + z);
            assertEquals(p.kind, q.kind, "kind at " + x + "," + z);
            assertEquals(p.through, q.through, "through at " + x + "," + z);
        }
        for (int k = 0; k < w * h; k += 97) if (first[k] != null)
            assertEquals(first[k].depth, new WaveWear(new ColumnSampler(src)).at(x0 + k % w * step, z0 + k / w * step).depth, "alone");
    }
}
