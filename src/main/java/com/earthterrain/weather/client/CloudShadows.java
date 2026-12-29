package com.earthterrain.weather.client;

import com.earthterrain.EarthTerrain;
import com.earthterrain.weather.core.CloudMap;
import com.earthterrain.weather.core.ShadeMath;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import java.io.IOException;
import java.nio.ByteBuffer;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

/**
 * Shadows of our clouds on the land. {@code shadow.fsh} follows the sunlight through the cloud map ({@link VolumetricClouds}) into a flat
 * shadow map; {@code shade.fsh} looks every pixel of the world up in it and multiplies the picture. {@link CloudLayer} calls it between the
 * world and the clouds; with a shader pack it goes into the pack's picture. More in the vault (Clouds, "Shadows on the land").
 */
@EventBusSubscriber(modid = EarthTerrain.MODID, value = Dist.CLIENT)
final class CloudShadows {
    /** With a pack sunlight and sky light are mixed in ways we don't know: weaker. */
    private static final float WITH_PACK = 0.6f;
    private static final float[] NO_FOG = {1e6f, 2e6f};

    /**
     * What the passes need besides the clouds' frame. cover: the texture of {@link CoverMap}, 0 for none. fog: where the game's fog starts
     * and is complete, mist: 0..1, how much of the view it hides.
     */
    record Look(int cover, float[] fog, float mist) {}

    private static CloudProgram shadow, shade;
    private static boolean broken;
    private static int map, target, size;
    /** Of this frame, null when there are no shadows in it. */
    private static VolumetricClouds.Frame frame;
    private static VolumetricClouds.Light light;
    private static Look look;
    private static float strength;
    private static final float[] TERMS = new float[2];

    private CloudShadows() {}

    /** Whether shadows are switched on and work. */
    static boolean on() {
        return !broken && CloudConfig.shadows();
    }

    static void reload() {
        if (shadow != null) shadow.delete();
        if (shade != null) shade.delete();
        shadow = shade = null;
        broken = false;
        frame = null;
    }

