package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.*;

import com.earthterrain.gen.core.BiomeId;
import com.earthterrain.gen.core.Biomes;
import com.earthterrain.gen.core.RegionSource;
import java.util.EnumSet;
import java.util.Set;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** G1.4.13: the biomes a chunk stores are the biome source's ({@code surfaceBiomeAt}) and those its surface blocks were chosen by. */
@Tag("slow")
class ChunkBiomesTest {
    private static final RiverScan.Source S42 = SeaCavesTest.SRC, S777 = new RiverScan.Source(777, null), S867 = new RiverScan.Source(8675309, null);

    /** What the 9 x 9 chunks round a point hold. */
    private static final class Seen {
        int changed, dryRiver, land, snow;
        final Set<BiomeId> stored = EnumSet.noneOf(BiomeId.class);
    }

    private static Seen look(RegionSource src, int x, int z) {
        Seen all = new Seen();
        IntStream.range(0, 81).parallel().forEach(k -> {
            int x0 = ((x >> 4) + k % 9 - 4) * 16, z0 = ((z >> 4) + k / 9 - 4) * 16;
            BiomeId[] q = new BiomeId[16];
            new ColumnSampler(src).chunkBiomes(x0, z0, q);
            // The other callers: one sampler for all of a thread's lookups, and the chunk fill's own.
            ColumnSampler source = ColumnSampler.forThread(src), fill = new ColumnSampler(src);
            fill.prepareRivers(x0, z0, x0 + 15, z0 + 15);
            ColumnSampler.Column c = new ColumnSampler.Column();
            Seen s = new Seen();
            for (int i = 15; i >= 0; i--) {
                int bx = x0 + i % 4 * 4 + 2, bz = z0 + i / 4 * 4 + 2;
                assertEquals(source.surfaceBiomeAt(bx, bz), q[i], "biome source at " + bx + "," + bz);
                fill.sample(bx, bz, c);
                assertEquals(c.biome, q[i], "surface blocks at " + bx + "," + bz);
                s.stored.add(q[i]);
                if (c.waterTop <= c.surfaceY) assertFalse(q[i].isOcean(), "sea biome on dry ground at " + bx + "," + bz + " y" + c.surfaceY);
                fill.sampleCore(bx, bz, c); // without the strips the fill floods between two waters
                if ((c.river || c.lake) && !c.pond && c.waterTop > c.surfaceY && !source.biomeAt(bx, bz).isOcean())
                    assertTrue(q[i] == BiomeId.RIVER || q[i] == BiomeId.FROZEN_RIVER, "river water at " + bx + "," + bz + ": " + q[i]);
                if (source.biomeAt(bx, bz) != q[i]) s.changed++;
                if ((q[i] == BiomeId.RIVER || q[i] == BiomeId.FROZEN_RIVER) && c.waterTop <= c.surfaceY && !c.river) s.dryRiver++;
                if (Biomes.snowy(q[i])) s.snow++; else if (Biomes.isLand(q[i])) s.land++;
            }
            synchronized (all) {
                all.changed += s.changed; all.dryRiver += s.dryRiver; all.land += s.land; all.snow += s.snow;
                all.stored.addAll(s.stored);
            }
        });
        return all;
    }

    @Test
    void floodplainSwampIsInTheChunk() {
        Seen s = look(S42, 2584, 10265);
        assertTrue(s.changed > 50 && s.stored.contains(BiomeId.SWAMP), s.changed + " " + s.stored);
    }

    @Test
    void riverBanksHaveTheLandsBiome() {
        Seen s = look(S777, 3606, -6174);
        assertTrue(s.changed > 0 && s.land > 0, s.changed + " " + s.stored);
        assertEquals(0, s.dryRiver);
    }

    @Test
    void beachAndSeaStack() {
        Seen s = look(S867, -6014, -3774);
        assertTrue(s.changed > 0 && s.stored.contains(BiomeId.BEACH), s.changed + " " + s.stored);
        Seen t = look(S42, 5310, 4948);
        assertTrue(t.stored.stream().anyMatch(BiomeId::isOcean), "" + t.stored);
    }

    @Test
    void snowLine() {
        Seen s = look(S777, -5790, -3422);
        assertTrue(s.changed > 0 && s.snow > 0 && s.land > 0, s.changed + " " + s.snow + " " + s.land + " " + s.stored);
    }

    @Test
    void regionBorder() {
        assertFalse(look(S42, 8192, 1166).stored.isEmpty());
        assertFalse(look(S867, 8192, 8192).stored.isEmpty());
    }

    /** The cave biomes ask for the ground of the same 16 columns again, for every section: from memory. */
    @Test
    void groundIsSampledOnce() {
        for (int[] at : new int[][] {{2584, 10265}, {-1302, -1310}, {5310, 4948}}) {
            int x0 = at[0] >> 4 << 4, z0 = at[1] >> 4 << 4;
            ColumnSampler cs = new ColumnSampler(S42);
            cs.chunkBiomes(x0, z0, new BiomeId[16]);
            var had = cs.coreSamples;
            for (int s = 0; s < 3; s++) for (int k = 0; k < 64; k++) cs.surfaceYAt(x0 + k / 16 * 4 + 2, z0 + k % 4 * 4 + 2);
            assertEquals(had, cs.coreSamples, "sampled again at " + x0 + "," + z0);
        }
    }
}
