package com.earthterrain.weather.client;

import com.earthterrain.EarthTerrain;
import com.earthterrain.weather.core.CloudBase;
import com.earthterrain.weather.core.CloudField;
import com.earthterrain.weather.core.CloudMap;
import com.earthterrain.weather.core.CloudMesher;
import com.earthterrain.weather.core.CloudNoise;
import com.earthterrain.weather.core.PrecipLook;
import com.earthterrain.weather.core.Rainbow;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ShortBuffer;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

/**
 * Soft 3D clouds: the columns the blocky clouds are made of, as the density of a cloud that rays march through. How it
 * works is in the vault (Clouds, "Volumetric clouds"). Drawn at part of the screen's size, then brought up to full size
 * along the edges of what stands in front. {@link CloudLayer} decides when.
 */
public final class VolumetricClouds {
    private static final int SIZE = CloudMap.SIZE, COARSE = SIZE / 8;

    private static CloudProgram map, coarse, march, compose, blocks;
    /** The march's savings (bits, see march.fsh). Test clients only: the number in {@code cloudtune.txt} in the game folder,
     * read once a second, turns some off so each can be measured without a restart. 16 (Java side): MEDIUM marches one ray
     * per 3x3 screen pixels; off, per 2x2 as before G2.3.1.12. */
    private static int tune = 31;
    private static long tuneRead;

    private static int tune() {
        if (!com.earthterrain.client.BackgroundClient.ENABLED) return 31;
        long now = System.currentTimeMillis();
        if (now - tuneRead > 1000) {
            tuneRead = now;
            try {
                tune = Integer.parseInt(java.nio.file.Files.readString(java.nio.file.Path.of("cloudtune.txt")).trim());
            } catch (Exception ex) {
                tune = 31;
            }
        }
        return tune;
    }
    private static boolean broken;
    /** The quality in use and what the world is drawn into. The test tool WeatherView has its own. */
    static Supplier<CloudConfig.Quality> quality = CloudConfig::quality;
    static Supplier<RenderTarget> screenSource = () -> Minecraft.getInstance().getMainRenderTarget();
    private static int vao, noise;
    /** Cloud maps before and after this step of the weather, and this frame's with its coarse version. */
    private static int oldMap, newMap;
    private static Target current, squares, picture;
    /** The game's depth before water and glass, and after. */
    private static RenderTarget solid, all;
    private static final ShortBuffer UPLOAD = BufferUtils.createShortBuffer(SIZE * SIZE * 4);
    private static final Matrix4f FROM_CLIP = new Matrix4f(), TO_CLIP = new Matrix4f();
    private static final float[] GAME = new float[2], CLIP_W = new float[4];
    private static int scale;
    /** Of the streaks' pattern (5,200 blocks high) per second: about 45 blocks a second. */
    private static final double RAIN_SPEED = 45 / 5200.0;

    /** What a frame needs from {@link CloudLayer}. offset: how far the wind carried the pattern. open: sky light at the eye, 0..1. */
    record Frame(Matrix4f modelView, Matrix4f projection, Vec3 camera, double offsetX, double offsetZ, CloudMesher.State state,
                 float morph, CloudBase base, int baseTexture, float range, boolean pack, Rain rain, Glow glow, Fog fog, float open) {}

    /** Fog on the land: the texture of {@link com.earthterrain.weather.core.FogMap} and the highest Y it reaches; seconds: for its slow waves. */
    record Fog(int texture, float top, double seconds) {}

    /** Lightning inside the clouds: how many, four numbers each for the place from the camera and the radius, and how bright each is. */
    record Glow(int count, float[] places, float[] bright) {}

    /** As many as march.fsh has room for. */
    static final int GLOWS = 4;

    /** The veils of rain: the texture of {@link com.earthterrain.weather.core.RainMap}, the slant (blocks sideways per block down) and the seconds of falling; bow: how strong a rainbow may be. */
    record Rain(int texture, double[] slant, double seconds, float bow) {}

    private VolumetricClouds() {}

    /** Textures of one size that are drawn into together. */
    private static final class Target {
        final int fbo = GlStateManager.glGenFramebuffers(), width, height;
        final int[] textures;

