package com.earthterrain.volcano.run;

import com.earthterrain.EarthTerrain;
import java.util.List;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Server → client: the volcanoes near the player that show anything. An empty list once they have gone quiet; else nothing is sent. */
public record VolcanoSync(List<One> volcanoes) implements CustomPacketPayload {
    /** Middle of the crater's floor, its radius, {@link com.earthterrain.volcano.core.Signs}, and the wind over it (weather units).
     *  {@code high}: blocks its lava fountain reaches, 0 for none; {@code out}: how strong lava spouts where it flows out, at outX, outY, outZ.
     *  {@code veil}: radius of the ash cloud that hides a mountain losing its top, 0 for none; {@code restless}: how near the magma is, for lake and steam blasts. */
    public record One(long key, int x, int y, int z, float width, float smoke, float dark, float rumble, float windU, float windV,
                      boolean shield, float high, float out, int outX, int outY, int outZ, float veil, float restless) {
        /** The same, gone quiet. */
        public One quiet() {
            return new One(key, x, y, z, width, 0, dark, 0, windU, windV, shield, 0, 0, outX, outY, outZ, 0, 0);
        }

        private void write(FriendlyByteBuf b) {
            b.writeLong(key); b.writeInt(x); b.writeInt(y); b.writeInt(z); b.writeFloat(width);
            b.writeFloat(smoke); b.writeFloat(dark); b.writeFloat(rumble); b.writeFloat(windU); b.writeFloat(windV);
            b.writeBoolean(shield); b.writeFloat(high); b.writeFloat(out); b.writeInt(outX); b.writeInt(outY); b.writeInt(outZ); b.writeFloat(veil); b.writeFloat(restless);
        }

        private static One read(FriendlyByteBuf b) {
            return new One(b.readLong(), b.readInt(), b.readInt(), b.readInt(), b.readFloat(), b.readFloat(), b.readFloat(), b.readFloat(), b.readFloat(), b.readFloat(),
                    b.readBoolean(), b.readFloat(), b.readFloat(), b.readInt(), b.readInt(), b.readInt(), b.readFloat(), b.readFloat());
        }
    }

    public static final Type<VolcanoSync> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(EarthTerrain.MODID, "volcanoes"));
    public static final StreamCodec<FriendlyByteBuf, VolcanoSync> CODEC = CustomPacketPayload.codec(
            (s, b) -> b.writeCollection(s.volcanoes, (o, v) -> v.write((FriendlyByteBuf) o)), b -> new VolcanoSync(b.readList(i -> One.read((FriendlyByteBuf) i))));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
