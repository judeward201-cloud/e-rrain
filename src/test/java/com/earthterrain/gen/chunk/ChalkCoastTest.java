package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.earthterrain.gen.core.RegionSource;
import com.earthterrain.gen.core.RockField;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * G1.7.2.1.11: chalk cliffs like Old Harry. Sheer from top to bottom, level and green up to the brink, white all through; the headland ends in blocks, each smaller than the
 * one before, with open water between them. Rivers and lakes stay, nothing is cut off at a border, and all is the same whoever asks first.
 */
@Tag("slow")
class ChalkCoastTest {
    private static final int SEA = ColumnSampler.SEA_TOP;
    /** {seed, x, z} of headlands, from "WaveWearScan chalk 3 seed". BORDER lies where two regions meet. */
    static final int[][] HEADS = {{42, -2304, -1062}, {777, -5688, 6162}, {8675309, -2898, -4302}};
    static final int[] PILLAR = {42, -12630, -8580}, BORDER = {42, -11712, -8286};

    /** The chalk that cliffs are made from is the chalk the blocks show. */
    @Test
    void chalkBedIsTheRockOfTheBlocks() {
        RockField rf = new RockField(OldCoastTest.src(new int[] {42}).noise());
        double[] buf = new double[2];
        int chalk = 0;
        for (int x = -20000; x < 20000; x += 370) for (int z = -20000; z < 20000; z += 410) {
            rf.column(x, z);
            if (rf.chalk(0, buf) < 1) continue;
            boolean in = buf[0] >= 0 && buf[1] > 0;
            assertEquals(in, rf.rock(63) == RockField.CHALK, "at " + x + "," + z + ": " + buf[0] + " under, " + buf[1] + " over");
            if (in) chalk++;
        }
        assertTrue(chalk > 500, "chalk at only " + chalk + " places");
    }

    @Test
    void faceIsSheerAndTopIsWhole() {
        for (double rise = 0.005; rise < 0.8; rise += 0.005) {
            assertEquals(0, ChalkCoast.face(0, rise));
            assertEquals(1, ChalkCoast.face(0.2 + 1.5, rise), 1e-9);
            if (rise < 0.6) assertEquals(1, ChalkCoast.face(5 * rise, rise), 1e-9, "not whole five blocks from the water at a rise of " + rise);
        }
    }

    /** Beside the water the ground is either the sea, or as high as the cliff: hardly anything between, and grass on top. */
    @Test
    void cliffsAreSheerAndLevelUpToTheBrink() {
        for (int[] s : HEADS) {
            OldCoast.Rib r = OldCoastTest.rib(OldCoastTest.src(s), s);
            ColumnSampler cs = new ColumnSampler(OldCoastTest.src(s));
            ColumnSampler.Column c = new ColumnSampler.Column();
            int high = 0, between = 0, turf = 0, white = 0, land = 0;
            for (int dz = -100; dz <= 100; dz += 2) for (int dx = -100; dx <= 100; dx += 2) {
                cs.sample(s[1] + dx, s[2] + dz, c);
                if (c.surfaceY <= SEA + 2) continue;
                land++;
                if (c.chalk) white++;
                if (c.surfaceY - SEA < 0.6 * r.cliff()) { between++; continue; }
                high++;
                if (!c.ledge && c.faceSlope < 0.9) turf++;
            }
            String at = " at " + s[1] + "," + s[2] + ": " + high + " high, " + between + " between, " + turf + " with turf, " + white + " chalk of " + land;
            assertTrue(high > 800, "little land" + at);
            assertTrue(between < 0.2 * high, "not sheer" + at);
            assertTrue(turf > 0.75 * high, "bare top" + at);
            assertTrue(white > 0.9 * land, "not chalk" + at);
        }
    }

    @Test
    void headlandEndsInSmallerAndSmallerBlocks() {
        for (int[] s : HEADS) {
            RegionSource src = OldCoastTest.src(s);
            OldCoast.Rib r = OldCoastTest.rib(src, s);
            assertTrue(r.chalk() && r.stacks() >= 2, "only " + r.stacks() + " blocks at " + s[1] + "," + s[2]);
            OldCoastTest.whole(src, s);
            ColumnSampler cs = new ColumnSampler(src);
            ColumnSampler.Column c = new ColumnSampler.Column();
            RockField rf = new RockField(src.noise());
            OldCoast.Piece last = null;
            for (OldCoast.Piece p : r.pieces()) {
                if (last != null) {
                    assertTrue(p.half() < last.half() && p.high() < last.high() + 3, "a larger block further out at " + s[1] + "," + s[2]);
                    // Open water between the two, from side to side.
                    double u = (last.b() + p.a()) / 2;
                    for (int v = -20; v <= 20; v++) {
                        int x = (int) Math.round(r.x() + u * Math.cos(r.way()) - v * Math.sin(r.way())), z = (int) Math.round(r.z() + u * Math.sin(r.way()) + v * Math.cos(r.way()));
                        cs.sample(x, z, c);
                        assertTrue(c.surfaceY <= SEA + 2, "gap closed at " + x + "," + z);
                    }
                }
                last = p;
            }
            for (int i = 0; i < r.n() * r.n(); i += 5) {
                int x = r.x0() + i % r.n(), z = r.z0() + i / r.n();
                if (r.at(x, z) < 0) continue;
                cs.sample(x, z, c);
                assertTrue(c.chalk);
                if (c.surfaceY < SEA + 5) continue;
                rf.column(x, z);
                for (int y = SEA + 1; y <= c.surfaceY - 1; y += 3) assertEquals(RockField.CHALK, rf.rock(y), "not white at " + x + "," + y + "," + z);
            }
        }
    }

    @Test
    void pillarStandsInTheSea() {
        OldCoast.Rib r = OldCoastTest.rib(OldCoastTest.src(PILLAR), PILLAR);
        assertTrue(r.chalk() && r.pieces().size() == 1 && r.pieces().get(0).a() > 0);
        OldCoast.Piece p = r.pieces().get(0);
        assertTrue(r.high(p) >= 0.6 * r.cliff(), r.high(p) + " high before a cliff of " + r.cliff());
    }

    @Test
    void sameInAnyOrderAndOnARegionBorder() {
        OldCoastTest.sameEverywhere(OldCoastTest.src(HEADS[0]), HEADS[0]);
        assertTrue(WaveWearScan.border(new ColumnSampler(OldCoastTest.src(BORDER)), BORDER[1], BORDER[2], 60), "not on a region border any more");
        OldCoastTest.whole(OldCoastTest.src(BORDER), BORDER);
        OldCoastTest.sameEverywhere(OldCoastTest.src(BORDER), BORDER);
    }

    /** The cliffs take nothing from rivers and lakes, and the sea stays where it was but for the coves. */
    @Test
    void riversAndLakesStay() {
        for (int[] s : HEADS) {
            ColumnSampler cs = new ColumnSampler(OldCoastTest.src(s));
            ColumnSampler.Column c = new ColumnSampler.Column();
            for (int dz = -600; dz <= 600; dz += 9) for (int dx = -600; dx <= 600; dx += 9) {
                cs.sampleGround(s[1] + dx, s[2] + dz, c);
                if (!c.chalk) continue;
                assertFalse(c.river || c.lake || c.nearLake, "in fresh water at " + (s[1] + dx) + "," + (s[2] + dz));
                assertTrue(cs.edgeForTests() >= SeaCliffs.RIVER_LO, "beside a river at " + (s[1] + dx) + "," + (s[2] + dz));
                assertTrue(c.waterTop == Integer.MIN_VALUE || c.waterTop == SEA);
            }
        }
    }
}
