package com.earthterrain.weather.client;

import com.earthterrain.hazard.core.StormLight;
import com.earthterrain.volcano.core.Plume;
import com.earthterrain.weather.core.BlownFlakes;
import com.earthterrain.weather.core.CloudBase;
import com.earthterrain.weather.core.CloudField;
import com.earthterrain.weather.core.CloudMap;
import com.earthterrain.weather.core.CloudMesher;
import com.earthterrain.weather.core.CloudNoise;
import com.earthterrain.weather.core.FogMap;
import com.earthterrain.weather.core.Gusts;
import com.earthterrain.weather.core.PrecipLook;
import com.earthterrain.weather.core.CloudShape;
import com.earthterrain.weather.core.RainMap;
import com.earthterrain.weather.core.RainStreaks;
import com.earthterrain.weather.core.Rainbow;
import com.earthterrain.weather.core.SkyRing;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.FileNotFoundException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.imageio.ImageIO;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.lwjgl.BufferUtils;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL33;

/**
 * Pictures of the weather without the game: our own cloud code and shaders, in a hidden window, over a made-up land.
 * {@code python tools/testq.py tool runWeatherView --args="--views storm,under --tag before --out build/weatherview"}.
 * each view. {@code --off rain} leaves the rain veils out, {@code smoke} the soft edges of the smoke. What a shader pack makes of the picture can't be seen here.
 */
public final class WeatherView {
    /** time: 0 noon, 0.25 sunset, 0.5 midnight, 0.77 dawn. yaw: 0 looks to +x (east), up positive pitch; degrees. */
    private record View(String name, double x, double y, double z, float yaw, float pitch, float time, boolean snow) {}

    /** The storm stands over (STORM_X, 0). The deck is at Y 330. */
    static final int STORM_X = 2000;
    private static final List<View> VIEWS = List.of(
            new View("storm", 0, 82, 0, 0, 9, 0.03f, false),
            new View("under", STORM_X, 170, 0, 180, 5, 0.03f, false),
            new View("edge", STORM_X - 700, 130, -150, 90, 6, 0.03f, false),
            new View("above", 0, 900, 0, 0, -12, 0.03f, false),
            new View("dawn", 0, 82, 0, 0, 9, 0.77f, false),
            new View("night", 0, 82, 0, 0, 9, 0.45f, false),
            new View("plain", -2500, 290, 1500, 180, -9, 0.06f, false),
            new View("lowsun", -2500, 290, 1500, 180, -9, 0.17f, false),
            new View("stormland", 300, 300, 0, 0, -9, 0.06f, false),
            new View("deck", 0, 300, 0, 0, -12, 0.03f, false),
            new View("roof", -3100, 240, 1500, 180, -70, 0.03f, false),
            new View("mix", 300, 300, 0, 0, -9, 0.06f, false),
            new View("smoke", 0, 82, 0, 0, 2, 0.03f, false),
            new View("glow", 0, 82, 0, 0, 9, 0.45f, false),
            new View("glowday", 0, 82, 0, 0, 9, 0.03f, false),
            new View("glowdusk", 0, 82, 0, 0, 9, 0.26f, false),
            new View("glownear", STORM_X - 700, 130, -150, 0, 25, 0.45f, false),
            new View("fogsummit", 0, 235, 0, 0, -6, 0.77f, false),
            new View("fogday", 0, 235, 0, 60, -6, 0.86f, false),
            new View("fogvalley", 0, 82, 0, 0, 4, 0.77f, false),
            new View("sides", 700, 100, 300, -80, 14, 0.06f, false),
            new View("bow", 350, 82, 250, 0, 13, 0.19f, false),
            new View("rainnear", STORM_X - 500, 82, 0, 0, 4, 0.03f, false),
            new View("blizzard", 0, 82, 0, 90, -4, 0.03f, true),
            new View("lull", 0, 82, 0, 90, -4, 0.03f, true),
            new View("snow", 0, 82, 0, 0, 9, 0.03f, true));

    private WeatherView() {}

