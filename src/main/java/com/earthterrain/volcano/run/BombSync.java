package com.earthterrain.volcano.run;

import com.earthterrain.EarthTerrain;
import com.earthterrain.volcano.core.Bomb;
import java.util.List;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Server → client: volcanic bombs just thrown, and those that came down, with the place and the game time. */
public record BombSync(List<Bomb> thrown, List<Hit> hits) implements CustomPacketPayload {
    /** {@code strikes}: whether it hit ground and not water. */
    public record Hit(int id, long time, double x, double y, double z, boolean strikes) {}

    public static final Type<BombSync> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(EarthTerrain.MODID, "volcano_bombs"));
    public static final StreamCodec<FriendlyByteBuf, BombSync> CODEC = CustomPacketPayload.codec(BombSync::write, BombSync::read);

    private void write(FriendlyByteBuf buf) {
        buf.writeCollection(thrown, (o, b) -> {
            o.writeVarInt(b.id()); o.writeLong(b.start()); o.writeDouble(b.x()); o.writeDouble(b.y()); o.writeDouble(b.z());
            o.writeFloat(b.vx()); o.writeFloat(b.vy()); o.writeFloat(b.vz()); o.writeFloat(b.size());
        });
        buf.writeCollection(hits, (o, h) -> {
            o.writeVarInt(h.id); o.writeLong(h.time); o.writeDouble(h.x); o.writeDouble(h.y); o.writeDouble(h.z); o.writeBoolean(h.strikes);
        });
    }

    private static BombSync read(FriendlyByteBuf buf) {
        return new BombSync(buf.readList(i -> new Bomb(i.readVarInt(), i.readLong(), i.readDouble(), i.readDouble(), i.readDouble(), i.readFloat(), i.readFloat(), i.readFloat(), i.readFloat())),
                buf.readList(i -> new Hit(i.readVarInt(), i.readLong(), i.readDouble(), i.readDouble(), i.readDouble(), i.readBoolean())));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
