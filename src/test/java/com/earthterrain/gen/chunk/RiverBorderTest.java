package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.*;

import com.earthterrain.gen.core.RegionMaps;
import com.earthterrain.gen.core.RiverNetwork;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Rivers go on across region borders (G1.5.5.24). Before: 102 of 187 crossings stopped dead or began from nothing. */
@Tag("slow")
class RiverBorderTest {
    private static final RiverScan.Source SRC = new RiverScan.Source(8675309L, null);

    /** Region (5,0)'s east and south borders: on feat/river-ends 8 of 13 crossings broken. */
    @Test
    void riversLeavingARegionGoOnInTheNext() {
        ColumnSampler cs = new ColumnSampler(SRC);
        RegionMaps r = SRC.region(0, 0);
        List<RiverBorderScan.Crossing> cr = RiverBorderScan.crossings(cs, r, SRC.region(1, 0));
        cr.addAll(RiverBorderScan.crossings(cs, r, SRC.region(0, 1)));
        long broken = cr.stream().filter(c -> c.kind().equals("end") || c.kind().equals("start")).count();
        long ok = cr.stream().filter(c -> c.kind().equals("ok")).count();
        assertTrue(ok >= 10, "crossings " + ok);
        assertTrue(broken <= 2 && broken * 8 <= cr.size(), "broken " + broken + " of " + cr.size() + ": " + cr);
        // Every exit of a region's own river into the next region is a river there.
        RegionMaps b = SRC.region(1, 0);
        byte[] marks = cs.network(b).river;
        int in = r.inner, gi = 1 * in - 1;
        for (int gj = 0; gj < in; gj++) {
            int c = r.index(gi, gj), q = r.receiver[c];
            if (r.river[c] == 0 || r.height[c] <= 0 || q < 0 || r.globalI(q) < 1 * in) continue;
            int s = b.index(r.globalI(q), r.globalJ(q));
            assertTrue(marks[s] != 0 || b.isLake(s) || b.height[s] <= 0, "exit at cell " + gi + "," + gj + " not continued");
        }
    }

    /**
     * Summed over regions of two seeds (G1.5.5.3): of 213 crossings of 21 regions 3 were broken, all thin streams beside another river,
     * and of 41 lakes at a border 2 were cut off, 0 had two levels. {@link RiverBorderScan} lists them.
     */
    @Test
    void riversAndLakesGoOnOverTheBordersOfSeveralRegions() {
        int crossings = 0, broken = 0, lakes = 0, cut = 0;
        StringBuilder at = new StringBuilder();
        for (long[] g : new long[][]{{42, 0, 0}, {777, -1, 1}}) {
            RiverScan.Source src = RiverScan.Source.shared(g[0]);
            ColumnSampler cs = new ColumnSampler(src);
            RegionMaps r = src.region((int) g[1], (int) g[2]);
            for (RegionMaps o : List.of(src.region(r.rx + 1, r.rz), src.region(r.rx, r.rz + 1))) {
                for (RiverBorderScan.Crossing c : RiverBorderScan.crossings(cs, r, o)) {
                    crossings++;
                    if (c.kind().equals("end") || c.kind().equals("start")) { broken++; at.append(' ').append(c); }
                }
                for (RiverBorderScan.LakeAt l : RiverBorderScan.lakes(cs, r, o)) {
                    lakes++;
                    if (l.kind().equals("cut")) { cut++; at.append(' ').append(l); }
                    if (l.kind().equals("whole")) assertTrue(l.step() < 0.5, "one lake, two levels: " + l);
                }
            }
        }
        assertTrue(crossings >= 20 && lakes >= 4, "too little to judge: " + crossings + " crossings, " + lakes + " lakes");
        assertTrue(broken * 10 <= crossings, broken + " of " + crossings + " crossings broken:" + at);
        assertTrue(cut <= 3, cut + " of " + lakes + " lakes cut off:" + at);
    }

    /**
     * G1.9.41: near a corner a region drew a river of flow 36 to the border because a third region has one there, and the region behind the
     * border, which that third one lies diagonal to, had none: a stub of one cell. Without {@code RiverNetwork.OWN_BORDERS} it is marked.
     */
    @Test
    void noStubsNearACorner() {
        RiverScan.Source src = RiverScan.Source.shared(42);
        ColumnSampler cs = new ColumnSampler(src);
        RegionMaps m = src.region(12, 6), o = src.region(13, 6);
        int c = m.index(3327, 1788), r = m.receiver[c];
        assertEquals(3328, m.globalI(r), "the ground sends its water elsewhere now: pick another place with SteepDropDiag stubs");
        boolean goesOn = cs.network(o).river[o.index(m.globalI(r), m.globalJ(r))] != 0;
        assertEquals(goesOn, cs.network(m).river[c] != 0, "a river on one side of the border only");
    }

    /** The marks come from the finished maps only: the same whichever region's network is built first. */
    @Test
    void marksDoNotDependOnBuildOrder() {
        RiverScan.Source a = new RiverScan.Source(8675309L, null), b = new RiverScan.Source(8675309L, null);
        ColumnSampler ca = new ColumnSampler(a), cb = new ColumnSampler(b);
        cb.network(b.region(6, 0));
        cb.network(b.region(5, 1));
        byte[] first = ca.network(a.region(5, 0)).river, later = cb.network(b.region(5, 0)).river;
        assertArrayEquals(first, later);
        RiverNetwork na = ca.network(a.region(5, 0)), nb = cb.network(b.region(5, 0));
        assertArrayEquals(na.level, nb.level);
    }
}
