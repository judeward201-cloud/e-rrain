package com.earthterrain.weather.client;

import com.earthterrain.EarthTerrain;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.io.IOException;
import java.nio.ByteBuffer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.ShaderInstance;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

/**
 * Our clouds with an Iris shader pack on, lit by the pack. The pack's own cloud program (gbuffers_clouds) colours two
 * plain sheets that fill the view: one as the sunlit top of a cloud, one as its shaded underside. Our cloud picture says
 * how much of each a pixel gets, and the mix goes into the pack's scene picture, so its fog, bloom and tone mapping come
 * after. The sheets are small, because light changes slowly over the sky. More in the vault (Clouds, "With a shader pack").
 */
final class PackClouds {
    /** Screen pixels per sheet pixel; how far away the sheets are: near, so that the pack doesn't fade them into its fog. */
    private static final int SHRINK = 8;
    private static final float AWAY = 48;

    private static boolean broken, fresh;
    private static int white, scene;
    private static Sheet lit, shaded;
    private static VertexBuffer quad;
    /** The picture the pack's cloud program draws into: what we have to draw into too. */
    private static int packPicture, packLevel;

    private PackClouds() {}

    static boolean works() {
        return !broken;
    }

    static void fail(Throwable t) {
        broken = true;
        EarthTerrain.LOGGER.error("Clouds can't be drawn with this shader pack; leaving them to the pack", t);
    }

    static void reload() {
        broken = false;
    }

    private static final class Sheet {
        final int fbo = GlStateManager.glGenFramebuffers(), width, height, texture;

