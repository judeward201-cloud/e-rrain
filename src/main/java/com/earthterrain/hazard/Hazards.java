package com.earthterrain.hazard;

import com.earthterrain.hazard.core.Alarms;
import com.earthterrain.hazard.core.BlizzardRules;
import com.earthterrain.hazard.core.Hazard;
import com.earthterrain.hazard.core.StormPower;
import com.earthterrain.weather.GameWeather;
import com.earthterrain.weather.core.SurfaceWeather;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** The hazards of the running game (G2.5.1): keeps them going in our overworld and warns players. Server thread. */
public final class Hazards {
    private Hazards() {}

    /** Ticks between two looks for storms near the players, and how far away (blocks) a storm is warned of. */
    private static final int LOOK = 40, NEAR = 500;
    /** Deeper below the ground than this a player is not warned of the weather. */
    private static final int DEEP = 16;

    private static final Alarms<UUID> ALARMS = new Alarms<>();
    static final Hail HAIL = new Hail();
    static final Blizzard BLIZZARD = new Blizzard();

    public static void register(IEventBus game) {
        game.addListener((ServerTickEvent.Post e) -> {
            ServerLevel level = e.getServer().overworld();
            if (!GameWeather.ours(level) || !level.tickRateManager().runsNormally()) return;
            BlizzardRules.rate = HazardConfig.blizzards();
            HAIL.tick(level);
            BLIZZARD.tick(level);
            if (HazardConfig.warnings() && e.getServer().getTickCount() % LOOK == 0) for (ServerPlayer p : level.players()) warnOfStorms(level, p);
        });
        game.addListener((ServerStoppedEvent e) -> {
            HAIL.clear();
            BLIZZARD.clear();
            BlizzardWatch.clear();
            Lightning.clear();
            ALARMS.clear();
        });
    }

    /**
     * The one way hazards warn a player: call it again and again while the danger lasts, the player is told once per event. A hazard that is switched off
     * never warns.
     */
    public static void warn(ServerPlayer p, Hazard what) {
        if (!HazardConfig.warnings() || !HazardConfig.on(what)) return;
        if (ALARMS.danger(p.getUUID(), what, p.level().getGameTime()))
            p.sendSystemMessage(Component.translatable(what.warningKey()).withStyle(ChatFormatting.YELLOW));
    }

    private static void warnOfStorms(ServerLevel level, ServerPlayer p) {
        int x = p.getBlockX(), z = p.getBlockZ();
        if (p.getBlockY() < level.getHeight(Heightmap.Types.OCEAN_FLOOR, x, z) - DEEP) return;
        boolean thunder = false, hail = false;
        for (int k = 0; k <= 8; k++) { // here, and eight directions
            double a = k * Math.PI / 4;
            int d = k == 0 ? 0 : NEAR;
            SurfaceWeather.Storm s = GameWeather.stormAt(level, x + (int) (d * Math.cos(a)), z + (int) (d * Math.sin(a)));
            if (s == null) continue;
            hail |= s.hail() && StormPower.hail(s.instability(), s.precip()) > 0;
            thunder |= SurfaceWeather.thunders(s.instability(), s.precip());
        }
        if (thunder) warn(p, Hazard.LIGHTNING);
        if (hail) warn(p, Hazard.HAIL);
    }
}
