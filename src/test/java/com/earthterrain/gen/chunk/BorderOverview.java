package com.earthterrain.gen.chunk;

import java.io.File;

/** Pictures of the ground round region borders, to look at: gradlew runBorderOverview. The checks are in {@link BorderSeamTest}. */
public final class BorderOverview {
    private BorderOverview() {}

    public static void main(String[] a) throws Exception {
        RiverScan.Source src = RiverScan.Source.shared(8675309L);
        File dir = new File("build/maps/border");
        BorderScan.png(BorderScan.sample(src, 8192 - 1536, 8192 - 1536, 768, 4), new File(dir, "corner_8192_8192.png"));
        BorderScan.png(BorderScan.sample(src, 8192 - 1536, -1536, 768, 4), new File(dir, "x8192_z0.png"));
        BorderScan.png(BorderScan.sample(src, -1536, 8192 - 1536, 768, 4), new File(dir, "x0_z8192.png"));
        BorderScan.png(BorderScan.sample(src, 100, 8192 - 384, 768, 1), new File(dir, "x0_z8192_1to1.png"));
        System.out.println("wrote 4 pictures to " + dir);
    }
}