    public static void main(String[] args) throws Exception {
        String views = "all", tag = "", out = "build/weatherview", size = "1280x720", off = "", quality = "MEDIUM";
        for (int i = 0; i + 1 < args.length; i += 2) switch (args[i]) {
            case "--views" -> views = args[i + 1];
            case "--tag" -> tag = "-" + args[i + 1];
            case "--out" -> out = args[i + 1];
            case "--size" -> size = args[i + 1];
            case "--off" -> off = args[i + 1];
            case "--quality" -> quality = args[i + 1];
            default -> throw new IllegalArgumentException(args[i]);
        }
        int w = Integer.parseInt(size.split("x")[0]), h = Integer.parseInt(size.split("x")[1]);
        window();
        CloudProgram.files = f -> {
            // The scene is ours, everything else is what the mod ships.
            var in = WeatherView.class.getResourceAsStream(f.contains("weatherview") ? f.substring(f.indexOf("weatherview") - 1) : "/assets/earth_terrain/" + f);
            if (in == null) throw new FileNotFoundException(f);
            return in;
        };
        TextureTarget screen = new TextureTarget(w, h, true, false);
        VolumetricClouds.screenSource = () -> screen;
        CloudConfig.Quality q = CloudConfig.Quality.valueOf(quality);
        VolumetricClouds.quality = () -> q;
        CloudProgram scene = new CloudProgram("clouds/screen", "/weatherview/scene");
        scene.use().set("Sight", 1e9f);
        VolumetricClouds.uploadNoise(CloudNoise.make());
        new File(out).mkdirs();
        List<String> known = new ArrayList<>();
        for (View v : VIEWS) {
            known.add(v.name);
            if (!views.equals("all") && !Arrays.asList(views.split(",")).contains(v.name)) continue;
            float ms = draw(v, screen, scene, off);
            File file = new File(out, v.name + tag + ".png");
            ImageIO.write(read(screen), "png", file);
            System.out.printf("%s: %.2f ms GPU for the clouds and weather at %dx%d %s, %s%n", v.name, ms, w, h, quality, file);
        }
        for (String s : views.split(",")) if (!s.equals("all") && !known.contains(s)) throw new IllegalArgumentException("no view " + s + ", only " + known);
        System.out.println("on " + GL11.glGetString(GL11.GL_RENDERER));
        GLFW.glfwTerminate();
    }

