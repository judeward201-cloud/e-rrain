package com.earthterrain.volcano.core;

import java.util.function.IntConsumer;
import java.util.function.IntFunction;

/** What becomes of ice a pyroclastic flow goes over (G4.1.1.13): still water up to the water's level, gone above it. Plain Java. */
public final class Melt {
    private Melt() {}

    /**
     * The Y of the highest block of a column's ice that melts to water.
     *
     * @param natural    Y of the highest water block the land was made with there, or anything lower than the ice without water
     * @param top        Y of the highest ice block of the run of ice
     * @param bottom     Y of its lowest
     * @param waterBelow whether water lies right under the run: a thin skin on a pond nobody made with the land is that pond's water
     */
    public static int level(int natural, int top, int bottom, boolean waterBelow) {
        return waterBelow && top - bottom < 2 ? Math.max(natural, top) : natural;
    }

    /** What a block is to {@link #sunk}. */
    public enum Cell { WATER, ICE, OTHER }

    /** Blocks under the water's top that are searched: no iceberg reaches further. */
    public static final int SUNK = 96;

    /**
     * The ice lying under water in a column (the foot of an iceberg beside its peak): from {@code from} down, through water and ice only.
     * All of it becomes water.
     */
    public static void sunk(IntFunction<Cell> column, int from, int floor, IntConsumer melt) {
        for (int y = from; y >= Math.max(floor, from - SUNK); y--) {
            Cell c = column.apply(y);
            if (c == Cell.OTHER) return;
            if (c == Cell.ICE) melt.accept(y);
        }
    }

    /** Whether the ice at {@code y} becomes water; else it is gone. */
    public static boolean water(int y, int level) {
        return y <= level;
    }
}
