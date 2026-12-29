package com.earthterrain.weather.client;

import com.earthterrain.EarthTerrain;
import com.earthterrain.weather.WeatherSync;
import com.earthterrain.weather.core.AtmosphereGrid;
import com.earthterrain.weather.core.PrecipKind;
import com.earthterrain.weather.core.SurfaceWeather;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.material.FogType;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;

/**
 * Client side of the live weather: the local precipitation, sky darkening and fog follow the cell the player is in,
 * instead of vanilla's single global rain toggle. Values ease toward each update so changes are not abrupt.
 */
@EventBusSubscriber(modid = EarthTerrain.MODID, value = Dist.CLIENT)
public final class ClientWeather {
    private static volatile WeatherSync target;
    private static float rain, thunder, fog, darkness, storm;
    /** The level the synced state belongs to: a new level (dimension change, rejoin) drops it. */
    private static ClientLevel lastLevel;

    static {
        // Level.isRainingAt on the client (riptide, dripping leaves, other mods): the same answer as the rain that is drawn.
        com.earthterrain.weather.GameWeather.client = (level, pos) -> {
            WeatherSync s = target;
            Minecraft mc = Minecraft.getInstance();
            if (s == null || level != mc.level || level != lastLevel || mc.player == null) return null;
            return s.precip() > SurfaceWeather.FALLS && SimPrecipRenderer.kind(s, pos.getX(), pos.getY(), pos.getZ(), mc.player.getY()) == PrecipKind.RAIN;
        };
    }

    private ClientWeather() {}

    public static void receive(WeatherSync s) {
        target = s;
    }

    /** Last state from the server, or null when the server doesn't run E-rrain weather. */
    public static WeatherSync current() {
        return target;
    }

    /** True while the live weather runs and the local cell has no precipitation (cloud may still darken the sky). */
    static boolean cloudOnly() {
        return target != null && rain <= 0;
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post e) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level != lastLevel) { lastLevel = level; target = null; rain = thunder = fog = darkness = storm = 0; }
        if (level == null) return;
        WeatherSync s = target; // read after the level check, so a cleared state is not applied to the new level
        if (s == null) return;
        float rainTarget = s.precip() > SurfaceWeather.FALLS ? Math.min(1, 0.25f + s.precip() * 0.75f) : 0;
        float thunderTarget = SurfaceWeather.thunders(s.instability(), s.precip()) ? Math.min(1, (s.instability() - 8) / 6) : 0;
        // Fog that lies on the land is drawn with the clouds.
        float fogTarget = Math.max(CloudLayer.landFogOn() ? 0 : s.fog(), s.ptype() == AtmosphereGrid.SNOW
                ? Math.min(1, s.precip() * Math.min(1, (float) Math.hypot(s.windU(), s.windV()))) // blizzard
                : 0);
        fogTarget = Math.max(fogTarget, com.earthterrain.hazard.client.BlizzardClient.mist());
        rain = ease(rain, rainTarget, 0.01f);
        thunder = ease(thunder, thunderTarget, 0.01f);
        fog = ease(fog, fogTarget, 0.01f);
        darkness = ease(darkness, s.cover(), 0.01f);
        storm = ease(storm, SkyTint.storm(s.instability(), s.precip()), 0.005f);
        // Overrides the vanilla global levels every tick: rain particles, sound and sky darkening follow the local cell.
        level.setRainLevel(Math.max(rain, 0.19f * darkness * darkness)); // cloud alone darkens but stays under vanilla's 0.2 "raining" threshold
        level.setThunderLevel(thunder);
    }

    @SubscribeEvent
    public static void fog(ViewportEvent.RenderFog e) {
        if (target == null || e.getType() != FogType.NONE || fog < 0.02f) return;
        // Dense fog: visibility down to ~24 blocks.
        float far = e.getFarPlaneDistance();
        float want = far + (24 - far) * fog;
        want *= com.earthterrain.hazard.client.BlizzardClient.breath((float) e.getPartialTick());
        if (want < far) {
            e.setFarPlaneDistance(want);
            e.setNearPlaneDistance(Math.min(e.getNearPlaneDistance(), want * 0.1f));
            e.setCanceled(true);
        }
    }

    /** True while the live weather runs here (overworld only: other dimensions keep the game's sky). */
    static boolean live() {
        ClientLevel l = Minecraft.getInstance().level;
        return target != null && l != null && l.dimension() == net.minecraft.world.level.Level.OVERWORLD;
    }

    /** Eased local values: cloud cover, storm strength, mist (0..1). */
    static float cover() { return darkness; }
    static float storm() { return storm; }
    public static float mist() { return fog; }
    /** Share of the sky that is grey, 0..1. */
    public static float overcast() { return live() ? SkyTint.overcast(darkness, storm) : 0; }

    /** The overcast/storm grey right now, from the light the clouds are lit with. */
    static float[] grey(float partial) {
        return SkyTint.grey(VolumetricClouds.light(Minecraft.getInstance().level, partial).sky(), storm);
    }

    @SubscribeEvent
    public static void fogColour(ViewportEvent.ComputeFogColor e) {
        if (!live() || e.getCamera().getFluidInCamera() != FogType.NONE) return;
        // The horizon and the haze clouds fade into: grey under overcast, dark under a storm, pale in mist (G2.3.1.2).
        float[] look = SkyOverlay.toward(e.getCamera(), SkyTint.overcast(darkness, storm), storm);
        float o = look[0];
        float[] c = {e.getRed(), e.getGreen(), e.getBlue()};
        float[] g = SkyTint.grey(VolumetricClouds.light(Minecraft.getInstance().level, (float) e.getPartialTick()).sky(), look[1]);
        SkyTint.mix(c, g, o * 0.9f);
        if (fog > 0.02f) SkyTint.mix(c, new float[] {g[0] * 1.15f + 0.04f, g[1] * 1.15f + 0.04f, g[2] * 1.1f + 0.05f}, 0.75f * fog);
        e.setRed(c[0]); e.setGreen(c[1]); e.setBlue(c[2]);
    }

    private static float ease(float a, float b, float rate) {
        return Math.abs(b - a) <= rate ? b : a + Math.signum(b - a) * rate;
    }
}
