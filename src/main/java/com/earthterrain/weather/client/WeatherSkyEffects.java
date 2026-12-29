package com.earthterrain.weather.client;

import com.earthterrain.EarthTerrain;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterDimensionSpecialEffectsEvent;

/**
 * Overworld sky effects: while the live weather runs, rain/snow drawing, splashes and rain sound come from
 * {@link SimPrecipRenderer} (rain vs snow from the simulation, not the biome), and nothing is drawn when the local cell
 * only has cloud. {@link ClientWeather} raises the level's rain level a little under overcast skies to
 * darken the sky, and vanilla draws (faint) rain for any rain level above 0.
 */
@EventBusSubscriber(modid = EarthTerrain.MODID, value = Dist.CLIENT)
public final class WeatherSkyEffects extends DimensionSpecialEffects.OverworldEffects {
    @SubscribeEvent
    public static void register(RegisterDimensionSpecialEffectsEvent e) {
        e.register(BuiltinDimensionTypes.OVERWORLD_EFFECTS, new WeatherSkyEffects());
    }

    /** No vanilla clouds while {@link CloudLayer} draws the simulated ones. */
    @Override
    public boolean renderClouds(ClientLevel level, int ticks, float partialTick, com.mojang.blaze3d.vertex.PoseStack poseStack,
                                double camX, double camY, double camZ, org.joml.Matrix4f modelView, org.joml.Matrix4f projection) {
        return CloudLayer.active();
    }

    @Override
    public boolean renderSnowAndRain(ClientLevel level, int ticks, float partialTick, LightTexture lightTexture,
                                     double camX, double camY, double camZ) {
        com.earthterrain.hazard.client.BlizzardClient.draw(level, partialTick, lightTexture, camX, camY, camZ);
        // Live weather: draw rain or snow per column from the simulation (G2.3.2), or nothing under cloud only.
        com.earthterrain.weather.WeatherSync s = ClientWeather.current();
        if (s == null) return false;
        if (!ClientWeather.cloudOnly()) SimPrecipRenderer.render(level, s, ticks, partialTick, lightTexture, camX, camY, camZ);
        return true;
    }

    @Override
    public boolean tickRain(ClientLevel level, int ticks, Camera camera) {
        com.earthterrain.weather.WeatherSync s = ClientWeather.current();
        if (s == null) return false;
        if (!ClientWeather.cloudOnly()) SimPrecipRenderer.tick(level, s, ticks, camera);
        return true;
    }
}
