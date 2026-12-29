package com.earthterrain.volcano.run;

import com.earthterrain.EarthTerrain;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Server → client, every two seconds while there is any: where steam comes up near the player (x, y, z, strength in hundredths). Empty when it is over. */
public record SteamSync(List<int[]> places) implements CustomPacketPayload {
    public static final Type<SteamSync> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(EarthTerrain.MODID, "volcano_steam"));
    public static final StreamCodec<FriendlyByteBuf, SteamSync> CODEC = CustomPacketPayload.codec(SteamSync::write, SteamSync::read);

    private void write(FriendlyByteBuf b) {
        b.writeVarInt(places.size());
        for (int[] p : places) {
            b.writeInt(p[0]);
            b.writeShort(p[1]);
            b.writeInt(p[2]);
            b.writeByte(p[3]);
        }
    }

    private static SteamSync read(FriendlyByteBuf b) {
        List<int[]> l = new ArrayList<>();
        for (int n = Math.min(1000, b.readVarInt()); n > 0; n--) l.add(new int[]{b.readInt(), b.readShort(), b.readInt(), b.readByte()});
        return new SteamSync(l);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
