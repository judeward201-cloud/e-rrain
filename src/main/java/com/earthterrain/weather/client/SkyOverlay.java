package com.earthterrain.weather.client;

import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL11;
import net.minecraft.world.phys.Vec3;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.Camera;
import java.io.IOException;
import com.mojang.blaze3d.platform.GlStateManager;
import com.earthterrain.weather.core.SkyRing;
import com.earthterrain.weather.core.CloudField;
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
 * pack on: the pack draws its own sky, and {@link PackPaint} adds what is missing.
 */
@EventBusSubscriber(modid = EarthTerrain.MODID, value = Dist.CLIENT)
public final class SkyOverlay {
    private SkyOverlay() {}

    static final SkyRing.Look LOOK = new SkyRing.Look() {
        @Override
        public float overcast(float cover, float storm) {
            return SkyTint.overcast(cover, storm);
        }

        @Override
        public float storm(float instability, float precip) {
            return SkyTint.storm(instability, precip);
        }
    };
    private static final SkyRing RING = new SkyRing();
    private static CloudProgram program;
    private static boolean broken;
    private static long last;
    private static ClientLevel level;

    static void reload() {
        if (program != null) program.delete();
        program = null;
        broken = false;
    }

    /** Follows the weather round the eye. False when the sky has no sides now: switched off, or nothing is known. */
    private static boolean sides(Vec3 eye) {
        CloudField f = CloudLayer.weather();
        ClientLevel now = Minecraft.getInstance().level;
        if (now != level) RING.reset();
        level = now;
        if (broken || f == null || !CloudConfig.skySides()) {
            RING.reset();
            return false;
        }
        long t = System.nanoTime();
        RING.follow(f, eye.x, eye.z, Minecraft.getInstance().isPaused() ? 0 : Math.min(1, (t - last) / 1e9), LOOK);
        last = t;
        return true;
    }

    /** Grey and storm for the fog's colour: half of what is here, half of where the eye looks. */
    static float[] toward(Camera camera, float grey, float storm) {
        if (!ShaderPacks.inUse() && sides(camera.getPosition())) {
            org.joml.Vector3f to = camera.getLookVector();
            float flat = Math.min(1, 2 * (float) Math.hypot(to.x, to.z)) * 0.5f; // straight up or down there is no direction
            grey += (RING.toward(to.x, to.z, 0) - grey) * flat;
            storm += (RING.toward(to.x, to.z, 1) - storm) * flat;
        }
        return new float[] {grey, storm};
    }

    /** Draws the grey into what is bound. {@code sky}: the light of the sky. */
    static void paint(Matrix4f modelView, Matrix4f projection, SkyRing ring, float grey, float storm, float[] sky) throws IOException {
        if (program == null) program = new CloudProgram("sky");
        int before = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        VolumetricClouds.view(modelView, projection);
        VolumetricClouds.begin();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        VolumetricClouds.place(program.use()).set("Here", grey, storm).set("Grey", SkyTint.grey(sky, 0));
        for (int i = 0; i < SkyRing.POINTS; i++) program.set("Ring[" + i + "]", ring.values()[i * 2], ring.values()[i * 2 + 1]);
        program.draw();
        GL20.glUseProgram(before);
        GlStateManager._glBindVertexArray(0);
        RenderSystem.disableBlend();
        RenderSystem.depthMask(true);
        RenderSystem.enableDepthTest();
        RenderSystem.enableCull();
    }

    @SubscribeEvent
    public static void afterSky(RenderLevelStageEvent e) {
        if (e.getStage() != RenderLevelStageEvent.Stage.AFTER_SKY || !ClientWeather.live() || ShaderPacks.inUse()) return;
        if (ClientWeather.mist() < 0.02f && sides(e.getCamera().getPosition())) {
            try {
                paint(e.getModelViewMatrix(), e.getProjectionMatrix(), RING, SkyTint.overcast(ClientWeather.cover(), ClientWeather.storm()), ClientWeather.storm(),
                        VolumetricClouds.light(Minecraft.getInstance().level, e.getPartialTick().getGameTimeDeltaPartialTick(false)).sky());
                return;
            } catch (Exception ex) {
                broken = true;
                EarthTerrain.LOGGER.error("The sky can't be drawn with a dark and a bright side here", ex);
            }
        }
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
