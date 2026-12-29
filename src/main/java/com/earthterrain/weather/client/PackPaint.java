package com.earthterrain.weather.client;

import com.earthterrain.EarthTerrain;
import com.earthterrain.volcano.client.FlowCloud;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.material.FogType;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

/**
 * Things of ours besides the clouds with an Iris shader pack on, lit by the pack. Between {@link #begin} and {@link #end} a caller draws into a
 * picture of our own, with plain OpenGL programs: not colours but how much sunlight (red), sky light (green) and glow (blue) there is. What
 * the pack makes of a cloud's sunlit top and shaded underside ({@link PackClouds#light}) turns that into colours. The grey sky, mist and the
 * inside of an ash cloud are one pass over the whole view. More in the vault (Shader packs).
 */
@EventBusSubscriber(modid = EarthTerrain.MODID, value = Dist.CLIENT)
public final class PackPaint {
    private static final int[] VIEWPORT = new int[4];
    private static boolean broken;
    private static RenderTarget picture;
    private static CloudProgram lit, air;
    private static int outer, program;

    private PackPaint() {}

    /** Whether a pack is on and this can draw. If not, callers draw as if this class did not exist. */
    public static boolean on() {
        return !broken && ShaderPacks.inUse();
    }

    /** Puts everything back and leaves the drawing to others from now on. */
    public static void fail(Throwable t) {
        broken = true;
        restore();
        EarthTerrain.LOGGER.error("Smoke, sky and rain curtains can't be drawn with this shader pack", t);
    }

    static void reload() {
        broken = false;
    }

    private static void remember() {
        outer = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, VIEWPORT);
        BufferUploader.reset();
        GlStateManager._activeTexture(org.lwjgl.opengl.GL13.GL_TEXTURE0);
    }

    private static void restore() {
        GL20.glUseProgram(program);
        GlStateManager._glBindVertexArray(0);
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, outer);
        GlStateManager._viewport(VIEWPORT[0], VIEWPORT[1], VIEWPORT[2], VIEWPORT[3]);
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
    }

    /** Starts an empty picture that has the world's depth, and binds it with its blending. */
    public static void begin() {
        remember();
        picture = VolumetricClouds.copyDepth(picture, Minecraft.getInstance().getMainRenderTarget());
        picture.bindWrite(true);
        // Past the game's own bookkeeping: a pack's program may have changed these.
        GL11.glColorMask(true, true, true, true);
        GL11.glDisable(GL11.GL_SCISSOR_TEST);
        RenderSystem.clearColor(0, 0, 0, 0);
        RenderSystem.clear(GL11.GL_COLOR_BUFFER_BIT, Minecraft.ON_OSX);
        RenderSystem.enableBlend();
        GL11.glEnable(GL11.GL_BLEND);
        RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA, GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
        RenderSystem.enableDepthTest();
        RenderSystem.depthFunc(GL11.GL_LEQUAL);
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
    }

    /** Has the pack light the picture and puts it into the pack's scene. */
    public static void end(RenderLevelStageEvent e) throws java.io.IOException {
        if (lit == null) lit = new CloudProgram("lit");
        intoPack(e);
        lit.use().texture("Picture", picture.getColorTextureId()).texture("Lit", PackClouds.sunlit()).texture("Shaded", PackClouds.shaded()).draw();
        restore();
    }

    private static void intoPack(RenderLevelStageEvent e) {
        PackClouds.light(e.getModelViewMatrix(), e.getProjectionMatrix(), Minecraft.getInstance().level, e.getPartialTick().getGameTimeDeltaPartialTick(false));
        PackClouds.bindScene();
        RenderTarget screen = Minecraft.getInstance().getMainRenderTarget();
        GlStateManager._viewport(0, 0, screen.width, screen.height);
        VolumetricClouds.begin();
        GL11.glColorMask(true, true, true, true);
        RenderSystem.enableBlend();
        GL11.glEnable(GL11.GL_BLEND);
        RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA, GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
    }

    /** Before the clouds: the grey the pack's sky is missing, mist, and the inside of a pyroclastic cloud. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void air(RenderLevelStageEvent e) {
        if (e.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || !on()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || e.getCamera().getFluidInCamera() != FogType.NONE) return;
        float sky = 0, mist = 0, ash = FlowCloud.inside();
        if (ClientWeather.live() && CloudConfig.oursWithShaders()) {
            mist = ClientWeather.mist();
            float want = Math.min(0.97f, SkyTint.overcast(ClientWeather.cover(), ClientWeather.storm()) * 0.95f + mist * 0.6f);
            sky = PackMath.missing(want, mc.level.getRainLevel(e.getPartialTick().getGameTimeDeltaPartialTick(false)));
        }
        if (sky < 0.01f && mist < 0.02f && ash < 0.02f) return;
        remember();
        try {
            if (air == null) air = new CloudProgram("air");
            intoPack(e);
            VolumetricClouds.view(e.getModelViewMatrix(), e.getProjectionMatrix());
            float[] dh = DhClouds.terms();
            VolumetricClouds.place(air.use().texture("NowDepth", mc.getMainRenderTarget().getDepthTextureId()).texture("DhDepthTex", DhClouds.texture()).set("DhDepth", dh)
                    .texture("Shaded", PackClouds.shaded())).set("Sky", sky, 1 - 0.35f * ClientWeather.storm()).set("Mist", mist).set("Ash", ash).draw();
            restore();
        } catch (Exception ex) {
            fail(ex);
        }
    }
}
