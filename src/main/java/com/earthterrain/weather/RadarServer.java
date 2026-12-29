package com.earthterrain.weather;

import com.earthterrain.weather.block.InstrumentBlock;
import com.earthterrain.weather.core.Instruments;
import com.earthterrain.weather.core.Instruments.Kind;
import com.earthterrain.weather.core.Radar;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.network.PacketDistributor;

/** Server side of the weather-station radar: builds the picture from the live weather and sends it. */
public final class RadarServer {
    private RadarServer() {}

    /** Players may read a station from this far (blocks). */
    static final double REACH = 8;

    /**
     * Sends the radar of the station at {@code pos} to {@code player}. Returns false when the weather is mid-update (the
     * server thread never waits for it; the screen asks again shortly) or not running.
     */
    public static boolean send(ServerPlayer player, BlockPos pos, int range, boolean open) {
        BlockState st = player.serverLevel().getBlockState(pos);
        if (!(st.getBlock() instanceof InstrumentBlock ib) || ib.kind() != Kind.WEATHER_STATION) return false;
        if (player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) > REACH * REACH) return false;
        WeatherManager m = WeatherManager.get();
        if (m == null || m.stepping()) return false;
        int r = Radar.RANGES[Math.floorMod(range, Radar.RANGES.length)];
        Radar radar = m.radar(pos.getX() + 0.5, pos.getZ() + 0.5, r);
        if (radar == null) return false;
        Instruments.Reading reading = m.reading(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
        List<String> lines = new ArrayList<>();
        if (reading != null) {
            for (Kind k : new Kind[] {Kind.THERMOMETER, Kind.BAROMETER, Kind.ANEMOMETER, Kind.RAIN_GAUGE}) {
                lines.add(Instruments.describe(k, reading));
            }
            // The barometer line already carries the outlook; a severe-weather warning gets its own (red) line.
            String outlook = Instruments.outlook(reading);
            if (outlook.startsWith("WARNING")) lines.add(outlook);
        }
        PacketDistributor.sendToPlayer(player, new RadarPayloads.Data(open, pos, Math.floorMod(range, Radar.RANGES.length),
                radar, lines, m.forecast(player.serverLevel(), pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5), m.lastDay()));
        return true;
    }

    public static void handle(RadarPayloads.Request req, ServerPlayer player) {
        send(player, req.pos(), req.range(), false);
    }
}
