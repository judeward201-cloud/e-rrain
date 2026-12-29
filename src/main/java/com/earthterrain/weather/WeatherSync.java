package com.earthterrain.weather;

import com.earthterrain.EarthTerrain;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Server → client: the weather at the player's position (spec "On the client"). */
public record WeatherSync(float cover, float precip, byte ptype, float windU, float windV, float tempC, float fog,
                          float cloudBase, float instability) implements CustomPacketPayload {
    public static final Type<WeatherSync> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(EarthTerrain.MODID, "weather"));
    public static final StreamCodec<FriendlyByteBuf, WeatherSync> CODEC = CustomPacketPayload.codec(WeatherSync::write, WeatherSync::read);

    private void write(FriendlyByteBuf b) {
        b.writeFloat(cover); b.writeFloat(precip); b.writeByte(ptype); b.writeFloat(windU); b.writeFloat(windV);
        b.writeFloat(tempC); b.writeFloat(fog); b.writeFloat(cloudBase); b.writeFloat(instability);
    }

    private static WeatherSync read(FriendlyByteBuf b) {
        return new WeatherSync(b.readFloat(), b.readFloat(), b.readByte(), b.readFloat(), b.readFloat(), b.readFloat(),
                b.readFloat(), b.readFloat(), b.readFloat());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
