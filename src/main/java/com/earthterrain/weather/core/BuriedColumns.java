package com.earthterrain.weather.core;

import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import java.util.function.IntPredicate;
import java.util.stream.IntStream;

/**
 * Which plant lies under the snow of each column of a chunk (G2.2.2.8): the kind and its height, one saved number per
 * plant. Also the snow on bare ground that a roof was built over ({@link #BARE}, G2.2.2.13): what is kept here goes on
 * melting under the roof. Plain Java; {@code weather.BuriedPlants} knows the blocks.
 */
public final class BuriedColumns {
    /** Snow this deep (layers) also buries plants two blocks tall; in thinner snow they stand out of it (G2.2.2.9). */
    public static final int TALL_FROM = 2;

    /** Not a plant: weather snow on bare ground that lay in the open until a roof was built over it (G2.2.2.13). */
    public static final int BARE = 255;

    /** "No such height". */
    public static final int NONE = Integer.MIN_VALUE;

    /** Column (z * 16 + x) to kind | (y + 2048) << 8. */
    private final Int2IntOpenHashMap plants = new Int2IntOpenHashMap();

    public BuriedColumns(IntStream packed) {
        packed.forEach(p -> plants.put(p & 255, p >>> 8));
    }

    public IntStream packed() {
        return plants.int2IntEntrySet().stream().mapToInt(e -> e.getIntKey() | e.getIntValue() << 8);
    }

    public void bury(int column, int y, int kind) {
        plants.put(column, kind | (y + 2048) << 8);
    }

    /** The kind buried in this column at height y, or -1. */
    public int kindAt(int column, int y) {
        int p = plants.getOrDefault(column, -1);
        return p < 0 || (p >>> 8) - 2048 != y ? -1 : p & 255;
    }

    public boolean has(int column) {
        return plants.containsKey(column);
    }

    /** The lowest height kept here, or {@code other} if that is lower. */
    public int lowest(int other) {
        for (int p : plants.values()) other = Math.min(other, (p >>> 8) - 2048);
        return other;
    }

    public int[] columns() {
        return plants.keySet().toIntArray();
    }

    /** Height of the plant buried in this column (there is one). */
    public int y(int column) {
        return (plants.get(column) >>> 8) - 2048;
    }

    public void forget(int column) {
        plants.remove(column);
    }

    public boolean isEmpty() {
        return plants.isEmpty();
    }

    /**
     * Whether the snow at height y lies where the weather lays and melts it anyway: on top of the column, or on the ground
     * under leaves only. Anywhere else something was built (or grew) over it.
     *
     * @param top    first free height over everything
     * @param bare   first free height when leaves don't count
     * @param ground height of the ground block
     */
    public static boolean open(int y, int top, int bare, int ground) {
        return y == top || y == bare && bare == ground + 1;
    }

    /**
     * Height of the snow that a roof put at {@code roofY} covers: the lowest one down to the first closed block, so under a
     * tree the snow on the ground, not that on the leaves. {@link #NONE} if there is none. Snow below another roof is not found.
     */
    public static int snowUnder(int roofY, int bottom, IntPredicate snow, IntPredicate closed) {
        int found = NONE;
        for (int y = roofY - 1; y >= bottom && !closed.test(y); y--) if (snow.test(y)) found = y;
        return found;
    }

    /** What becomes of a buried plant when its snow is gone. */
    public enum Return { STANDS, DROPS, GONE }

    /**
     * A plant stands again wherever it can. Only a tall one with no room for its upper half drops as an item, as vanilla would
     * have broken it; without ground to stand on it is gone.
     */
    public static Return comesBack(boolean tall, boolean groundHolds, boolean roomAbove) {
        if (!groundHolds) return Return.GONE;
        return tall && !roomAbove ? Return.DROPS : Return.STANDS;
    }

    /** Whether snow that is to be {@code layers} deep covers a plant of this height. */
    public static boolean covers(boolean tall, int layers) {
        return !tall || layers >= TALL_FROM;
    }
}
