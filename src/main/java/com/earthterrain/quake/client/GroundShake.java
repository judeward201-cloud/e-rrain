package com.earthterrain.quake.client;

import com.earthterrain.EarthTerrain;
import com.earthterrain.weather.client.CloudConfig;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ViewportEvent;

/** Shakes the view when the ground moves, whatever moves it: volcanoes, earthquakes. One setting and one upper limit for all of it together. */
@EventBusSubscriber(modid = EarthTerrain.MODID, value = Dist.CLIENT)
public final class GroundShake {
    /** Something that moves the ground: how many degrees the view shakes at a place and game tick; 0 when it is quiet. */
    @FunctionalInterface
    public interface Source {
        double degrees(double x, double z, double tick);
    }

    /** Most degrees, before the player's setting. */
    private static final double MOST = 0.8;
    private static final List<Source> sources = new ArrayList<>();

    private GroundShake() {}

    public static synchronized void add(Source s) {
        sources.add(s);
    }

    @SubscribeEvent
    public static void shake(ViewportEvent.ComputeCameraAngles e) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        // Who flies does not touch the ground.
        if (p == null || mc.level == null || p.isSpectator() || p.getAbilities().flying || p.isFallFlying()) return;
        double tick = mc.level.getGameTime() + e.getPartialTick(), sum = 0;
        for (Source s : sources) sum += s.degrees(p.getX(), p.getZ(), tick);
        if (sum <= 0) return;
        double by = Math.min(sum, MOST) * CloudConfig.volcanoShake() * mc.options.screenEffectScale().get();
        if (by <= 0) return;
        e.setYaw((float) (e.getYaw() + by * (Math.sin(tick * 1.9) + 0.6 * Math.sin(tick * 3.1 + 1))));
        e.setPitch((float) (e.getPitch() + by * (Math.sin(tick * 2.3 + 2) + 0.6 * Math.sin(tick * 3.7))));
        e.setRoll((float) (e.getRoll() + by * Math.sin(tick * 1.5 + 4)));
    }
}
