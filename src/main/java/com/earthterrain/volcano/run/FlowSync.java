package com.earthterrain.volcano.run;

import com.earthterrain.EarthTerrain;
import com.earthterrain.volcano.core.PyroFlow;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Server → client, once per flow: when it started (game time) and the ways its cloud is drawn along. Places are sent as blocks from the first. */
public record FlowSync(long id, long start, List<PyroFlow.Track> tracks) implements CustomPacketPayload {
    public static final Type<FlowSync> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(EarthTerrain.MODID, "volcano_flow"));
    public static final StreamCodec<FriendlyByteBuf, FlowSync> CODEC = CustomPacketPayload.codec(FlowSync::write, FlowSync::read);

    private void write(FriendlyByteBuf b) {
        b.writeLong(id);
        b.writeLong(start);
        b.writeVarInt(tracks.size());
        for (PyroFlow.Track t : tracks) {
            float[] at = t.at();
            b.writeFloat(t.start());
            b.writeVarInt(at.length / 3);
            for (int k = 0; k < at.length; k++) {
                if (k < 3) b.writeInt(Math.round(at[k])); else b.writeShort(Math.round(at[k]) - Math.round(at[k % 3]));
            }
        }
    }

    private static FlowSync read(FriendlyByteBuf b) {
        long id = b.readLong(), start = b.readLong();
        int n = b.readVarInt();
        List<PyroFlow.Track> tracks = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            float from = b.readFloat();
            float[] at = new float[Math.min(1000, b.readVarInt()) * 3];
            for (int k = 0; k < at.length; k++) at[k] = k < 3 ? b.readInt() : at[k % 3] + b.readShort();
            tracks.add(new PyroFlow.Track(from, at));
        }
        return new FlowSync(id, start, tracks);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
