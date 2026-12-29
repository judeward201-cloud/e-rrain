package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.Rocks;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.Map;

/**
 * Counts boulders and crags by the kind of place and by material (G1.9.33), and finds the chunk with most boulders.
 * gradlew runBiomeAudit -PauditMain=com.earthterrain.gen.chunk.RocksScan --args="seed ..."
 */
public final class RocksScan {
    public static void main(String[] a) {
        String[] names = {"flat <0.1", "gentle <0.3", "slope <0.6", "steep", "cliff within 24"};
        for (String arg : a) {
            long seed = Long.parseLong(arg);
            RiverScan.Source src = new RiverScan.Source(seed, Path.of("build/slopeview-" + seed));
            int[] chunks = new int[5], boulders = new int[5], crags = new int[5];
            Map<Rocks.Stone, Integer> kinds = new EnumMap<>(Rocks.Stone.class);
            int most = 0;
            String where = "";
            StringBuilder spots = new StringBuilder();
            long nanos = 0;
            for (int cz = -380; cz < 380; cz += 9) for (int cx = -380; cx < 380; cx += 9) {
                RockGround g = new RockGround(src, cx, cz);
                int x = cx * 16 + 8, z = cz * 16 + 8;
                if (g.biome(x, z) == null) continue;
                double slope = g.slope(), face = 0;
                for (int j = -16; j < 24; j += 8) for (int i = -16; i < 24; i += 8) {
                    int h = g.height(x - 8 + i, z - 8 + j);
                    face = Math.max(face, Math.max(Math.abs(h - g.height(x + i, z - 8 + j)), Math.abs(h - g.height(x - 8 + i, z + j))) / 8.0);
                }
                int k = face >= 1.25 ? 4 : slope < 0.1 ? 0 : slope < 0.3 ? 1 : slope < 0.6 ? 2 : 3, n = 0;
                chunks[k]++;
                g = new RockGround(src, cx, cz);
                long t = System.nanoTime();
                var rocks = Rocks.inChunk(src.wn, cx, cz, g);
                nanos += System.nanoTime() - t;
                for (Rocks.Rock r : rocks) {
                    if (!r.boulder() && r.a() > 6 && k < 3) spots.append(" ").append(r.x()).append(",").append(r.z());
                    if (r.boulder()) { boulders[k]++; n++; kinds.merge(g.material(r), 1, Integer::sum); } else crags[k]++;
                }
                if (n > most) { most = n; where = x + "," + z; }
            }
            int all = 0;
            for (int c : chunks) all += c;
            System.out.printf("seed %d: %s, most %d at %s, %.2f ms per chunk%n", seed, kinds, most, where, nanos / 1e6 / all);
            System.out.println("  big crags:" + spots.substring(0, Math.min(120, spots.length())));
            for (int k = 0; k < 5; k++) System.out.printf("  %-16s %5d chunks: boulders %.3f, crags %.3f per chunk%n", names[k], chunks[k], boulders[k] / (double) chunks[k], crags[k] / (double) chunks[k]);
        }
    }
}
