package com.earthterrain.hazard;

import com.earthterrain.EarthTerrain;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Server to client: how hard it hails at the player, 0 (not) to 1. Sent once a second while it does, and once when it ends. */
public record HailSync(float power) implements CustomPacketPayload {
    public static final Type<HailSync> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(EarthTerrain.MODID, "hail"));
    public static final StreamCodec<FriendlyByteBuf, HailSync> CODEC = CustomPacketPayload.codec((s, b) -> b.writeFloat(s.power), b -> new HailSync(b.readFloat()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
