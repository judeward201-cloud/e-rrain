package com.earthterrain.gen.chunk;

import com.earthterrain.gen.underground.CaveEntrances;
import com.earthterrain.gen.underground.CaveField;
import java.util.List;
import java.util.stream.IntStream;

/**
 * Lists the cave entrances that {@link CaveEntrances#KEEP_LIPS} stops, with the blocks they would leave hanging: where
 * {@link OverhangCaveTest} takes its cells from. gradlew runOverhangCaveScan --args="seed x0 z0 x1 z1" (blocks)
 */
public final class OverhangCaveScan {
    private OverhangCaveScan() {}

    public static void main(String[] a) {
        long seed = Long.parseLong(a[0]);
        int cell = 96, x0 = Math.floorDiv(Integer.parseInt(a[1]), cell), z0 = Math.floorDiv(Integer.parseInt(a[2]), cell);
        int w = Math.floorDiv(Integer.parseInt(a[3]), cell) - x0 + 1, h = Math.floorDiv(Integer.parseInt(a[4]), cell) - z0 + 1;
        RiverScan.Source src = RiverScan.Source.shared(seed);
        CaveEntrances.KEEP_LIPS = false;
        CaveEntrances without = new CaveEntrances(new CaveField(seed), src);
        List<Integer> made = IntStream.range(0, w * h).parallel().filter(i -> without.at(x0 + i % w, z0 + i / w).kind() != 0).boxed().toList();
        CaveEntrances.KEEP_LIPS = true;
        CaveEntrances with = new CaveEntrances(new CaveField(seed), src);
        List<String> stopped = made.parallelStream().filter(i -> with.at(x0 + i % w, z0 + i / w).kind() == 0).map(i -> {
            CaveEntrances.Entrance e = without.at(x0 + i % w, z0 + i / w);
            return "cell " + (x0 + i % w) + "," + (z0 + i / w) + " at " + e.x() + "," + e.y() + "," + e.z()
                + " kind " + e.kind() + ": " + OverhangCaveTest.floating(src, e) + " blocks hanging";
        }).toList();
        stopped.forEach(System.out::println);
        System.out.println("entrances " + made.size() + ", stopped by KEEP_LIPS " + stopped.size());
    }
}