        Sheet(int width, int height) {
            this.width = width;
            this.height = height;
            texture = GlStateManager._genTexture();
            GlStateManager._bindTexture(texture);
            for (int p : new int[] {GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_TEXTURE_MAG_FILTER}) GL11.glTexParameteri(GL11.GL_TEXTURE_2D, p, GL11.GL_LINEAR);
            for (int p : new int[] {GL11.GL_TEXTURE_WRAP_S, GL11.GL_TEXTURE_WRAP_T}) GL11.glTexParameteri(GL11.GL_TEXTURE_2D, p, GL12.GL_CLAMP_TO_EDGE);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_MAX_LEVEL, 0);
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_RGBA16F, width, height, 0, GL11.GL_RGBA, GL11.GL_FLOAT, (ByteBuffer) null);
            GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, fbo);
            GlStateManager._glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, texture, 0);
            if (GlStateManager.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER) != GL30.GL_FRAMEBUFFER_COMPLETE) throw new IllegalStateException("cloud light sheet not complete");
        }

        void delete() {
            GlStateManager._deleteTexture(texture);
            GlStateManager._glDeleteFramebuffers(fbo);
        }
    }

    /**
     * Has the pack light this frame's clouds and puts them into its scene. After water and glass, because only then are
     * the pack's own passes over the solid world done; they would paint the sky over anything drawn earlier.
     *
     * @param blocks the blocky style's picture, or null for the volumetric one
     * @param inside how much the blocky style hides because the camera is in a cloud, and that cloud's brightness
     */
    static void compose(Matrix4f modelView, Matrix4f projection, ClientLevel level, float partial, RenderTarget blocks, float inside, float insideShade) throws IOException {
        RenderTarget screen = Minecraft.getInstance().getMainRenderTarget();
        int outer = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING), program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        light(modelView, projection, level, partial);
        bindScene();
        VolumetricClouds.composeIntoPack(lit.texture, shaded.texture, blocks, inside, insideShade);
        GL20.glUseProgram(program);
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, outer);
        GlStateManager._viewport(0, 0, screen.width, screen.height);
    }

    /** The sheets are lit once a frame, for the clouds and for {@link PackPaint}. */
    static void newFrame() {
        fresh = false;
    }

    static int sunlit() {
        return lit.texture;
    }

    static int shaded() {
        return shaded.texture;
    }

    /** Binds the picture the pack's programs draw into, without a depth. Only after {@link #light}. */
    static void bindScene() {
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, scene);
        GlStateManager._glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, packPicture, packLevel);
        if (GlStateManager.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER) != GL30.GL_FRAMEBUFFER_COMPLETE) throw new IllegalStateException("the pack's picture can't be drawn into");
    }

    /** Has the pack light the two sheets, unless that is done for this frame. Leaves another framebuffer and program bound. */
    static void light(Matrix4f modelView, Matrix4f projection, ClientLevel level, float partial) {
        if (fresh) return;
        RenderTarget screen = Minecraft.getInstance().getMainRenderTarget();
        BufferUploader.reset();
        int w = Math.max(1, screen.width / SHRINK), h = Math.max(1, screen.height / SHRINK);
        if (lit == null || lit.width != w || lit.height != h) {
            if (lit != null) {
                lit.delete();
                shaded.delete();
            }
            lit = new Sheet(w, h);
            shaded = new Sheet(w, h);
        }
        if (white == 0) {
            white = GlStateManager._genTexture();
            GlStateManager._bindTexture(white);
            VolumetricClouds.plainUnpack();
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_MAX_LEVEL, 0);
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, 1, 1, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, BufferUtils.createByteBuffer(4).putInt(0, -1));
            scene = GlStateManager.glGenFramebuffers();
        }

        int oldTexture = RenderSystem.getShaderTexture(0);
        RenderSystem.setShaderTexture(0, white);
        Minecraft.getInstance().gameRenderer.lightTexture().turnOnLightLayer();
        VolumetricClouds.Light l = VolumetricClouds.light(level, partial);
        packPicture = 0;
        sheet(lit, modelView, projection, l, true);
        sheet(shaded, modelView, projection, l, false);
        RenderSystem.setShaderTexture(0, oldTexture);

        if (packPicture == 0) throw new IllegalStateException("the pack has no cloud or particle program");
        fresh = true;
    }

    /**
     * Fills a sheet, each layer over the one before where it draws anything: our own light, then the pack's particle
     * program, which every pack has, then its cloud program. Packs leave that one empty while their "vanilla clouds" are off.
     */
    private static void sheet(Sheet to, Matrix4f modelView, Matrix4f projection, VolumetricClouds.Light l, boolean top) {
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, to.fbo);
        float[] c = new float[3];
        for (int i = 0; i < 3; i++) c[i] = 1 - (float) Math.exp(-1.2 * (l.sky()[i] + (top ? l.color()[i] : 0)));
        GlStateManager._colorMask(true, true, true, true);
        GL11.glDisable(GL11.GL_SCISSOR_TEST);
        RenderSystem.clearColor(c[0], c[1], c[2], 1);
        RenderSystem.clear(GL11.GL_COLOR_BUFFER_BIT, Minecraft.ON_OSX);
        RenderSystem.clearColor(0, 0, 0, 0);
        // Only the particle light can't tell top from underside by itself.
        layer(GameRenderer.getParticleShader(), DefaultVertexFormat.PARTICLE, to, modelView, projection, l, top, true);
        layer(GameRenderer.getRendertypeCloudsShader(), DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL, to, modelView, projection, l, top, false);
    }

    private static void layer(ShaderInstance shader, VertexFormat format, Sheet to, Matrix4f modelView, Matrix4f projection, VolumetricClouds.Light l, boolean top, boolean particle) {
        // Vanilla's own program: the pack has none for this.
        if (shader == null || !shader.getVertexFormat().equals(format) || shader.getClass() == ShaderInstance.class) return;
        try (ByteBufferBuilder mem = new ByteBufferBuilder(512)) {
            BufferBuilder b = new BufferBuilder(mem, VertexFormat.Mode.QUADS, format);
            // A little wider than the view, for packs that shift the picture by part of a pixel.
            Matrix4f back = new Matrix4f(projection).mul(modelView).invert();
            for (int k = 0; k < 4; k++) {
                float x = k == 1 || k == 2 ? 1.1f : -1.1f, y = k >= 2 ? 1.1f : -1.1f;
                Vector3f from = back.transformProject(new Vector3f(x, y, -1)), p = back.transformProject(new Vector3f(x, y, 0.9f)).sub(from).normalize(AWAY).add(from);
                VertexConsumer v = b.addVertex(p.x, p.y, p.z);
                v.setUv(0.5f, 0.5f);
                if (top) v.setColor(1f, 1f, 1f, 1f);
                else v.setColor(0.5f, 0.51f, 0.54f, 1f);
                if (particle) v.setLight(LightTexture.pack(0, 15));
                else if (top) v.setNormal(l.dir()[0] * 0.6f, 0.8f, l.dir()[2] * 0.6f);
                else v.setNormal(0, -1, 0);
            }
            if (quad == null) quad = new VertexBuffer(VertexBuffer.Usage.DYNAMIC);
            quad.bind();
            quad.upload(b.buildOrThrow());
        }
        RenderSystem.disableBlend();
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        shader.setDefaultUniforms(VertexFormat.Mode.QUADS, modelView, projection, Minecraft.getInstance().getWindow());
        shader.apply();
        try {
            int at = GL11.glGetInteger(GL20.GL_DRAW_BUFFER0);
            if (at >= GL30.GL_COLOR_ATTACHMENT0 && GL30.glGetFramebufferAttachmentParameteri(GL30.GL_DRAW_FRAMEBUFFER, at, GL30.GL_FRAMEBUFFER_ATTACHMENT_OBJECT_TYPE) == GL11.GL_TEXTURE) {
                packPicture = GL30.glGetFramebufferAttachmentParameteri(GL30.GL_DRAW_FRAMEBUFFER, at, GL30.GL_FRAMEBUFFER_ATTACHMENT_OBJECT_NAME);
                packLevel = GL30.glGetFramebufferAttachmentParameteri(GL30.GL_DRAW_FRAMEBUFFER, at, GL30.GL_FRAMEBUFFER_ATTACHMENT_TEXTURE_LEVEL);
            }
            GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, to.fbo);
            GlStateManager._viewport(0, 0, to.width, to.height);
            boolean blend = GL11.glIsEnabled(GL11.GL_BLEND);
            if (blend) GL11.glDisable(GL11.GL_BLEND); // the pack's own setting for this program
            int id = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
            // The sheet is smaller than the screen the pack thinks it draws on, and it counts as the top or the bottom of
            // the game's cloud layer, wherever the camera is. Iris doesn't send these again, so they are put back.
            Changed[] changed = {change(id, "viewWidth", to.width), change(id, "viewHeight", to.height), change(id, "texelSize", 1f / to.width, 1f / to.height),
                    change(id, "cloudHeight", top ? -1e5f : 1e5f)};
            quad.draw();
            for (Changed c : changed) if (c != null) put(c.at, c.old);
            if (blend) GL11.glEnable(GL11.GL_BLEND);
        } finally {
            shader.clear();
            VertexBuffer.unbind();
        }
    }

    private record Changed(int at, float[] old) {}

    private static Changed change(int program, String name, float... to) {
        int at = GL20.glGetUniformLocation(program, name);
        if (at < 0) return null;
        float[] old = new float[4];
        GL20.glGetUniformfv(program, at, old);
        Changed c = new Changed(at, java.util.Arrays.copyOf(old, to.length));
        put(at, to);
        return c;
    }

    private static void put(int at, float[] v) {
        if (v.length == 1) GL20.glUniform1f(at, v[0]);
        else GL20.glUniform2f(at, v[0], v[1]);
    }
}
