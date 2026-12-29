package com.earthterrain.hazard;

import com.earthterrain.EarthTerrain;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Server to client, once a second while there is one or one is coming, and once when it is over: how strong the blizzard is at the player, how much
 * shows already of one that is coming (both 0 to 1), and the wind in blocks a second.
 */
public record BlizzardSync(float power, float coming, float windX, float windZ) implements CustomPacketPayload {
    public static final Type<BlizzardSync> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(EarthTerrain.MODID, "blizzard"));
    public static final StreamCodec<FriendlyByteBuf, BlizzardSync> CODEC = CustomPacketPayload.codec((s, b) -> {
        b.writeFloat(s.power); b.writeFloat(s.coming); b.writeFloat(s.windX); b.writeFloat(s.windZ);
    }, b -> new BlizzardSync(b.readFloat(), b.readFloat(), b.readFloat(), b.readFloat()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
