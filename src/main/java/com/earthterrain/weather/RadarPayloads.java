package com.earthterrain.weather;

import com.earthterrain.EarthTerrain;
import com.earthterrain.weather.core.Radar;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Network messages of the weather-station radar screen. */
public final class RadarPayloads {
    private RadarPayloads() {}

    /** Client → server: send me the radar picture of the station at {@code pos} with zoom step {@code range}. */
    public record Request(BlockPos pos, int range) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(EarthTerrain.MODID, "radar_request"));
        public static final StreamCodec<FriendlyByteBuf, Request> CODEC = CustomPacketPayload.codec(
                (r, b) -> { b.writeBlockPos(r.pos); b.writeVarInt(r.range); }, b -> new Request(b.readBlockPos(), b.readVarInt()));

        @Override
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /**
     * Server → client: a radar picture and the station's readings. {@code open} asks the client to open the screen
     * (sent when the station is used); later pictures only refresh it. {@code forecast}: {@link com.earthterrain.weather.core.Forecast#lines},
     * one line that says why there is none, or empty while it is being made.
     */
    public record Data(boolean open, BlockPos pos, int range, Radar radar, List<String> lines, List<String> forecast, double day)
            implements CustomPacketPayload {
        public static final Type<Data> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(EarthTerrain.MODID, "radar"));
        public static final StreamCodec<FriendlyByteBuf, Data> CODEC = CustomPacketPayload.codec(Data::write, Data::read);

        private void write(FriendlyByteBuf b) {
            b.writeBoolean(open); b.writeBlockPos(pos); b.writeVarInt(range); b.writeDouble(day);
            writeText(b, lines);
            writeText(b, forecast);
            b.writeVarInt(radar.centreX); b.writeVarInt(radar.centreZ); b.writeVarInt(radar.radius);
            b.writeByteArray(radar.precip); b.writeByteArray(radar.ptype); b.writeByteArray(radar.cover);
            byte[] w = new byte[radar.water.length];
            for (int i = 0; i < w.length; i++) w[i] = (byte) (radar.water[i] ? 1 : 0);
            b.writeByteArray(w);
            b.writeVarInt(radar.lows.size());
            for (Radar.Front f : radar.lows) {
                b.writeFloat(f.x()); b.writeFloat(f.z()); b.writeFloat(f.depth()); b.writeBoolean(f.tropical());
                writeLine(b, f.cold()); writeLine(b, f.warm());
            }
        }

        private static Data read(FriendlyByteBuf b) {
            boolean open = b.readBoolean();
            BlockPos pos = b.readBlockPos();
            int range = b.readVarInt();
            double day = b.readDouble();
            List<String> lines = readText(b), forecast = readText(b);
            int cx = b.readVarInt(), cz = b.readVarInt(), radius = b.readVarInt();
            int max = Radar.SIZE * Radar.SIZE;
            byte[] pr = b.readByteArray(max), ty = b.readByteArray(max), cv = b.readByteArray(max), w = b.readByteArray(max);
            boolean[] water = new boolean[w.length];
            for (int i = 0; i < w.length; i++) water[i] = w[i] != 0;
            int n = Math.min(64, b.readVarInt());
            List<Radar.Front> lows = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                lows.add(new Radar.Front(b.readFloat(), b.readFloat(), b.readFloat(), b.readBoolean(), readLine(b), readLine(b)));
            }
            return new Data(open, pos, range, new Radar(cx, cz, radius, pr, ty, cv, water, lows), lines, forecast, day);
        }

        private static void writeText(FriendlyByteBuf b, List<String> lines) {
            b.writeVarInt(lines.size());
            for (String s : lines) b.writeUtf(s, 200);
        }

        private static List<String> readText(FriendlyByteBuf b) {
            int n = Math.min(32, b.readVarInt());
            List<String> lines = new ArrayList<>();
            for (int i = 0; i < n; i++) lines.add(b.readUtf(200));
            return lines;
        }

        private static void writeLine(FriendlyByteBuf b, float[] l) {
            b.writeBoolean(l != null);
            if (l != null) for (float v : l) b.writeFloat(v);
        }

        private static float[] readLine(FriendlyByteBuf b) {
            if (!b.readBoolean()) return null;
            return new float[] {b.readFloat(), b.readFloat(), b.readFloat(), b.readFloat()};
        }

        @Override
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }
}
