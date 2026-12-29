package com.earthterrain.compat.iris;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import org.junit.jupiter.api.Test;

class PackMaterialsTest {
    @Test
    void ourBlocksFollowThePack() {
        Object2IntOpenHashMap<String> ids = new Object2IntOpenHashMap<>();
        ids.defaultReturnValue(-1);
        ids.put("water", 32000);
        PackMaterials.same(ids, "flood", "water");
        assertEquals(32000, ids.getInt("flood"));
        PackMaterials.same(ids, "ash", "carpet");
        assertFalse(ids.containsKey("ash"), "a pack without the block leaves ours plain");
        ids.put("named", 7);
        PackMaterials.same(ids, "named", "water");
        assertEquals(7, ids.getInt("named"), "a pack that names our block decides");
    }
}