        Target(int width, int height, int filter, int... formats) {
            this.width = width;
            this.height = height;
            textures = new int[formats.length];
            int[] draw = new int[formats.length];
            GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, fbo);
            for (int i = 0; i < formats.length; i++) {
                textures[i] = texture(filter);
                GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, formats[i], width, height, 0, formats[i] == GL30.GL_RG32F ? GL30.GL_RG : GL11.GL_RGBA, GL11.GL_FLOAT, (ByteBuffer) null);
                draw[i] = GL30.GL_COLOR_ATTACHMENT0 + i;
                GlStateManager._glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, draw[i], GL11.GL_TEXTURE_2D, textures[i], 0);
            }
            GL20.glDrawBuffers(draw);
            if (GlStateManager.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER) != GL30.GL_FRAMEBUFFER_COMPLETE) throw new IllegalStateException("cloud picture not complete");
        }

        void bind() {
            GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, fbo);
            GlStateManager._viewport(0, 0, width, height);
        }

        void delete() {
            for (int t : textures) GlStateManager._deleteTexture(t);
            GlStateManager._glDeleteFramebuffers(fbo);
        }
    }

    /** A new 2D texture that wraps around, bound. */
    private static int texture(int filter) {
        int t = GlStateManager._genTexture();
        GlStateManager._bindTexture(t);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, filter);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, filter);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_MAX_LEVEL, 0);
        return t;
    }

    /** The resource packs were (re)loaded: compile the shaders again at the next frame. */
    static void reload() {
        for (CloudProgram p : new CloudProgram[] {map, coarse, march, compose, blocks}) if (p != null) p.delete();
        map = coarse = march = compose = blocks = null;
        broken = false;
    }

    /** False when this computer can't draw them; {@link CloudLayer} then uses the blocky clouds. */
    static boolean works() {
        return !broken;
    }

    static void fail(Throwable t) {
        broken = true;
        EarthTerrain.LOGGER.error("Volumetric clouds can't be drawn here; using the blocky ones", t);
    }

    static boolean hasNoise() {
        return noise != 0;
    }

    static void uploadNoise(byte[] bytes) {
        ByteBuffer b = BufferUtils.createByteBuffer(bytes.length).put(bytes).flip();
        noise = GL11.glGenTextures();
        plainUnpack();
        GL11.glBindTexture(GL12.GL_TEXTURE_3D, noise);
        GL11.glTexParameteri(GL12.GL_TEXTURE_3D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL12.GL_TEXTURE_3D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL12.GL_TEXTURE_3D, GL12.GL_TEXTURE_MAX_LEVEL, 0);
        GL12.glTexImage3D(GL12.GL_TEXTURE_3D, 0, GL11.GL_RGBA8, CloudNoise.SIZE, CloudNoise.SIZE, CloudNoise.SIZE, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, b);
        GL11.glBindTexture(GL12.GL_TEXTURE_3D, 0);
    }

    /** The map the clouds go to from now on; the one they came from stays. {@code afresh}: there is nothing to come from. */
    static void uploadMap(short[] texels, boolean afresh) {
        plainUnpack();
        if (newMap == 0) {
            oldMap = emptyMap();
            newMap = emptyMap();
            afresh = true;
        }
        int t = oldMap;
        oldMap = newMap;
        newMap = t;
        UPLOAD.clear();
        UPLOAD.put(texels).flip();
        fillMap(newMap);
        if (afresh) fillMap(oldMap);
    }

    private static int emptyMap() {
        int t = texture(GL11.GL_NEAREST);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_RGBA16F, SIZE, SIZE, 0, GL11.GL_RGBA, GL30.GL_HALF_FLOAT, (ByteBuffer) null);
        return t;
    }

    private static void fillMap(int t) {
        GlStateManager._bindTexture(t);
        GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, SIZE, SIZE, GL11.GL_RGBA, GL30.GL_HALF_FLOAT, UPLOAD);
    }

    /** Uploads read our buffers from their start, whatever the last upload was set to. */
    static void plainUnpack() {
        GlStateManager._pixelStore(GL11.GL_UNPACK_ROW_LENGTH, 0);
        GlStateManager._pixelStore(GL11.GL_UNPACK_SKIP_ROWS, 0);
        GlStateManager._pixelStore(GL11.GL_UNPACK_SKIP_PIXELS, 0);
        GlStateManager._pixelStore(GL12.GL_UNPACK_IMAGE_HEIGHT, 0);
        GlStateManager._pixelStore(GL12.GL_UNPACK_SKIP_IMAGES, 0);
        GlStateManager._pixelStore(GL11.GL_UNPACK_ALIGNMENT, 4);
    }

    /** What both styles need before they draw: the programs, the world's depth so far and how to read it. */
    private static void prepare(Matrix4f modelView, Matrix4f projection) throws IOException {
        if (compose == null) compose = new CloudProgram("compose");
        solid = copyDepth(solid, screenSource.get());
        view(modelView, projection);
    }

    /** How to get from a pixel and its depth to a place. */
    static void view(Matrix4f modelView, Matrix4f projection) {
        TO_CLIP.set(projection).mul(modelView);
        TO_CLIP.invert(FROM_CLIP);
        CLIP_W[0] = TO_CLIP.m03();
        CLIP_W[1] = TO_CLIP.m13();
        CLIP_W[2] = TO_CLIP.m23();
        CLIP_W[3] = TO_CLIP.m33();
        CloudLayer.depthTerms(projection, GAME);
    }

    /** The blocky style's mesh shader as plain OpenGL: Iris doesn't let the game's kind of shader draw while a pack is on. */
    static CloudProgram blocks(Matrix4f modelView, Matrix4f projection) throws IOException {
        if (blocks == null) blocks = new CloudProgram("core/clouds", "core/clouds", "Position", "Color", "UV1", "UV2");
        prepare(modelView, projection);
        return blocks;
    }

    /** This frame's map of the clouds, for them and for {@link CloudShadows}. Returns the height its heights count from. */
    static double mapNow(Frame f) throws IOException {
        if (map == null) map = new CloudProgram("map");
        if (current == null) current = new Target(SIZE, SIZE, GL11.GL_LINEAR, GL30.GL_RGBA16F, GL30.GL_RGBA16F, GL30.GL_RGBA16F);
        prepare(f.modelView, f.projection);
        begin();
        RenderSystem.disableBlend();
        // Heights near the camera are small numbers in the map, so they keep their precision.
        double refY = f.base.at(f.camera.x, f.camera.z);
        int fx = Math.floorDiv(f.state.x(), CloudMap.CELL) - SIZE / 2, fz = Math.floorDiv(f.state.z(), CloudMap.CELL) - SIZE / 2;
        current.bind();
        map.use().texture("OldMap", oldMap).texture("NewMap", newMap).texture("BaseTex", f.baseTexture).texture("RainTex", f.rain == null ? 0 : f.rain.texture).texture("FogTex", f.fog == null ? 0 : f.fog.texture)
                .set("Morph", f.morph).set("RefY", (float) refY).set("FirstColumn", Math.floorMod(fx, SIZE), Math.floorMod(fz, SIZE))
                .set("BaseAt", (float) (((fx + 0.5) * CloudMap.CELL + f.offsetX - f.base.originX()) / CloudField.STEP),
                        (float) (((fz + 0.5) * CloudMap.CELL + f.offsetZ - f.base.originZ()) / CloudField.STEP))
                .draw();
        return refY;
    }

    static int map() {
        return current.textures[0];
    }

    /** The game's depth before water and glass, as of this frame's {@link #mapNow}. */
    static int solidDepth() {
        return solid.getDepthTextureId();
    }

    /** Marches the clouds into their picture. Leaves the framebuffer {@code outer} bound. */
    static void paint(Frame f, Light real, int outer) throws IOException {
        RenderTarget screen = screenSource.get();
        CloudConfig.Quality q = quality.get();
        int program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        if (march == null) {
            coarse = new CloudProgram("coarse");
            march = new CloudProgram("march");
        }
        if (squares == null) {
            squares = new Target(COARSE, COARSE, GL11.GL_NEAREST, GL30.GL_RG32F);
        }
        scale = q == CloudConfig.Quality.MEDIUM && (tune() & 16) == 0 ? 2 : q.scale;
        int w = (screen.width + scale - 1) / scale, h = (screen.height + scale - 1) / scale;
        if (picture == null || picture.width != w || picture.height != h) {
            if (picture != null) picture.delete();
            picture = new Target(w, h, GL11.GL_NEAREST, GL30.GL_RGBA16F, GL30.GL_RG32F, GL30.GL_RGBA16F);
        }
        double refY = mapNow(f);
        squares.bind();
        coarse.use().texture("Map", current.textures[0]).draw();

        // For a pack the picture holds sunlight and sky light apart, and the pack says what colours they have.
        Light l = f.pack ? PLAIN : real;
        float[] fog = RenderSystem.getShaderFogColor();
        picture.bind();
        float top = -1e9f;
        if (f.rain != null) for (float y : f.base.heights()) top = Math.max(top, y);
        double[] slant = f.rain == null ? new double[2] : f.rain.slant;
        march.use().texture("Rain", current.textures[1]).set("RainSteps", f.rain == null ? 0 : q.rainSteps).set("RainTop", (float) (top + 60 - refY))
                .set("Slant", (float) slant[0], (float) slant[1]).set("Fallen", f.rain == null ? 0 : (float) (f.rain.seconds * RAIN_SPEED % 1));
        march.set("Glows", f.glow == null ? 0 : f.glow.count);
        if (f.glow != null) for (int i = 0; i < f.glow.count; i++)
            march.set("GlowPlace[" + i + "]", f.glow.places[i * 4], f.glow.places[i * 4 + 1], f.glow.places[i * 4 + 2], f.glow.places[i * 4 + 3]).set("GlowBright[" + i + "]", f.glow.bright[i]);
        march.set("Bow", f.rain == null || f.pack ? 0 : f.rain.bow).set("BowAt", Rainbow.VIOLET, Rainbow.RED, Rainbow.RED_2, Rainbow.VIOLET_2);
        march.set("Open", PrecipLook.outdoors(f.open), PrecipLook.clearRoom(f.open));
        march.texture("Fog", current.textures[2]).set("FogSteps", f.fog == null ? 0 : q.rainSteps).set("FogTop", f.fog == null ? 0 : (float) (f.fog.top - refY)).set("Drift", f.fog == null ? 0 : (float) (f.fog.seconds / 500 % 1));
        march.texture("Map", current.textures[0]).texture("Coarse", squares.textures[0]).texture("SceneDepth", solid.getDepthTextureId())
                .texture("DhDepthTex", DhClouds.texture()).texture3D("Noise", noise)
                .set("GameDepth", GAME).set("DhDepth", DhClouds.terms()).set("FromClip", FROM_CLIP).set("ClipW", CLIP_W)
                .set("Camera", wrap(f.camera.x - f.offsetX), (float) (f.camera.y - refY), wrap(f.camera.z - f.offsetZ))
                .set("Range", Math.min(f.range, CloudMap.SPAN / 2f - 200)).set("Scale", scale).set("Steps", q.steps).set("LightSteps", q.lightSteps).set("Tune", tune())
                .set("LightDir", real.dir).set("LightColor", l.color).set("SkyColor", l.sky).set("HazeColor", fog[0], fog[1], fog[2]).set("Pack", f.pack ? 1 : 0)
                .draw();
        end(program, outer, screen);
    }

    /** Tells a program what {@link #view} worked out. */
    static CloudProgram place(CloudProgram p) {
        return p.set("GameDepth", GAME).set("FromClip", FROM_CLIP).set("ClipW", CLIP_W);
    }

    static float wrap(double v) {
        return (float) (v - Math.floor(v / CloudMap.SPAN) * CloudMap.SPAN);
    }

    /** Part 1 before water and glass, part 2 after. Draws into the framebuffer that is bound. */
    static void compose(int part) {
        RenderTarget screen = screenSource.get();
        if (solid.width != screen.width || solid.height != screen.height) return;
        int program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM), outer = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        if (part == 2) {
            all = copyDepth(all, screen);
            GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, outer);
            GlStateManager._viewport(0, 0, screen.width, screen.height);
        }
        begin();
        RenderSystem.enableBlend();
        RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA, GlStateManager.SourceFactor.ZERO, GlStateManager.DestFactor.ONE);
        compose.use().texture("Cloud", picture.textures[0]).texture("Place", picture.textures[1]).texture("Rain", picture.textures[2]).texture("SceneDepth", solid.getDepthTextureId())
                .texture("NowDepth", (part == 2 ? all : solid).getDepthTextureId()).texture("DhDepthTex", DhClouds.texture())
                .set("GameDepth", GAME).set("DhDepth", DhClouds.terms()).set("FromClip", FROM_CLIP).set("ClipW", CLIP_W)
                .set("Scale", scale).set("Part", part).draw();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
        end(program, outer, screen);
    }

    /** Everything in one go, coloured by the pack: see {@link PackClouds}. Draws into the framebuffer that is bound. */
    static void composeIntoPack(int lit, int shaded, RenderTarget blocky, float inside, float insideShade) {
        RenderTarget screen = screenSource.get();
        if (solid.width != screen.width || solid.height != screen.height) return;
        int outer = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        all = copyDepth(all, screen);
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, outer);
        GlStateManager._viewport(0, 0, screen.width, screen.height);
        begin();
        // Past the game's own bookkeeping: a pack's program may have changed these.
        GL11.glColorMask(true, true, true, true);
        GL11.glEnable(GL11.GL_BLEND);
        RenderSystem.enableBlend();
        RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA, GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
        compose.use().texture("Cloud", blocky == null ? picture.textures[0] : blocky.getColorTextureId())
                .texture("Place", blocky == null ? picture.textures[1] : blocky.getDepthTextureId()).texture("Rain", blocky == null ? picture.textures[2] : 0).texture("SceneDepth", solid.getDepthTextureId())
                .texture("NowDepth", all.getDepthTextureId()).texture("DhDepthTex", DhClouds.texture()).texture("Lit", lit).texture("Shaded", shaded)
                .set("GameDepth", GAME).set("DhDepth", DhClouds.terms()).set("FromClip", FROM_CLIP).set("ClipW", CLIP_W)
                .set("Scale", scale).set("Part", 0).set("Blocky", blocky == null ? 0 : 1).set("Inside", inside, insideShade).draw();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
        GlStateManager._glBindVertexArray(0);
    }

    /** Ready for full-screen passes. */
    static void begin() {
        BufferUploader.reset();
        if (vao == 0) vao = GlStateManager._glGenVertexArrays();
        GlStateManager._glBindVertexArray(vao);
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
    }

    private static void end(int program, int outer, RenderTarget screen) {
        GL20.glUseProgram(program);
        GlStateManager._glBindVertexArray(0);
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, outer);
        GlStateManager._viewport(0, 0, screen.width, screen.height);
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
    }

    private static RenderTarget now;

    /**
     * A copy of the depth of everything drawn so far, water too, for a pass that fades where it meets something: the
     * depth it is tested against can't be read as well. {@code terms} gets how to read it, see {@link CloudLayer#depthTerms}.
     */
    public static int depthNow(Matrix4f projection, float[] terms) {
        int outer = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        now = copyDepth(now, screenSource.get());
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, outer);
        CloudLayer.depthTerms(projection, terms);
        return now.getDepthTextureId();
    }

    static RenderTarget copyDepth(RenderTarget to, RenderTarget screen) {
        if (to == null) to = new TextureTarget(screen.width, screen.height, true, Minecraft.ON_OSX);
        if (screen.isStencilEnabled() && !to.isStencilEnabled()) to.enableStencil();
        if (to.width != screen.width || to.height != screen.height) to.resize(screen.width, screen.height, Minecraft.ON_OSX);
        to.copyDepthFrom(screen);
        return to;
    }

    /** Where the light comes from, its colour, and the light of the sky. */
    public record Light(float[] dir, float[] color, float[] sky) {}

    private static final Light PLAIN = new Light(null, new float[] {1, 0, 0}, new float[] {0, 1, 0});

    public static Light light(ClientLevel level, float partial) {
        return light(level.getTimeOfDay(partial), level.getMoonBrightness());
    }

    /** @param time time of day, 0..1 from noon */
    static Light light(float time, float moon) {
        float angle = time * Mth.TWO_PI, up = Mth.cos(angle), east = -Mth.sin(angle);
        float day = step(-0.18f, 0.22f, up), high = step(0.02f, 0.45f, up), glow = step(-0.22f, 0, up) * (1 - step(0.05f, 0.4f, up));
        // Below the horizon the sun still lights clouds for a while; then the moon takes over while both are faint.
        boolean sun = up > -0.16f;
        float strength = sun ? step(-0.16f, 0.08f, up) : 0.13f * step(0.16f, 0.35f, -up) * (0.35f + 0.65f * moon);
        float y = Math.max(0.1f, Math.abs(up)), x = sun ? east : -east, len = Mth.sqrt(x * x + y * y);
        float[] color = sun ? new float[] {1.25f * strength, Mth.lerp(high, 0.52f, 1.2f) * strength, Mth.lerp(high, 0.25f, 1.12f) * strength}
                : new float[] {0.75f * strength, 0.9f * strength, 1.3f * strength};
        float[] sky = {0.016f + 0.5f * day + 0.1f * glow, 0.022f + 0.6f * day - 0.06f * glow, 0.045f + 0.76f * day - 0.1f * glow};
        return new Light(new float[] {x / len, y / len, 0}, color, sky);
    }

    private static float step(float from, float to, float v) {
        float t = Mth.clamp((v - from) / (to - from), 0, 1);
        return t * t * (3 - 2 * t);
    }
}