    /** Only the shadows stop; clouds and the rest go on. */
    static void fail(Throwable t) {
        broken = true;
        frame = null;
        EarthTerrain.LOGGER.error("Cloud shadows can't be drawn here; switched off until resources are reloaded", t);
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post e) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.isPaused() || !on() || !CloudLayer.active()) return;
        try {
            CoverMap.tick(mc.level, mc.gameRenderer.getMainCamera().getPosition());
        } catch (RuntimeException ex) {
            fail(ex);
        }
    }

    /** The blocky style draws without the clouds' map: makes it for the shadows alone. */
    static void mapOnly(VolumetricClouds.Frame f) {
        guarded(() -> VolumetricClouds.mapNow(f));
    }

    /** In the game: this frame's shadow map, and without a pack the shade on everything solid. The clouds' map must be ready. */
    static void solid(VolumetricClouds.Frame f, VolumetricClouds.Light l, RenderLevelStageEvent e) {
        frame = null;
        if (f == null || !on() || e.getCamera().getFluidInCamera() != FogType.NONE) return;
        guarded(() -> {
            Look k = new Look(CoverMap.texture(), f.pack() ? NO_FOG : new float[] {RenderSystem.getShaderFogStart(), RenderSystem.getShaderFogEnd()},
                    ClientWeather.live() ? ClientWeather.mist() : 0);
            if (prepare(f, l, k, CloudConfig.quality() == CloudConfig.Quality.LOW ? 256 : 512) && !f.pack()) land(false);
        });
    }

    /** Without a pack: the shade on water, once that is drawn. */
    static void water() {
        if (frame != null && !frame.pack() && CloudConfig.quality() != CloudConfig.Quality.LOW) guarded(() -> land(true));
        frame = null;
    }

    /** With a pack: into its picture, which is only lit by now, before our mist and clouds go over it. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void intoPack(RenderLevelStageEvent e) {
        if (e.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || frame == null || !frame.pack()) return;
        guarded(() -> {
            PackClouds.light(e.getModelViewMatrix(), e.getProjectionMatrix(), Minecraft.getInstance().level, e.getPartialTick().getGameTimeDeltaPartialTick(false));
            VolumetricClouds.view(frame.modelView(), frame.projection());
            PackClouds.bindScene();
            RenderTarget screen = VolumetricClouds.screenSource.get();
            // The scene picture has no depth of its own, so the game's can be read as it is.
            pass(screen.getDepthTextureId(), screen.getDepthTextureId(), 1);
        });
        frame = null;
    }

    private interface Drawing {
        void run() throws Exception;
    }

    private static void guarded(Drawing d) {
        int outer = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING), program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        int[] at = new int[4];
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, at);
        try {
            d.run();
        } catch (Exception ex) {
            fail(ex);
        } finally {
            GlStateManager._activeTexture(GL13.GL_TEXTURE0);
            GL20.glUseProgram(program);
            GlStateManager._glBindVertexArray(0);
            GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, outer);
            GlStateManager._viewport(at[0], at[1], at[2], at[3]);
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(true);
            RenderSystem.enableCull();
        }
    }

    /** Draws the shadow map. False when the sun is too low for shadows; by night torches would dim, so the moon makes none. */
    static boolean prepare(VolumetricClouds.Frame f, VolumetricClouds.Light l, Look k, int wide) throws IOException {
        // Moonlight comes from a "dir" as high as the sun's: tell them apart by strength.
        strength = ShadeMath.strength(l.dir()[1]) * ShadeMath.day(l.color()) * (1 - k.mist) * (f.pack() ? WITH_PACK : 1);
        if (strength < 0.02f) return false;
        if (shadow == null) {
            shadow = new CloudProgram("shadow");
            shade = new CloudProgram("shade");
        }
        if (size != wide) make(wide);
        VolumetricClouds.begin();
        RenderSystem.disableBlend();
        GL11.glColorMask(true, true, true, true);
        GL11.glDisable(GL11.GL_SCISSOR_TEST);
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, target);
        GlStateManager._viewport(0, 0, size, size);
        double refY = f.base().at(f.camera().x, f.camera().z);
        float[] eye = {VolumetricClouds.wrap(f.camera().x - f.offsetX()), (float) (f.camera().y - refY), VolumetricClouds.wrap(f.camera().z - f.offsetZ())};
        shadow.use().texture("Map", VolumetricClouds.map()).set("Camera", eye).set("LightDir", l.dir()).draw();
        GlStateManager._bindTexture(map);
        GL30.glGenerateMipmap(GL11.GL_TEXTURE_2D);
        frame = f;
        light = l;
        look = k;
        return true;
    }

    /** Multiplies the framebuffer that is bound: everything solid, or only what water and glass have covered since. */
    static void land(boolean water) {
        int outer = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        // prepare() left the shadow map bound; the caller's picture is the game's.
        RenderTarget screen = VolumetricClouds.screenSource.get();
        int solid = VolumetricClouds.solidDepth(), now = water ? VolumetricClouds.depthNow(frame.projection(), TERMS) : solid;
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, outer == target ? screen.frameBufferId : outer);
        pass(solid, now, water ? 2 : 1);
    }

    private static void pass(int before, int now, int part) {
        RenderTarget screen = VolumetricClouds.screenSource.get();
        GlStateManager._viewport(0, 0, screen.width, screen.height);
        VolumetricClouds.begin();
        // Past the game's own bookkeeping: a pack's program may have changed these.
        GL11.glColorMask(true, true, true, true);
        GL11.glDisable(GL11.GL_SCISSOR_TEST);
        RenderSystem.enableBlend();
        GL11.glEnable(GL11.GL_BLEND);
        // Twice the drawn number times what is there: that can brighten too.
        RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.DST_COLOR, GlStateManager.DestFactor.SRC_COLOR, GlStateManager.SourceFactor.ZERO, GlStateManager.DestFactor.ONE);
        Vec3 c = frame.camera();
        double refY = frame.base().at(c.x, c.z);
        float[] dh = DhClouds.terms();
        VolumetricClouds.place(shade.use().texture("Shadow", map).texture("SceneDepth", before).texture("NowDepth", now).texture("DhDepthTex", DhClouds.texture())
                        .texture("Cover", look.cover)).set("DhDepth", dh)
                .set("Camera", VolumetricClouds.wrap(c.x - frame.offsetX()), (float) (c.y - refY), VolumetricClouds.wrap(c.z - frame.offsetZ()))
                .set("Eye", (float) (c.x - Math.floor(c.x / 256) * 256), (float) c.y, (float) (c.z - Math.floor(c.z / 256) * 256))
                .set("LightDir", light.dir()).set("Floor", ShadeMath.floor(light.color(), light.sky())).set("Strength", strength)
                .set("Fog", look.fog[0], Math.max(look.fog[0] + 0.1f, look.fog[1])).set("HasCover", look.cover == 0 ? 0 : 1)
                .set("Around", (float) (Math.log(size / 16.0) / Math.log(2))).set("Part", part).draw();
    }

    private static void make(int wide) {
        if (map == 0) {
            map = GlStateManager._genTexture();
            target = GlStateManager.glGenFramebuffers();
        }
        GlStateManager._bindTexture(map);
        VolumetricClouds.plainUnpack();
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR_MIPMAP_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_MAX_LEVEL, 6);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_RGBA16F, wide, wide, 0, GL11.GL_RGBA, GL11.GL_FLOAT, (ByteBuffer) null);
        GL30.glGenerateMipmap(GL11.GL_TEXTURE_2D);
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, target);
        GlStateManager._glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, map, 0);
        if (GlStateManager.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER) != GL30.GL_FRAMEBUFFER_COMPLETE) throw new IllegalStateException("shadow map not complete");
        size = wide;
    }
}
