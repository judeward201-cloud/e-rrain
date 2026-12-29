package com.earthterrain.volcano.run;

import static org.junit.jupiter.api.Assertions.*;

import com.earthterrain.volcano.core.EruptionClock.Eruption;
import com.earthterrain.volcano.core.Ground;
import com.earthterrain.volcano.core.LavaFlow;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

class SavedLavasTest {
    @Test
    void comeBackAsSaved() {
        SavedLavas s = new SavedLavas();
        s.next = 9;
        for (long k = 0; k < 600; k++) s.saw(k);
        Eruption e = new Eruption(3, 1, 2, 3.5, 4, 6, 20_000, -77);
        SavedLavas.Lava looking = new SavedLavas.Lava(7, -3, -12707, 17942, false, e), runs = new SavedLavas.Lava(8, 4, 1, 2, true, e);
        runs.vent = new int[]{0, 0};
        runs.clock = 900;
        runs.ran = 880;
        runs.flow = new LavaFlow(new Ground() {
            public Kind kind(int x, int z) { return Kind.OPEN; }
            public int height(int x, int z) { return 100 - x / 5; }
        }, 0, 0, e.lava(), true, e.seed());
        runs.flow.step(3000, 20_000, 880, (x, y, z) -> {});
        s.all.addAll(List.of(looking, runs));
        SavedLavas t = SavedLavas.load(s.save(new CompoundTag(), null), null);
        assertEquals(9, t.next);
        assertEquals(s.seen, t.seen);
        assertTrue(t.seen.size() <= 512 && t.seen.contains(599L));
        assertNull(t.all.get(0).vent);
        assertNull(t.all.get(0).state);
        SavedLavas.Lava r = t.all.get(1);
        assertEquals(e, r.eruption);
        assertTrue(r.runny && r.id == 8 && r.key == 4 && r.x == 1 && r.z == 2 && r.clock == 900 && r.ran == 880);
        assertArrayEquals(new int[]{0, 0}, r.vent);
        assertArrayEquals(SavedLavas.bytes(runs.flow), r.state);
        // Saved again before anybody made the flow anew: nothing lost.
        assertArrayEquals(r.state, SavedLavas.load(t.save(new CompoundTag(), null), null).all.get(1).state);
    }
}
