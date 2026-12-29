package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.earthterrain.gen.core.BiomeId;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import org.junit.jupiter.api.Test;

/**
 * Chunk fill keeps columns and copies them (G5.2.10): a field that {@link ColumnSampler.Column#set} forgets is lost on the second look.
 * In terrain batch 50 that was the chalk of the chalk cliffs.
 */
class ColumnCopyTest {
    @Test
    void everyFieldIsCopied() throws IllegalAccessException {
        ColumnSampler.Column a = new ColumnSampler.Column(), b = new ColumnSampler.Column();
        int n = 0;
        for (Field f : ColumnSampler.Column.class.getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers()) || f.isSynthetic()) continue;
            f.setAccessible(true);
            n++;
            if (f.getType() == boolean.class) f.setBoolean(a, true);
            else if (f.getType() == int.class) f.setInt(a, 1000 + n);
            else if (f.getType() == byte.class) f.setByte(a, (byte) 2);
            else if (f.getType() == double.class) f.setDouble(a, 1000 + n);
            else if (f.getType() == BiomeId.class) f.set(a, BiomeId.values()[n % (BiomeId.values().length - 1) + 1]);
            else throw new AssertionError("teach this test about " + f);
        }
        b.set(a);
        for (Field f : ColumnSampler.Column.class.getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers()) || f.isSynthetic()) continue;
            assertEquals(f.get(a), f.get(b), f.getName() + " is not copied");
        }
    }
}
