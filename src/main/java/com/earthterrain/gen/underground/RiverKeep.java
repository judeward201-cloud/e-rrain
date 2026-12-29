package com.earthterrain.gen.underground;

/**
 * Keeps an underground river whole while features and structures are built round it (G1.6.5.1): says for each block they want to set whether
 * the river allows it. Its bed and banks stay solid, its water stays water, and no lava or spring opens into its cave. Covers a chunk and
 * the ones beside it, as far as features reach. Not thread-safe.
 */
public final class RiverKeep {
    /** What someone wants to set: a full block, still water (also in a plant), ice, any other fluid, or anything else, air included. */
    public static final int FULL = 0, STILL = 1, ICE = 2, FLUID = 3, OTHER = 4;
    /** Rock or another cave close to the river: only fluids are kept out. */
    private static final byte BESIDE = -1;
    private static final byte[] NONE = new byte[0];

    private final CaveRiver river;
    private final CaveRiver.Reader reader;
    private final int x0, z0;
    private final byte[][] cols = new byte[48 * 48][];

    RiverKeep(CaveRiver river, int chunkX0, int chunkZ0) {
        this.river = river;
        reader = river.reader();
        x0 = chunkX0 - 16;
        z0 = chunkZ0 - 16;
    }

    public boolean allows(int x, int y, int z, int kind) {
        if (y < river.lo || y > river.hi || x < x0 || z < z0 || x >= x0 + 48 || z >= z0 + 48) return true;
        int i = (z - z0) * 48 + x - x0;
        byte[] c = cols[i];
        if (c == null) cols[i] = c = read(x, z);
        return c == NONE || allows(c[y - river.lo], kind);
    }

    private byte[] read(int x, int z) {
        if (!reader.column(x, z)) return NONE;
        byte[] c = reader.out.clone();
        for (int k = 0, n = Math.min(c.length - 1, reader.near - river.lo); k <= n; k++) if (c[k] == CaveRiver.KEEP) c[k] = BESIDE;
        return c;
    }

    static boolean allows(byte river, int kind) {
        return switch (river) {
            case CaveRiver.KEEP -> true;
            case BESIDE, CaveRiver.AIR -> kind != STILL && kind != FLUID;
            case CaveRiver.WATER -> kind == STILL || kind == ICE;
            case CaveRiver.FLOW, CaveRiver.FALL -> false;
            default -> kind == FULL || kind == ICE;
        };
    }
}