    private static void window() {
        if (!GLFW.glfwInit()) throw new IllegalStateException("no window system");
        GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE, GLFW.GLFW_FALSE);
        GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR, 3);
        GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR, 3);
        GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_PROFILE, GLFW.GLFW_OPENGL_CORE_PROFILE);
        long window = GLFW.glfwCreateWindow(64, 64, "WeatherView", 0, 0);
        if (window == 0) throw new IllegalStateException("no OpenGL 3.3");
        GLFW.glfwMakeContextCurrent(window);
        GL.createCapabilities();
        RenderSystem.initRenderThread();
    }

    /** A storm of about 700 blocks over (STORM_X, 0), a shower to its left, fair clouds elsewhere. */
    static CloudField weather(double x, double z, boolean snow, boolean fog) {
        int n = CloudField.SIZE, c = n * n, step = CloudField.STEP;
        int ox = (Math.floorDiv((int) x, step) - n / 2) * step, oz = (Math.floorDiv((int) z, step) - n / 2) * step;
        byte[] cover = new byte[c], rain = new byte[c], instab = new byte[c], base = new byte[c], sn = new byte[c], fo = new byte[c], fl = new byte[c];
        for (int j = 0; j < n; j++) for (int i = 0; i < n; i++) {
            double wx = ox + i * step, wz = oz + j * step;
            double storm = bump(Math.hypot(wx - STORM_X, wz) / 1100), shower = bump(Math.hypot(wx - 1700, wz + 1700) / 700);
            int k = j * n + i;
            fl[k] = (byte) 9; // Y 72
            if (fog) {
                storm = shower = 0;
                fo[k] = part(0.95 * bump(Math.hypot(wx - 600, wz) / 4200));
            }
            cover[k] = part((fog ? 0.2 : 0.42) + 0.6 * Math.max(Math.sqrt(storm), shower));
            rain[k] = part((1.7 * storm + 0.45 * shower) / 2);
            instab[k] = part((snow ? 2 : 4 + 12 * storm) / 20);
            base[k] = (byte) 41;
            sn[k] = (byte) (snow ? 255 : 0);
        }
        return new CloudField(ox, oz, 0.9f, 0.5f, cover, rain, instab, base, sn, fo, fl);
    }

    private static double bump(double r) {
        return r >= 1 ? 0 : Math.pow(1 - r * r, 1.5);
    }

    private static byte part(double v) {
        return (byte) Math.round(255 * Math.max(0, Math.min(1, v)));
    }

    /** One finished picture in {@code screen}; returns the middle GPU time of 41 frames in ms. */
    private static float draw(View v, TextureTarget screen, CloudProgram scene, String off) throws Exception {
        CloudField field = weather(v.x, v.z, v.snow, v.name.startsWith("fog"));
        // Few clouds, far from the storm.
        if (v.name.equals("plain") || v.name.equals("lowsun")) Arrays.fill(field.cover, part(0.3));
        if (v.name.equals("deck")) {
            Arrays.fill(field.cover, (byte) 255);
            Arrays.fill(field.rain, (byte) 0);
            Arrays.fill(field.instab, (byte) 50);
        }
        // The storm with everything at once: veils, a glow, shadows, and fog on the left.
        if (v.name.equals("mix")) for (int k = 0, n = CloudField.SIZE; k < n * n; k++)
            field.fog[k] = part(0.9 * bump(Math.hypot(field.originX + k % n * CloudField.STEP - 1500, field.originZ + k / n * CloudField.STEP + 1500) / 1600));
        int cover = v.name.equals("roof") ? halfRoof(v) : 0;
        CloudShadows.Look look = new CloudShadows.Look(cover, new float[] {1e6f, 2e6f}, 0);
        List<Float> shadowTimes = new ArrayList<>();
        String changed = "";
        CloudMesher.State state = new CloudMesher.State(field, (int) v.x, (int) v.z, 0, 0);
        short[] map = new short[CloudMap.SIZE * CloudMap.SIZE * 4];
        CloudMap.fill(state, map);
        VolumetricClouds.uploadMap(map, true);
        CloudBase base = new CloudBase();
        base.follow(field, 0);
        int baseTexture = CloudLayer.uploadBase(base, 0);

        RainMap rain = new RainMap();
        rain.follow(field, 0);
        int rainTexture = CloudLayer.uploadNodes(rain.texels(), 0);
        FogMap fog = new FogMap();
        fog.follow(field, 0);
        int fogTexture = CloudLayer.uploadNodes(fog.texels(), 0);
        VolumetricClouds.Light light = VolumetricClouds.light(v.time, 1);
        float[] sky = light.sky(), haze = new float[3], top = new float[3];
        for (int i = 0; i < 3; i++) {
            haze[i] = Math.min(1, sky[i] * new float[] {1.35f, 1.25f, 0.98f}[i] + (v.time > 0.6f ? light.color()[i] * 0.25f : 0));
            top[i] = sky[i] * new float[] {0.75f, 0.95f, 1.15f}[i];
        }
        RenderSystem.setShaderFogColor(haze[0], haze[1], haze[2]);
        Matrix4f projection = new Matrix4f().perspective((float) Math.toRadians(70), screen.width / (float) screen.height, 0.05f, 8000);
        double yaw = Math.toRadians(v.yaw), pitch = Math.toRadians(v.pitch);
        Matrix4f view = new Matrix4f().lookAt(0, 0, 0, (float) (Math.cos(yaw) * Math.cos(pitch)), (float) Math.sin(pitch), (float) (Math.sin(yaw) * Math.cos(pitch)), 0, 1, 0);
        Matrix4f toClip = new Matrix4f(projection).mul(view), fromClip = toClip.invert(new Matrix4f());
        VolumetricClouds.Frame frame = new VolumetricClouds.Frame(view, projection, new Vec3(v.x, v.y, v.z), 0, 0, state, 1, base, baseTexture, 4096, false,
                off.contains("rain") ? null : new VolumetricClouds.Rain(rainTexture, PrecipLook.slant(field.windU, field.windV, false), 5, off.contains("bow") ? 0 : Rainbow.strength(Math.cos(v.time * 2 * Math.PI))),
                !v.name.startsWith("glow") && !v.name.equals("mix") || off.contains("glow") ? null : glow(v),
                off.contains("fog") || fog.highest() < -1e6f ? null : new VolumetricClouds.Fog(fogTexture, fog.highest(), 5), 1);

        int query = GL15.glGenQueries();
        List<Float> times = new ArrayList<>();
        for (int f = 0; f < 41; f++) {
            screen.bindWrite(true);
            land(scene, 0, v, toClip, fromClip, light, haze, top);
            CloudShape.Weather here = new CloudShape.Weather();
            field.at(v.x, v.z, here);
            float storm = SkyTint.storm((float) here.instab, (float) here.rain), grey = SkyTint.overcast((float) here.cover, storm);
            SkyRing ring = new SkyRing();
            if (off.contains("sides")) ring.even(grey, storm);
            else ring.follow(field, v.x, v.z, 0, SkyOverlay.LOOK);
            if (grey > 0 || !off.contains("sides")) SkyOverlay.paint(view, projection, ring, grey, storm, light.sky());
            land(scene, 2, v, toClip, fromClip, light, haze, top); // the sky was drawn over it
            GL11.glFinish();
            GL15.glBeginQuery(GL33.GL_TIME_ELAPSED, query);
            VolumetricClouds.paint(frame, light, screen.frameBufferId);
            GL15.glEndQuery(GL33.GL_TIME_ELAPSED);
            float ms = GL33.glGetQueryObjecti64(query, GL15.GL_QUERY_RESULT) / 1e6f, shade = 0;
            boolean shadows = false;
            if (!off.contains("shadows")) {
                BufferedImage before = f == 40 ? read(screen) : null;
                GL15.glBeginQuery(GL33.GL_TIME_ELAPSED, query);
                shadows = CloudShadows.prepare(frame, light, look, VolumetricClouds.quality.get() == CloudConfig.Quality.LOW ? 256 : 512);
                if (shadows) CloudShadows.land(false);
                GL15.glEndQuery(GL33.GL_TIME_ELAPSED);
                shade = GL33.glGetQueryObjecti64(query, GL15.GL_QUERY_RESULT) / 1e6f;
                if (before != null) changed = compare(before, read(screen));
            }
            GL15.glBeginQuery(GL33.GL_TIME_ELAPSED, query);
            GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, screen.frameBufferId);
            VolumetricClouds.compose(1);
            GL15.glEndQuery(GL33.GL_TIME_ELAPSED);
            ms += GL33.glGetQueryObjecti64(query, GL15.GL_QUERY_RESULT) / 1e6f;
            land(scene, 1, v, toClip, fromClip, light, haze, top);
            if (shadows && VolumetricClouds.quality.get() != CloudConfig.Quality.LOW) {
                GL15.glBeginQuery(GL33.GL_TIME_ELAPSED, query);
                CloudShadows.land(true);
                GL15.glEndQuery(GL33.GL_TIME_ELAPSED);
                shade += GL33.glGetQueryObjecti64(query, GL15.GL_QUERY_RESULT) / 1e6f;
            }
            shadowTimes.add(shade);
            GL15.glBeginQuery(GL33.GL_TIME_ELAPSED, query);
            VolumetricClouds.compose(2);
            GL15.glEndQuery(GL33.GL_TIME_ELAPSED);
            if (v.name.equals("rainnear")) near(v, field, view, projection, screen, light, !off.contains("near"));
            if (v.name.equals("blizzard") || v.name.equals("lull")) flakes(scene, v, view, projection, toClip, fromClip, light, top, screen, !off.contains("near"));
            if (v.name.equals("smoke")) smoke(view, projection, screen, !off.contains("smoke"));
            times.add(ms + GL33.glGetQueryObjecti64(query, GL15.GL_QUERY_RESULT) / 1e6f);
        }
        GlStateManager._deleteTexture(baseTexture);
        GlStateManager._deleteTexture(rainTexture);
        GlStateManager._deleteTexture(fogTexture);
        int error = GL11.glGetError();
        if (error != 0) throw new IllegalStateException("OpenGL error " + error);
        shadowTimes.sort(null);
        if (!off.contains("shadows")) System.out.printf("%s: shadows %.3f ms GPU more; land %s%n", v.name, shadowTimes.get(20), changed);
        if (cover != 0) GlStateManager._deleteTexture(cover);
        if (flakeMs > 0) System.out.printf("%s: flakes %.2f ms processor%n", v.name, flakeMs);
        flakeMs = 0;
        times.sort(null);
        // Another program on the GPU makes single frames ~43 ms longer; the fastest ones show what ours cost.
        System.out.printf("%s: clouds and weather, fastest tenth %.2f ms GPU, middle %.2f%n", v.name, times.get(4), times.get(20));
        return times.get(20);
    }

    /** Everything on the left of the view is under a high roof, everything on the right in the open. */
    private static int halfRoof(View v) {
        var h = BufferUtils.createFloatBuffer(256 * 256);
        for (int z = 0; z < 256; z++) for (int x = 0; x < 256; x++) h.put(Math.floorMod(z - (int) v.z + 128, 256) >= 128 ? 300 : -1e4f);
        int t = GlStateManager._genTexture();
        GlStateManager._bindTexture(t);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_R32F, 256, 256, 0, GL11.GL_RED, GL11.GL_FLOAT, h.flip());
        return t;
    }

    /** How much brighter the lower half of the picture got, left and right of the middle: least, mean and most of its pixels. */
    private static String compare(BufferedImage a, BufferedImage b) {
        StringBuilder s = new StringBuilder();
        for (int side = 0; side < 2; side++) {
            double least = 9, most = 0, sum = 0;
            int n = 0, w = a.getWidth() / 2;
            for (int y = a.getHeight() * 3 / 5; y < a.getHeight(); y++) for (int x = side * w; x < (side + 1) * w; x++) {
                double f = (b.getRGB(x, y) >> 8 & 255) / (double) Math.max(1, a.getRGB(x, y) >> 8 & 255);
                least = Math.min(least, f);
                most = Math.max(most, f);
                sum += f;
                n++;
            }
            s.append(String.format("%s x%.2f (%.2f to %.2f) ", side == 0 ? "left" : "right", sum / n, least, most));
        }
        return s.toString();
    }

    private static void land(CloudProgram scene, int water, View v, Matrix4f toClip, Matrix4f fromClip, VolumetricClouds.Light light, float[] haze, float[] top) {
        VolumetricClouds.begin();
        RenderSystem.enableDepthTest();
        RenderSystem.depthFunc(water == 1 ? GL11.GL_LEQUAL : GL11.GL_ALWAYS);
        RenderSystem.depthMask(true);
        if (water == 1) {
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
        } else RenderSystem.disableBlend();
        scene.use().set("ToClip", toClip).set("FromClip", fromClip).set("Eye", (float) v.x, (float) v.y, (float) v.z).set("LightDir", light.dir())
                .set("LightColor", light.color()).set("SkyColor", light.sky()).set("HazeColor", haze).set("TopColor", top).set("Snow", v.snow ? 1f : 0f)
                .set("Water", water).draw();
        RenderSystem.disableBlend();
        RenderSystem.depthFunc(GL11.GL_LEQUAL);
    }

    private static CloudProgram quads;
    private static int streaks, dot;
    /** The game's fog for near things: blocks of sight, and its colour. */
    private static float sight = 1e9f;
    private static float[] fogTint = new float[3];

    /** A blizzard at full strength in a gust, or in a lull: the land again in the game's short fog, and the flying snow. */
    private static void flakes(CloudProgram scene, View v, Matrix4f view, Matrix4f projection, Matrix4f toClip, Matrix4f fromClip, VolumetricClouds.Light light, float[] top, TextureTarget screen,
                               boolean ours) throws Exception {
        if (dot == 0) {
            BufferedImage img = ImageIO.read(WeatherView.class.getResourceAsStream("/assets/earth_terrain/textures/particle/soft_dot.png"));
            int[] p = img.getRGB(0, 0, 16, 16, null, 0, 16); // white: the order of the colours does not matter
            dot = texture(16, 16, p, org.lwjgl.opengl.GL12.GL_CLAMP_TO_EDGE);
        }
        double gust = v.name.equals("lull") ? 0.6 : 1.3;
        fogTint = new float[] {0.68f, 0.70f, 0.74f};
        sight = (float) (24 * BlownFlakes.sight(gust));
        screen.bindWrite(true);
        scene.use().set("Sight", sight);
        land(scene, 0, v, toClip, fromClip, light, fogTint, fogTint);
        scene.use().set("Sight", 1e9f);
        if (ours) {
            float[] q = new float[BlownFlakes.MOST * 20], a = new float[BlownFlakes.MOST];
            Gusts g = new Gusts();
            long t = System.nanoTime();
            int n = BlownFlakes.fill(q, a, BlownFlakes.count(1), v.x, v.y, v.z, 40, 30, 20, 17 * gust, -9 * gust, g, 0, (x, y, z) -> true);
            flakeMs = (System.nanoTime() - t) / 1e6;
            quads(Arrays.copyOf(q, n * 20), a, dot, BlownFlakes.tint(fogTint), view, projection, screen);
        }
        sight = 1e9f;
    }

    private static double flakeMs;

    /** Quads of x, y, z, u, v from the eye, as the game's particle shader would draw them (without its fog). */
    private static void quads(float[] q, float[] alpha, int texture, float[] tint, Matrix4f view, Matrix4f projection, TextureTarget screen) throws Exception {
        if (quads == null) quads = new CloudProgram("/weatherview/quads", "/weatherview/quads", "Position", "UV0", "Color");
        screen.bindWrite(true);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        try (ByteBufferBuilder mem = new ByteBufferBuilder(1 << 20); VertexBuffer buffer = new VertexBuffer(VertexBuffer.Usage.STATIC)) {
            BufferBuilder b = new BufferBuilder(mem, VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            for (int i = 0; i < q.length; i += 5) b.addVertex(q[i], q[i + 1], q[i + 2]).setUv(q[i + 3], q[i + 4]).setColor(tint[0], tint[1], tint[2], alpha[i / 20]);
            buffer.bind();
            buffer.upload(b.buildOrThrow());
            quads.use().set("HazeColor", fogTint).set("Sight", sight).texture("Tex", texture).set("ToClip", new Matrix4f(projection).mul(view));
            buffer.draw();
        }
        RenderSystem.disableBlend();
        RenderSystem.depthMask(true);
    }

    private static int texture(int w, int h, int[] pixels, int wrap) {
        int t = GlStateManager._genTexture();
        GlStateManager._bindTexture(t);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, wrap);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, wrap);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, w, h, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, BufferUtils.createIntBuffer(pixels.length).put(pixels).flip());
        return t;
    }

    /** The columns of rain round the eye, as SimPrecipRenderer builds them. Without {@code ours} nothing: the game's own picture is not at hand here. */
    private static void near(View v, CloudField field, Matrix4f view, Matrix4f projection, TextureTarget screen, VolumetricClouds.Light light, boolean ours) throws Exception {
        if (!ours) return;
        if (streaks == 0) streaks = texture(RainStreaks.WIDTH, RainStreaks.HEIGHT, RainStreaks.picture(), GL11.GL_REPEAT);
        CloudShape.Weather here = new CloudShape.Weather();
        field.at(v.x, v.z, here);
        float storm = SkyTint.storm((float) here.instab, (float) here.rain);
        double[] slant = PrecipLook.slant(field.windU, field.windV, false);
        java.util.Random r = new java.util.Random(3);
        int l = 13, n = 0;
        float[] q = new float[(2 * l + 1) * (2 * l + 1) * 20], a = new float[q.length / 20], sheet = new float[20];
        for (int j = -l; j <= l; j++) for (int i = -l; i <= l; i++) {
            double d = Math.hypot(i, j);
            if (d == 0) continue;
            RainStreaks.sheet(sheet, i, j, -j / d * 0.5, i / d * 0.5, l, -12, slant, r.nextFloat(), 0, 6.25f);
            float shift = r.nextFloat();
            for (int k = 0; k < 4; k++) sheet[k * 5 + 4] += shift;
            System.arraycopy(sheet, 0, q, n * 20, 20);
            float f = (float) d / l;
            a[n++] = Math.max(0, Math.min(1, ((1 - f * f) * 0.5f + 0.5f) * 0.8f * RainStreaks.close(d) * PrecipLook.alpha(1, (float) here.rain, storm)));
        }
        float[] tint = RainStreaks.tint(SkyTint.grey(light.sky(), storm), storm);
        quads(q, a, streaks, tint, view, projection, screen);
    }

    private static CloudProgram smoke;

    /** Three volcano puffs that stand in the lake and the hills, through the real shader. */
    private static void smoke(Matrix4f view, Matrix4f projection, TextureTarget screen, boolean soft) throws Exception {
        if (smoke == null) {
            smoke = new CloudProgram("core/volcano_smoke", "core/volcano_smoke", "Position", "UV0", "Color", "UV2");
            int size = 64;
            int[] grey = Plume.picture(size);
            var bytes = BufferUtils.createIntBuffer(grey.length).put(grey).flip();
            puff = GlStateManager._genTexture();
            GlStateManager._bindTexture(puff);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, size, size, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, bytes);
        }
        float[] terms = {0, 1e9f};
        screen.bindWrite(true);
        int behind = VolumetricClouds.depthNow(projection, terms);
        if (!soft) terms = new float[] {0, 1e9f};
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        try (ByteBufferBuilder mem = new ByteBufferBuilder(4096); VertexBuffer buffer = new VertexBuffer(VertexBuffer.Usage.STATIC)) {
            BufferBuilder b = new BufferBuilder(mem, VertexFormat.Mode.QUADS, DefaultVertexFormat.PARTICLE);
            for (float[] p : new float[][] {{900, 40, -250, 120}, {620, 10, 60, 70}, {500, -5, 230, 50}}) for (int k = 0; k < 4; k++) {
                float u = k == 1 || k == 2 ? 1 : 0, w = k >= 2 ? 1 : 0;
                b.addVertex(p[0], p[1] + (1 - 2 * w) * p[3], p[2] + (2 * u - 1) * p[3]).setUv(u, w).setColor(0.35f, 0.33f, 0.32f, 1f).setUv2(8000, 0);
            }
            buffer.bind();
            buffer.upload(b.buildOrThrow());
            smoke.use().texture("PuffTex", puff).texture("DhDepthTex", 0).texture("NowDepth", behind).set("GameDepth", terms).set("ModelViewMat", view)
                    .set("ProjMat", projection).set("DhDepth", 0, 0, 0, 0).set("ScreenSize", (float) screen.width, (float) screen.height);
            buffer.draw();
        }
        RenderSystem.disableBlend();
        RenderSystem.depthMask(true);
    }

    private static int puff;

    /** A series at its brightest, in the middle of the storm. */
    private static VolumetricClouds.Glow glow(View v) {
        float x = (float) (STORM_X - 150 - v.x), y = (float) (330 + 220 - v.y), z = (float) (-80 - v.z);
        float near = 1 - (float) StormLight.forward(Math.hypot(x, z));
        return new VolumetricClouds.Glow(1, new float[] {x * near, y, z * near, 450}, new float[] {(float) (StormFlashes.FULL * StormLight.dim(Math.hypot(x, z)))});
    }

    private static BufferedImage read(TextureTarget screen) {
        int w = screen.width, h = screen.height;
        var pixels = BufferUtils.createByteBuffer(w * h * 4);
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, screen.frameBufferId);
        GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 1);
        GL11.glReadPixels(0, 0, w, h, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels);
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int k = ((h - 1 - y) * w + x) * 4;
            img.setRGB(x, y, (pixels.get(k) & 255) << 16 | (pixels.get(k + 1) & 255) << 8 | pixels.get(k + 2) & 255);
        }
        return img;
    }
}
