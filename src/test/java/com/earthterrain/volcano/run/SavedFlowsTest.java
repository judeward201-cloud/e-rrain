package com.earthterrain.volcano.run;

import static org.junit.jupiter.api.Assertions.*;

import com.earthterrain.volcano.core.PyroFlow;
import io.netty.buffer.Unpooled;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

class SavedFlowsTest {
    @Test
    void comeBackAsSaved() {
        SavedFlows s = new SavedFlows();
        s.next = 9;
        s.all.add(new SavedFlows.Flow(7, -3L, -12707, 17942, Long.MIN_VALUE + 5, 123_456, 123_000));
        s.all.add(new SavedFlows.Flow(8, 4L, 1, 2, 3, SavedFlows.SOON, -50));
        SavedFlows t = SavedFlows.load(s.save(new CompoundTag(), null), null);
        assertEquals(s.all, t.all);
        assertEquals(9, t.next);
    }

    @Test
    void waysArriveAsSent() {
        FriendlyByteBuf b = new FriendlyByteBuf(Unpooled.buffer());
        FlowSync sent = new FlowSync(3, 1000, List.of(new PyroFlow.Track(1.5f, new float[]{-12707, 410, 17942, -12000, 60, 19500}), new PyroFlow.Track(2, new float[]{1, 2, 3})));
        FlowSync.CODEC.encode(b, sent);
        FlowSync got = FlowSync.CODEC.decode(b);
        assertEquals(0, b.readableBytes());
        assertEquals(2, got.tracks().size());
        assertEquals(1000, got.start());
        for (int k = 0; k < 2; k++) assertArrayEquals(sent.tracks().get(k).at(), got.tracks().get(k).at());
    }
}
