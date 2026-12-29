package com.earthterrain.gen.structure;

/**
 * Ground under the level pieces of a structure (houses of a village, an outpost's tower): what vanilla's "beard" does
 * to its noise, for a ground that is a height per column. Under a piece the ground meets its floor; around it the change
 * fades out over {@link #REACH} blocks, so a house gets a small terrace and the slope itself stays. Plain Java.
 */
public final class StructurePads {
    /** Blocks past a piece over which its terrace runs out (vanilla's beard reaches 12, nothing of it shows past 8). */
    public static final int REACH = 8;
    /** Most the ground is moved, up or down. Starts that need more are not built ({@link StructureRules#MOST_OFF}). */
    public static final int MOST = StructureRules.MOST_OFF + 2;

    private int n;
    private int[] box = new int[5 * 16];

    /** @param floor the highest ground block wanted under the piece */
    public void add(int minX, int minZ, int maxX, int maxZ, int floor) {
        if (box.length < 5 * (n + 1)) box = java.util.Arrays.copyOf(box, box.length * 2);
        int i = 5 * n++;
        box[i] = minX;
        box[i + 1] = minZ;
        box[i + 2] = maxX;
        box[i + 3] = maxZ;
        box[i + 4] = floor;
    }

    public boolean isEmpty() {
        return n == 0;
    }

    /** Ground of a column whose own is {@code ground}. Pieces near each other share the column by their weights. */
    public int ground(int x, int z, int ground) {
        double most = 0, sum = 0, all = 0;
        for (int i = 0; i < 5 * n; i += 5) {
            double w = weight(Math.max(0, Math.max(box[i] - x, x - box[i + 2])), Math.max(0, Math.max(box[i + 1] - z, z - box[i + 3])));
            if (w <= 0) continue;
            double s = w * w * w; // the nearest piece decides, its neighbour only blends in
            most = Math.max(most, w);
            sum += s * Math.max(-MOST, Math.min(MOST, box[i + 4] - ground));
            all += s;
        }
        return all == 0 ? ground : ground + (int) Math.round(most * sum / all);
    }

    private static double weight(int dx, int dz) {
        double t = 1 - Math.sqrt(dx * dx + dz * dz) / (REACH + 1);
        return t <= 0 ? 0 : t * t * (3 - 2 * t);
    }
}
