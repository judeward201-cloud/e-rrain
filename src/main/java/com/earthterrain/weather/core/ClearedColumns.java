package com.earthterrain.weather.core;

import java.util.Map;
import java.util.TreeMap;
import java.util.function.IntToDoubleFunction;
import java.util.stream.IntStream;

/**
 * The columns of one chunk where snow was taken away other than by melting (G2.2.2.11). Each remembers the snowpack of that
 * moment and the layers left standing, so only snow that falls later lies there again ({@link GroundSnow#depthAgain}).
 * One number per column, saved with the chunk; gone once that old snowpack has melted. Plain Java, no Minecraft.
 */
public final class ClearedColumns {
    /** Millimetres of snowpack that fit in the saved number; also "not known yet", which the first {@link #settle} replaces. */
    private static final int MOST_MM = (1 << 20) - 1;

    /** Column (z * 16 + x) to layers left | snowpack in mm << 4. */
    private final Map<Integer, Integer> marks = new TreeMap<>();

    public ClearedColumns() {}

    public ClearedColumns(IntStream packed) {
        packed.forEach(p -> marks.put(p & 255, p >>> 8));
    }

    public IntStream packed() {
        return marks.entrySet().stream().mapToInt(e -> e.getKey() | e.getValue() << 8);
    }

    /** Snow was taken from a column, {@code left} layers stay. {@code packCm} is the snowpack now, NaN when no weather runs there. */
    public void clear(int column, int left, double packCm) {
        marks.put(column, Math.min(left, 15) | mm(packCm) << 4);
    }

    /**
     * Follows the snowpack down as it melts, so that snow falling after a thaw counts as new, and forgets the columns whose
     * old snowpack is gone. True if anything changed.
     */
    public boolean settle(IntToDoubleFunction packCm) {
        boolean[] changed = {false};
        marks.entrySet().removeIf(e -> {
            int now = mm(packCm.applyAsDouble(e.getKey())), mark = e.getValue();
            if (now >= mark >>> 4) return false;
            changed[0] = true;
            e.setValue(mark & 15 | now << 4);
            return now == 0;
        });
        return changed[0];
    }

    public boolean isEmpty() {
        return marks.isEmpty();
    }

    public boolean has(int column) {
        return marks.containsKey(column);
    }

    /** Snowpack (cm) that lay when the column was cleared, less what melted since. */
    public double oldCm(int column) {
        return (marks.get(column) >>> 4) / 10.0;
    }

    /** Layers that were left standing. */
    public int left(int column) {
        return marks.get(column) & 15;
    }

    private static int mm(double cm) {
        return Double.isNaN(cm) ? MOST_MM : (int) Math.max(0, Math.min(MOST_MM, cm * 10));
    }
}
