package com.earthterrain.weather;

import com.earthterrain.EarthTerrain;
import com.earthterrain.weather.core.Foliage;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Server to client: leaf and grass season state of the weather cells around the player (G2.2.2.2). */
public record FoliageSync(Foliage.Patch patch) implements CustomPacketPayload {
    public static final Type<FoliageSync> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(EarthTerrain.MODID, "foliage"));
    public static final StreamCodec<FriendlyByteBuf, FoliageSync> CODEC = CustomPacketPayload.codec(FoliageSync::write, FoliageSync::read);

    private void write(FriendlyByteBuf b) {
        Foliage.Patch p = patch;
        b.writeVarInt(p.ci0()).writeVarInt(p.cj0()).writeVarInt(p.cs()).writeVarInt(p.w());
        for (float v : p.leaf()) b.writeByte(Math.round(v * 255));
        for (float v : p.dry()) b.writeByte(Math.round(v * 255));
    }

    private static FoliageSync read(FriendlyByteBuf b) {
        int ci0 = b.readVarInt(), cj0 = b.readVarInt(), cs = b.readVarInt(), w = Math.min(b.readVarInt(), 64);
        float[] l = new float[w * w], d = new float[w * w];
        for (int i = 0; i < l.length; i++) l[i] = b.readUnsignedByte() / 255f;
        for (int i = 0; i < d.length; i++) d[i] = b.readUnsignedByte() / 255f;
        return new FoliageSync(new Foliage.Patch(ci0, cj0, Math.max(1, cs), w, l, d));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
