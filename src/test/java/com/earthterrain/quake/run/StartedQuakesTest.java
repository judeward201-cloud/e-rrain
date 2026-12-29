package com.earthterrain.quake.run;

import static org.junit.jupiter.api.Assertions.*;

import com.earthterrain.quake.core.Quake;
import com.earthterrain.quake.core.Quakes;
import io.netty.buffer.Unpooled;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

class StartedQuakesTest {
    @Test
    void comeBackAsSavedAndGoOn() {
        List<Quake> made = Quakes.made(7, 3.25, -500, 900, 6.8);
        StartedQuakes s = new StartedQuakes();
        s.add(made, 3.25);
        StartedQuakes t = StartedQuakes.load(s.save(new CompoundTag(), null), null);
        assertEquals(made, t.between(0, 100));
        assertTrue(t.any(3.25));
        assertFalse(t.any(12));
        assertEquals(made.stream().filter(q -> q.day() > 4).count(), t.stop(4));
        assertFalse(t.any(4));
        t.add(List.of(), 60);
        assertTrue(t.between(0, 100).isEmpty(), "old ones are dropped");
    }

    @Test
    void arrivesAsSent() {
        FriendlyByteBuf b = new FriendlyByteBuf(Unpooled.buffer());
        QuakeSync sent = new QuakeSync(Quakes.made(7, 3.25, -500, 900, 6.8).get(1), 1.25f, 123_456_789L);
        QuakeSync.CODEC.encode(b, sent);
        assertEquals(sent, QuakeSync.CODEC.decode(b));
        assertEquals(0, b.readableBytes());
    }
}
