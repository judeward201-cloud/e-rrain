package com.earthterrain.weather;

import com.earthterrain.EarthTerrain;
import com.earthterrain.weather.core.CloudField;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Server → client: the simulated cloud around the player (about 12 KB, every few seconds). */
public record CloudSync(CloudField field) implements CustomPacketPayload {
    public static final Type<CloudSync> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(EarthTerrain.MODID, "clouds"));
    public static final StreamCodec<FriendlyByteBuf, CloudSync> CODEC = CustomPacketPayload.codec(CloudSync::write, CloudSync::read);

    private void write(FriendlyByteBuf b) {
        b.writeInt(field.originX); b.writeInt(field.originZ); b.writeFloat(field.windU); b.writeFloat(field.windV);
        b.writeBytes(field.cover); b.writeBytes(field.rain); b.writeBytes(field.instab); b.writeBytes(field.base);
        b.writeBytes(field.snow); b.writeBytes(field.fog); b.writeBytes(field.floor);
    }

    private static CloudSync read(FriendlyByteBuf b) {
        return new CloudSync(new CloudField(b.readInt(), b.readInt(), b.readFloat(), b.readFloat(), nodes(b), nodes(b), nodes(b), nodes(b), nodes(b), nodes(b), nodes(b)));
    }

    private static byte[] nodes(FriendlyByteBuf b) {
        byte[] a = new byte[CloudField.SIZE * CloudField.SIZE];
        b.readBytes(a);
        return a;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
