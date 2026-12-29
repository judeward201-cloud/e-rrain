package com.earthterrain.quake.run;

import com.earthterrain.EarthTerrain;
import com.earthterrain.quake.core.Quake;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Server → client: a quake that this player will notice starts at a game tick. {@code site}: what the ground under them adds. */
public record QuakeSync(Quake quake, float site, long start) implements CustomPacketPayload {
    public static final Type<QuakeSync> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(EarthTerrain.MODID, "quake"));
    public static final StreamCodec<FriendlyByteBuf, QuakeSync> CODEC = CustomPacketPayload.codec(QuakeSync::write, QuakeSync::read);

    private void write(FriendlyByteBuf b) {
        Quake q = quake;
        b.writeLong(q.id()); b.writeDouble(q.day()); b.writeDouble(q.x()); b.writeDouble(q.z()); b.writeDouble(q.depth()); b.writeDouble(q.top());
        b.writeDouble(q.magnitude()); b.writeEnum(q.cause()); b.writeDouble(q.alongX()); b.writeDouble(q.alongZ()); b.writeDouble(q.length()); b.writeLong(q.main());
        b.writeFloat(site); b.writeLong(start);
    }

    private static QuakeSync read(FriendlyByteBuf b) {
        Quake q = new Quake(b.readLong(), b.readDouble(), b.readDouble(), b.readDouble(), b.readDouble(), b.readDouble(), b.readDouble(),
                b.readEnum(Quake.Cause.class), b.readDouble(), b.readDouble(), b.readDouble(), b.readLong());
        return new QuakeSync(q, b.readFloat(), b.readLong());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
