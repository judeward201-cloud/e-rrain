package com.earthterrain.weather.client;

import com.earthterrain.EarthTerrain;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;

/**
 * Greys the sky dome under overcast and darkens it under storms (G2.3.1.2): right after the game draws its sky, a
 * see-through full-screen layer of the overcast grey ({@link SkyTint}), so sun, moon and stars dim with it. Terrain,
 * Distant Horizons and clouds draw over it. Mist over far terrain is {@link CloudLayer}'s veil. Skipped with a shader
 * pack on: the pack draws its own sky.
 */
@EventBusSubscriber(modid = EarthTerrain.MODID, value = Dist.CLIENT)
public final class SkyOverlay {
    private SkyOverlay() {}

    @SubscribeEvent
    public static void afterSky(RenderLevelStageEvent e) {
        if (e.getStage() != RenderLevelStageEvent.Stage.AFTER_SKY || !ClientWeather.live() || ShaderPacks.inUse()) return;
        float o = SkyTint.overcast(ClientWeather.cover(), ClientWeather.storm());
        float a = Math.min(0.97f, o * 0.95f + ClientWeather.mist() * 0.6f);
        if (a < 0.01f) return;
        float[] g = ClientWeather.grey(e.getPartialTick().getGameTimeDeltaPartialTick(false));
        RenderSystem.backupProjectionMatrix();
        RenderSystem.setProjectionMatrix(new Matrix4f(), VertexSorting.ORTHOGRAPHIC_Z);
        Matrix4fStack mv = RenderSystem.getModelViewStack();
        mv.pushMatrix();
        mv.identity();
        RenderSystem.applyModelViewMatrix();
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShader(GameRenderer::getPositionShader);
        RenderSystem.setShaderColor(g[0], g[1], g[2], a);
        BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
        b.addVertex(-1, -1, 0); b.addVertex(1, -1, 0); b.addVertex(1, 1, 0); b.addVertex(-1, 1, 0);
        BufferUploader.drawWithShader(b.buildOrThrow());
        RenderSystem.setShaderColor(1, 1, 1, 1);
        RenderSystem.disableBlend();
        RenderSystem.depthMask(true);
        RenderSystem.enableDepthTest();
        mv.popMatrix();
        RenderSystem.applyModelViewMatrix();
        RenderSystem.restoreProjectionMatrix();
    }
}
