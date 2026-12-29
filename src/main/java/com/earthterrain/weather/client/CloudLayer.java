package com.earthterrain.weather.client;

import com.earthterrain.EarthTerrain;
import com.earthterrain.weather.core.CloudBase;
import com.earthterrain.weather.core.CloudField;
import com.earthterrain.weather.core.CloudMap;
import com.earthterrain.weather.core.CloudMesher;
import com.earthterrain.weather.core.CloudNoise;
import com.earthterrain.weather.core.CloudShape;
import com.earthterrain.weather.core.FogMap;
import com.earthterrain.weather.core.PrecipLook;
import com.earthterrain.weather.core.RainMap;
import com.earthterrain.weather.core.Rainbow;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import java.io.IOException;
import java.nio.FloatBuffer;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.CustomizeGuiOverlayEvent;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL33;

/**
 * Draws the simulated clouds ({@link CloudField}) in place of vanilla's, as soft volumes ({@link VolumetricClouds}) or as
 * blocks. This class moves them with the wind, has their next shape built and draws the blocky style. For that a worker thread builds a
 * mesh every couple of seconds in pattern space, which the wind carries along. Each mesh goes from the shape the clouds
 * had to their next one, and the next mesh only takes over when it got there, so nothing on screen ever jumps. The
 * clouds are drawn into a picture of their own, with a depth buffer that reaches past the game's far plane, and then put
 * into the world. From an event, because Distant Horizons turns the vanilla cloud option off and
 * with it the hook in DimensionSpecialEffects.
 */
@EventBusSubscriber(modid = EarthTerrain.MODID, value = Dist.CLIENT)
public final class CloudLayer {
    /** Ticks a mesh takes from its old to its new shape, and the share of the way to the newest weather each takes. */
    private static final int MORPH_TICKS = 40;
    private static final float EASE = 0.35f;
    /** Blocks per tick for wind 1 (10 blocks/s), as the simulation moves its clouds. */
    private static final double DRIFT = 0.5;

    /** Brightness now and before, towards the middle of the column, height before and kind of change: see clouds.vsh. */
    private static final VertexFormat FORMAT = VertexFormat.builder().add("Position", VertexFormatElement.POSITION).add("Color", VertexFormatElement.COLOR)
            .add("UV1", VertexFormatElement.UV1).add("UV2", VertexFormatElement.UV2).build();

    private static ShaderInstance shader, ontoScreen, veilShader;
    private static ClientLevel lastLevel;
    private static CloudField target, shown;
    /** How far the wind has carried the pattern, now and a tick ago. Kept between worlds: only its changes matter. */
    private static double offsetX, offsetZ, oldX, oldZ;
    private static float windU, windV;

    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "E-rrain clouds");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });
    private static final CloudMesher MESHER = new CloudMesher();
    private static ByteBufferBuilder bytes;
    private static Future<Built> building;
    /** Set when the world changed while a mesh was being built: the mesh is thrown away. */
    private static boolean stale;
    private static VertexBuffer front, back;
    /** Top of the volumetric clouds on screen above the cloud base. */
    private static double highest;
    /** drawable: the mesh on screen isn't empty. age: ticks since it took over. */
    private static boolean drawable;
    private static int age;
    private static float range = 4096;
    /** What the mesh on screen is turning into, and the newest one asked for. */
    private static CloudMesher.State showing, next;
    private static int showingFinest = 16;
    /** The clouds on screen are the volumetric ones. */
    private static boolean showingSoft;
    private static short[] mapTexels;

    /** Height of the deck, moved a little every frame. */
    private static final CloudBase BASE = new CloudBase();
    private static final RainMap RAIN = new RainMap();
    private static final FogMap FOG = new FogMap();
    private static int rainTexture, fogTexture;
    private static final FloatBuffer BASE_BUFFER = BufferUtils.createFloatBuffer(CloudField.SIZE * CloudField.SIZE), RAIN_BUFFER = BufferUtils.createFloatBuffer(CloudField.SIZE * CloudField.SIZE * 2);
    private static int baseTexture;
    private static long lastFrame;
    private static RenderTarget picture;
    private static final float[] GAME_DEPTH = new float[2];
    private static VertexBuffer quad;
    /** The picture holds this frame's clouds. */
    private static boolean painted;
    /** The blocky style's inside-a-cloud veil strength for this frame. */
    private static float veilCloud;
    /** A shader pack is on this frame. */
    private static boolean pack;

    /** Whiteness of the view while the camera is inside a cloud, 0..1, and that cloud's brightness. */
    private static float inside, insideShade = 1, above;
    private static final CloudShape.Weather HERE = new CloudShape.Weather();
    private static final CloudShape.Column COLUMN = new CloudShape.Column();
    /** The veil: this many boxes, this many blocks apart, each hiding this share of what is behind it. */
    private static final int VEIL_SHELLS = 12, VEIL_STEP = 4;
    private static final float VEIL_ALPHA = 0.32f;
    private static VertexBuffer veil;
    private static final Matrix4f MODEL_VIEW = new Matrix4f();

    // For the F3 line: what the clouds cost.
    private static int quads;
    private static float buildMs, uploadMs, drawMs, gpuMs;
    private static int gpuQuery;

    /** A mesh for the blocky style, or a map for the volumetric one, with the noise if that is still missing. */
    private record Built(boolean soft, MeshData mesh, short[] map, byte[] noise, double highest, CloudMesher.State state, int finest, int range, float ms) {}

    private CloudLayer() {}

    public static void receive(CloudField f) {
        target = f;
    }

    /** True while these clouds stand in for vanilla's. */
    static boolean active() {
        return target != null && shader != null && CloudConfig.style() != CloudConfig.Style.OFF
                && (!ShaderPacks.inUse() || CloudConfig.oursWithShaders() && PackClouds.works());
    }

    @SubscribeEvent
    public static void registerShader(RegisterShadersEvent e) throws IOException {
        e.registerShader(load(e, "clouds", FORMAT), s -> {
            shader = s;
            VolumetricClouds.reload();
            PackClouds.reload();
            PackPaint.reload();
            CloudShadows.reload();
            SkyOverlay.reload();
        });
        e.registerShader(load(e, "clouds_onto_screen", DefaultVertexFormat.POSITION), s -> ontoScreen = s);
        e.registerShader(load(e, "clouds_veil", DefaultVertexFormat.POSITION), s -> veilShader = s);
    }

    private static ShaderInstance load(RegisterShadersEvent e, String name, VertexFormat format) throws IOException {
        return new ShaderInstance(e.getResourceProvider(), ResourceLocation.fromNamespaceAndPath(EarthTerrain.MODID, name), format);
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post e) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != lastLevel) {
            lastLevel = mc.level;
            target = shown = null;
            drawable = false;
            showing = next = null;
            BASE.reset();
            RAIN.reset();
            FOG.reset();
            stale = building != null;
            inside = 0;
        }
        if (stale && building.isDone()) dropStale();
        boolean on = mc.level != null && active();
        DhClouds.hide(on);
        // Test clients can't open F3: the same numbers go to their log.
        if (com.earthterrain.client.BackgroundClient.ENABLED && mc.level != null && mc.level.getGameTime() % 100 == 0) EarthTerrain.LOGGER.info("{} fps, {}", mc.getFps(), on ? cost() + String.format(", GPU %.3f ms, inside %.2f, cloud here Y %d-%d", gpuMs, inside, COLUMN.bottom, COLUMN.top) : "clouds off");
        if (!on) { inside = 0; return; }
        if (mc.isPaused()) return;
        if (shown == null) { windU = target.windU; windV = target.windV; }
        windU += (target.windU - windU) * 0.01f;
        windV += (target.windV - windV) * 0.01f;
        oldX = offsetX; oldZ = offsetZ;
        offsetX += windU * DRIFT;
        offsetZ += windV * DRIFT;
        age++;
        Vec3 cam = mc.gameRenderer.getMainCamera().getPosition();
        // The next mesh starts from the shape this one ends with, so it can be built while this one is still on its way.
        if (building == null && next == showing) startBuild(cam, soft() || CloudConfig.quality() != CloudConfig.Quality.LOW ? 16 : 32);
        updateInside(cam);
        float sky = mc.level.getBrightness(net.minecraft.world.level.LightLayer.SKY, net.minecraft.core.BlockPos.containing(cam)) / 15f;
        open += Mth.clamp(sky - open, -0.05f, 0.05f);
    }

    /** Sky light at the eye, 0..1, eased over a second. */
    private static float open = 1;

    /** The style to draw now: the setting, unless this computer can't do it. */
    private static boolean soft() {
        return CloudConfig.style() == CloudConfig.Style.VOLUMETRIC && VolumetricClouds.works();
    }

    private static void startBuild(Vec3 cam, int finest) {
        shown = ease(shown, target);
        double ox = offsetX, oz = offsetZ;
        int step = CloudMesher.centreStep(finest);
        int x = Math.floorDiv((int) Math.floor(cam.x - ox) + step / 2, step) * step, z = Math.floorDiv((int) Math.floor(cam.z - oz) + step / 2, step) * step;
        next = new CloudMesher.State(shown, x, z, ox, oz);
        CloudMesher.State to = next, from = showing == null || showingFinest != finest ? to : showing;
        int reach = CloudConfig.distance();
        if (soft()) {
            boolean noise = !VolumetricClouds.hasNoise();
            // Uploaded before the next build starts, so one array is enough.
            if (mapTexels == null) mapTexels = new short[CloudMap.SIZE * CloudMap.SIZE * 4];
            short[] map = mapTexels;
            building = WORKER.submit(() -> {
                long t0 = System.nanoTime();
                double highest = CloudMap.fill(to, map);
                float ms = (System.nanoTime() - t0) / 1e6f;
                return new Built(true, null, map, noise ? CloudNoise.make() : null, highest, to, finest, reach, ms);
            });
            return;
        }
        if (bytes == null) bytes = new ByteBufferBuilder(1 << 22);
        // The shadows need the map in this style too.
        if (CloudShadows.on() && mapTexels == null) mapTexels = new short[CloudMap.SIZE * CloudMap.SIZE * 4];
        short[] map = CloudShadows.on() ? mapTexels : null;
        building = WORKER.submit(() -> {
            long t0 = System.nanoTime();
            BufferBuilder b = new BufferBuilder(bytes, VertexFormat.Mode.QUADS, FORMAT);
            MESHER.build(from, to, finest, reach, (vx, vy, vz, shade, oldY, oldShade, toX, toZ, change) ->
                    b.addVertex(vx, vy, vz).setColor((int) (shade * 255), (int) (oldShade * 255), 255, 255)
                            .setUv1((int) toX, (int) toZ).setUv2((int) oldY, change));
            if (map != null) CloudMap.fill(to, map);
            return new Built(false, b.build(), map, null, 0, to, finest, reach, (System.nanoTime() - t0) / 1e6f);
        });
    }

    /** {@code from} moved part of the way to {@code to}; nodes that weren't known yet start at the new value. */
    private static CloudField ease(CloudField from, CloudField to) {
        if (from == null) return to;
        int di = (to.originX - from.originX) / CloudField.STEP, dj = (to.originZ - from.originZ) / CloudField.STEP;
        return new CloudField(to.originX, to.originZ, to.windU, to.windV, ease(from.cover, to.cover, di, dj), ease(from.rain, to.rain, di, dj),
                ease(from.instab, to.instab, di, dj), ease(from.base, to.base, di, dj), ease(from.snow, to.snow, di, dj),
                to.fog, to.floor); // these two are followed by FogMap
    }

    private static byte[] ease(byte[] from, byte[] to, int di, int dj) {
        int n = CloudField.SIZE;
        byte[] r = new byte[n * n];
        for (int j = 0; j < n; j++) for (int i = 0; i < n; i++) {
            int k = j * n + i, oi = i + di, oj = j + dj, b = to[k] & 255;
            if (oi < 0 || oj < 0 || oi >= n || oj >= n) { r[k] = (byte) b; continue; }
            int a = from[oj * n + oi] & 255;
            r[k] = (byte) (a + (int) Math.signum(b - a) * Mth.ceil(Math.abs(b - a) * EASE));
        }
        return r;
    }

    private static void updateInside(Vec3 cam) {
        float want = 0;
        if (showing == null) return;
        // The column the camera is in, as it is drawn.
        double px = (Math.floor((cam.x - offsetX) / showingFinest) + 0.5) * showingFinest, pz = (Math.floor((cam.z - offsetZ) / showingFinest) + 0.5) * showingFinest;
        showing.field().at(px + showing.offsetX(), pz + showing.offsetZ(), HERE);
        HERE.base = 0;
        CloudShape.column(px, pz, HERE, COLUMN);
        double y = cam.y - BASE.patchAt(cam.x - offsetX, cam.z - offsetZ, offsetX, offsetZ, CloudMesher.centreStep(showingFinest));
        if (y > COLUMN.bottom && y < COLUMN.top || y > COLUMN.anvilBottom && y < COLUMN.anvilTop) {
            want = 1;
            insideShade += ((COLUMN.under + COLUMN.over) / 2 - insideShade) * 0.1f;
        }
        inside += Mth.clamp(want - inside, -0.08f, 0.08f);
        // Over the cloud the rain falls from, none is drawn (G2.3.1.3).
        double top = COLUMN.empty() ? 0 : Math.max(COLUMN.top, COLUMN.anvilTop);
        above += Mth.clamp(com.earthterrain.weather.core.PrecipLook.aboveDeck(y, top) - above, -0.05f, 0.05f);
    }

    /** Share of rain hidden because the camera is over the cloud deck, 0..1 (0 when our clouds are off). */
    static float aboveDeck() {
        return active() && showing != null ? above : 0;
    }

    /**
     * The weather of the drawn clouds at world (x, z) into {@code w}, with {@code w.base} the deck's world height there;
     * {@code col} gets the column's shape relative to the base. False when no clouds are shown.
     */
    public static boolean sample(double x, double z, CloudShape.Weather w, CloudShape.Column col) {
        CloudMesher.State st = showing;
        if (st == null || !active()) return false;
        double px = x - offsetX, pz = z - offsetZ;
        st.field().at(px + st.offsetX(), pz + st.offsetZ(), w);
        double deck = BASE.at(x, z);
        w.base = 0;
        CloudShape.column(px, pz, w, col);
        w.base = deck;
        return true;
    }

    private static final int[] VIEWPORT = new int[4];
    /** What the clouds of this frame were drawn with, for their shadows; null if the blocky ones have no map. */
    private static VolumetricClouds.Frame frame;
    /** Whether the blocky style's cloud map is there. */
    private static boolean mapped;

    /**
     * Every cloud pass leaves the framebuffer and viewport it found, whatever happens inside: a pass that stopped half-way
     * (an exception, a style or quality switched while playing) once left the half-size viewport of the volumetric picture
     * set, and the game then drew into one corner of the screen (G2.3.1.11).
     */
    @SubscribeEvent
    public static void render(RenderLevelStageEvent e) {
        RenderLevelStageEvent.Stage stage = e.getStage();
        if (stage != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES && stage != RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;
        int outer = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, VIEWPORT);
        int x = VIEWPORT[0], y = VIEWPORT[1], w = VIEWPORT[2], h = VIEWPORT[3];
        try {
            renderStage(e);
        } finally {
            GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, outer);
            GlStateManager._viewport(x, y, w, h);
        }
    }

    private static void renderStage(RenderLevelStageEvent e) {
        Minecraft mc = Minecraft.getInstance();
        if (e.getStage() == RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) {
            pack = ShaderPacks.inUse();
            PackClouds.newFrame();
            painted = mc.level != null && active() && shown != null && paint(e);
            // Before water and glass, so clouds show through those. A pack isn't ready for them yet.
            if (painted) CloudShadows.solid(frame, VolumetricClouds.light(mc.level, partial(e)), e);
            if (painted && !pack) {
                if (showingSoft) VolumetricClouds.compose(1);
                else ontoScreen(e);
            }
        } else if (e.getStage() == RenderLevelStageEvent.Stage.AFTER_PARTICLES && painted) {
            // And again after them, for clouds in front of water. The clouds don't write the game's depth to settle this
            // in one go, because Distant Horizons fades out whatever has a depth near the end of the loaded chunks.
            painted = false;
            if (pack) {
                try {
                    PackClouds.compose(e.getModelViewMatrix(), e.getProjectionMatrix(), mc.level, partial(e), showingSoft ? null : picture, showingSoft ? 0 : inside, insideShade);
                } catch (Exception ex) {
                    PackClouds.fail(ex);
                }
                return;
            }
            CloudShadows.water();
            if (showingSoft) {
                VolumetricClouds.compose(2);
                return;
            }
            ontoScreen(e);
            veilCloud = inside;
        }
    }

    private static float partial(RenderLevelStageEvent e) {
        return e.getPartialTick().getGameTimeDeltaPartialTick(false);
    }

    /** Draws the clouds into their own picture. False if there are none. */
    private static boolean paint(RenderLevelStageEvent e) {
        Minecraft mc = Minecraft.getInstance();
        long t0 = System.nanoTime();
        double seconds = mc.isPaused() ? 0 : Math.min(1, (t0 - lastFrame) / 1e9);
        BASE.follow(target, seconds);
        RAIN.follow(target, seconds);
        FOG.follow(target, seconds);
        lastFrame = t0;
        float partial = partial(e);
        // How far the mesh on screen is from its old shape to its new one. The next one waits until it got there.
        float morph = showing == null ? 1 : Mth.clamp((age + partial) / MORPH_TICKS, 0, 1);
        if (takeBuilt(morph)) morph = 0;
        if (!drawable) return false;
        Vec3 cam = e.getCamera().getPosition();
        double ox = oldX + (offsetX - oldX) * partial, oz = oldZ + (offsetZ - oldZ) * partial;
        int outer = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        if (showingSoft) {
            uploadBase();
            boolean timed = com.earthterrain.client.BackgroundClient.ENABLED && beginGpuTimer();
            try {
                frame = new VolumetricClouds.Frame(e.getModelViewMatrix(), e.getProjectionMatrix(), cam, ox, oz, showing, morph, BASE, baseTexture, range, pack, rain(partial), StormFlashes.now(cam, partial), landFog(partial), open);
                VolumetricClouds.paint(frame, VolumetricClouds.light(mc.level, partial), outer);
            } catch (Exception ex) {
                VolumetricClouds.fail(ex);
                drawable = false;
            }
            if (timed) GL15.glEndQuery(GL33.GL_TIME_ELAPSED);
            drawMs += ((System.nanoTime() - t0) / 1e6f - drawMs) * 0.05f;
            return drawable;
        }
        MODEL_VIEW.set(e.getModelViewMatrix()).translate((float) (showing.x() + ox - cam.x), (float) -cam.y, (float) (showing.z() + oz - cam.z));

        frame = null;
        if (mapped && CloudShadows.on()) {
            uploadBase();
            frame = new VolumetricClouds.Frame(e.getModelViewMatrix(), e.getProjectionMatrix(), cam, ox, oz, showing, morph, BASE, baseTexture, range, pack, null, null, null, open);
            CloudShadows.mapOnly(frame);
        }
        RenderTarget screen = mc.getMainRenderTarget();
        if (picture == null) {
            picture = new TextureTarget(screen.width, screen.height, true, Minecraft.ON_OSX);
            picture.setClearColor(0, 0, 0, 0);
        } else if (picture.width != screen.width || picture.height != screen.height) picture.resize(screen.width, screen.height, Minecraft.ON_OSX);
        picture.clear(Minecraft.ON_OSX);
        picture.bindWrite(true);

        if (pack) {
            // Timed here too: without it the blocky reading under a pack kept the last volumetric value.
            boolean timedPack = com.earthterrain.client.BackgroundClient.ENABLED && beginGpuTimer();
            try {
                paintForPack(e, morph, ox, oz);
            } catch (Exception ex) {
                PackClouds.fail(ex);
            }
            if (timedPack) GL15.glEndQuery(GL33.GL_TIME_ELAPSED);
            GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, outer);
            GlStateManager._viewport(0, 0, screen.width, screen.height);
            drawMs += ((System.nanoTime() - t0) / 1e6f - drawMs) * 0.05f;
            return PackClouds.works();
        }

        float day = daylight(mc.level, partial);
        shader.safeGetUniform("Range").set(range);
        float[] fog = RenderSystem.getShaderFogColor();
        shader.safeGetUniform("HazeColor").set(fog[0], fog[1], fog[2]);
        shader.safeGetUniform("Morph").set(morph);
        float[] glow = glow(e.getModelViewMatrix(), cam, partial);
        shader.safeGetUniform("GlowPlace").set(glow[0], glow[1], glow[2], glow[3]);
        shader.safeGetUniform("GlowBright").set(glow[4]);
        shader.safeGetUniform("Patch").set((float) CloudMesher.centreStep(showingFinest));
        shader.safeGetUniform("BaseAt").set((float) ((showing.x() + ox - BASE.originX()) / CloudField.STEP), (float) ((showing.z() + oz - BASE.originZ()) / CloudField.STEP));
        uploadBase();
        shader.setSampler("BaseTex", baseTexture);
        DhClouds.prepare(shader);

        RenderSystem.setShaderColor(day * 0.9f + 0.1f, day * 0.9f + 0.1f, day * 0.85f + 0.15f, 1);
        RenderSystem.disableBlend();
        RenderSystem.enableDepthTest();
        RenderSystem.depthFunc(GL11.GL_LEQUAL);
        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
        boolean timed = com.earthterrain.client.BackgroundClient.ENABLED && beginGpuTimer();
        front.bind();
        front.drawWithShader(MODEL_VIEW, e.getProjectionMatrix(), shader);
        if (timed) GL15.glEndQuery(GL33.GL_TIME_ELAPSED);
        VertexBuffer.unbind();
        RenderSystem.setShaderColor(1, 1, 1, 1);
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, outer);
        GlStateManager._viewport(0, 0, screen.width, screen.height);
        drawMs += ((System.nanoTime() - t0) / 1e6f - drawMs) * 0.05f;
        return true;
    }

    /** The blocky mesh into its picture, with its brightness instead of a colour: {@link PackClouds} gives it that. */
    private static void paintForPack(RenderLevelStageEvent e, float morph, double ox, double oz) throws IOException {
        int program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        CloudProgram p = VolumetricClouds.blocks(e.getModelViewMatrix(), e.getProjectionMatrix());
        uploadBase();
        picture.bindWrite(true);
        RenderSystem.disableBlend();
        RenderSystem.enableDepthTest();
        RenderSystem.depthFunc(GL11.GL_LEQUAL);
        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
        float[] dh = DhClouds.terms();
        p.use().texture("BaseTex", baseTexture).texture("DhDepthTex", DhClouds.texture()).set("ModelViewMat", MODEL_VIEW).set("ProjMat", e.getProjectionMatrix())
                .set("Range", range).set("Morph", morph).set("Patch", (float) CloudMesher.centreStep(showingFinest)).set("DhDepth", dh)
                .set("BaseAt", (float) ((showing.x() + ox - BASE.originX()) / CloudField.STEP), (float) ((showing.z() + oz - BASE.originZ()) / CloudField.STEP))
                .set("ScreenSize", picture.width, picture.height).set("Pack", 1);
        float[] glow = glow(e.getModelViewMatrix(), e.getCamera().getPosition(), partial(e));
        p.set("GlowPlace", glow[0], glow[1], glow[2], glow[3]).set("GlowBright", glow[4]);
        front.bind();
        front.draw();
        VertexBuffer.unbind();
        GlStateManager._activeTexture(GL13.GL_TEXTURE0);
        GL20.glUseProgram(program);
    }

    /** Puts the painted clouds into the world, behind everything that is nearer. */
    private static void ontoScreen(RenderLevelStageEvent e) {
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.enableDepthTest();
        RenderSystem.depthFunc(GL11.GL_LEQUAL);
        RenderSystem.depthMask(false);
        Matrix4f p = e.getProjectionMatrix();
        depthTerms(p, GAME_DEPTH);
        ontoScreen.safeGetUniform("GameDepth").set(GAME_DEPTH[0], GAME_DEPTH[1]);
        ontoScreen.setSampler("CloudColor", picture.getColorTextureId());
        ontoScreen.setSampler("CloudDepth", picture.getDepthTextureId());
        if (quad == null) quad = screenQuad();
        quad.bind();
        quad.drawWithShader(MODEL_VIEW, p, ontoScreen);
        VertexBuffer.unbind();
        RenderSystem.depthMask(true);
        RenderSystem.disableBlend();
    }

    /** A projection's depth terms: clip depth = x + y / distance. Its third row is x times its fourth plus y, whatever view bobbing adds. */
    static void depthTerms(Matrix4f p, float[] out) {
        float w2 = p.m03() * p.m03() + p.m13() * p.m13() + p.m23() * p.m23();
        out[0] = (p.m02() * p.m03() + p.m12() * p.m13() + p.m22() * p.m23()) / w2;
        out[1] = p.m32() - out[0] * p.m33();
    }

    private static VertexBuffer screenQuad() {
        try (ByteBufferBuilder mem = new ByteBufferBuilder(256)) {
            BufferBuilder b = new BufferBuilder(mem, VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
            b.addVertex(-1, -1, 0).addVertex(1, -1, 0).addVertex(1, 1, 0).addVertex(-1, 1, 0);
            VertexBuffer v = new VertexBuffer(VertexBuffer.Usage.STATIC);
            v.bind();
            v.upload(b.buildOrThrow());
            return v;
        }
    }

    private static void uploadBase() {
        baseTexture = uploadBase(BASE, baseTexture);
    }

    /** The newest weather the clouds go to, null if there is none. */
    static CloudField weather() {
        return target;
    }

    private static final org.joml.Vector3f GLOW = new org.joml.Vector3f();

    /** The strongest glow for the blocky clouds' shader, which has room for one: {place in the view, radius, brightness}. */
    private static float[] glow(Matrix4f modelView, Vec3 cam, float partial) {
        VolumetricClouds.Glow g = StormFlashes.now(cam, partial);
        if (g == null) return new float[] {0, 0, 0, 1, 0};
        int k = 0;
        for (int i = 1; i < g.count(); i++) if (g.bright()[i] > g.bright()[k]) k = i;
        modelView.transformPosition(g.places()[k * 4], g.places()[k * 4 + 1], g.places()[k * 4 + 2], GLOW);
        return new float[] {GLOW.x, GLOW.y, GLOW.z, g.places()[k * 4 + 3], g.bright()[k]};
    }

    /** The veils of rain for this frame, null if there are none. */
    private static VolumetricClouds.Rain rain(float partial) {
        if (!rainVeils() || RAIN.dry()) return null;
        rainTexture = uploadNodes(RAIN.texels(), rainTexture);
        return new VolumetricClouds.Rain(rainTexture, PrecipLook.slant(windU, windV, false), seconds(partial),
                CloudConfig.rainbow() ? Rainbow.strength(Mth.cos(Minecraft.getInstance().level.getTimeOfDay(partial) * Mth.TWO_PI)) : 0);
    }

    private static double seconds(float partial) {
        return (Minecraft.getInstance().level.getGameTime() % 1_000_000 + (double) partial) / 20;
    }

    /** Whether rain is drawn as veils with the volumetric clouds; otherwise {@link RainCurtains} draws it. */
    static boolean rainVeils() {
        return soft() && CloudConfig.rainVeils();
    }

    /** The fog on the land for this frame, null if there is none. */
    private static VolumetricClouds.Fog landFog(float partial) {
        float top = FOG.highest();
        if (!landFogOn() || top < -1e6f) return null;
        fogTexture = uploadNodes(FOG.texels(), fogTexture);
        return new VolumetricClouds.Fog(fogTexture, top, seconds(partial));
    }

    /** Whether fog is drawn with a height; otherwise {@link ClientWeather} makes the whole view foggy, wherever one stands. */
    static boolean landFogOn() {
        return soft() && active() && CloudConfig.valleyFog();
    }

    /** Two numbers per node as a texture; {@code texture} 0 makes a new one. */
    static int uploadNodes(float[] texels, int texture) {
        boolean fresh = texture == 0;
        if (fresh) texture = GlStateManager._genTexture();
        GlStateManager._bindTexture(texture);
        VolumetricClouds.plainUnpack();
        RAIN_BUFFER.clear();
        RAIN_BUFFER.put(texels).flip();
        int n = CloudField.SIZE;
        if (fresh) {
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_RG32F, n, n, 0, GL30.GL_RG, GL11.GL_FLOAT, RAIN_BUFFER);
        } else GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, n, n, GL30.GL_RG, GL11.GL_FLOAT, RAIN_BUFFER);
        return texture;
    }

    /** The deck's heights as a texture; {@code texture} 0 makes a new one. */
    static int uploadBase(CloudBase base, int texture) {
        boolean fresh = texture == 0;
        if (fresh) texture = GlStateManager._genTexture();
        GlStateManager._bindTexture(texture);
        VolumetricClouds.plainUnpack();
        BASE_BUFFER.clear();
        BASE_BUFFER.put(base.heights()).flip();
        int n = CloudField.SIZE;
        if (fresh) {
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_R32F, n, n, 0, GL11.GL_RED, GL11.GL_FLOAT, BASE_BUFFER);
        } else GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, n, n, GL11.GL_RED, GL11.GL_FLOAT, BASE_BUFFER);
        return texture;
    }

    /** Test clients only: measures the GPU time of the cloud draw, one query at a time so it never waits for the GPU. */
    private static boolean beginGpuTimer() {
        if (gpuQuery == 0) gpuQuery = GL15.glGenQueries();
        else if (GL15.glGetQueryObjecti(gpuQuery, GL15.GL_QUERY_RESULT_AVAILABLE) == 0) return false;
        else gpuMs += (GL33.glGetQueryObjecti64(gpuQuery, GL15.GL_QUERY_RESULT) / 1e6f - gpuMs) * 0.05f;
        GL15.glBeginQuery(GL33.GL_TIME_ELAPSED, gpuQuery);
        return true;
    }

    /** Throws away what was built for the last world, so building for this one can start. */
    private static void dropStale() {
        try {
            Built b = building.get();
            if (b.mesh != null) b.mesh.close();
        } catch (Exception ex) {
            EarthTerrain.LOGGER.error("Building the clouds failed", ex);
        }
        building = null;
        stale = false;
    }

    /** Once the mesh on screen has its new shape, uploads the next one and swaps. True if it took over. */
    private static boolean takeBuilt(float morph) {
        if (building == null || stale || !building.isDone() || morph < 1 && showingSoft == soft()) return false;
        Built b;
        try {
            b = building.get();
        } catch (Exception ex) {
            EarthTerrain.LOGGER.error("Building the clouds failed", ex);
            building = null;
            next = showing;
            age = 0; // try again at the normal pace, not every tick
            return false;
        }
        building = null;
        boolean far = showing == null || Math.abs(showing.x() - b.state.x()) > 1024 || Math.abs(showing.z() - b.state.z()) > 1024, afresh = far || !showingSoft;
        showing = b.state; showingFinest = b.finest; showingSoft = b.soft; range = b.range; age = 0;
        buildMs = b.ms;
        if (b.soft) {
            long t0 = System.nanoTime();
            if (b.noise != null && !VolumetricClouds.hasNoise()) VolumetricClouds.uploadNoise(b.noise);
            // A clear sky is skipped once the last clouds are gone.
            drawable = b.highest > 0 || highest > 0 && !afresh;
            highest = b.highest;
            VolumetricClouds.uploadMap(b.map, afresh);
            mapped = true;
            uploadMs = (System.nanoTime() - t0) / 1e6f;
            quads = 0;
            return true;
        }
        if (b.map != null) VolumetricClouds.uploadMap(b.map, far || !mapped);
        mapped = b.map != null;
        drawable = b.mesh != null;
        if (!drawable) { quads = 0; return true; } // a clear sky
        long t0 = System.nanoTime();
        quads = b.mesh.drawState().vertexCount() / 4;
        if (back == null) back = new VertexBuffer(VertexBuffer.Usage.DYNAMIC);
        back.bind();
        back.upload(b.mesh);
        VertexBuffer.unbind();
        VertexBuffer t = front; front = back; back = t;
        uploadMs = (System.nanoTime() - t0) / 1e6f;
        return true;
    }

    /** 0 at night, 1 by day, as vanilla colours its clouds but without the rain: each cloud has its own darkness. */
    private static float daylight(ClientLevel level, float partial) {
        return Mth.clamp(Mth.cos(level.getTimeOfDay(partial) * Mth.TWO_PI) * 2 + 0.5f, 0, 1);
    }

    /**
     * Inside a cloud: nested see-through boxes around the camera, so things fade out with distance and near blocks still
     * hide the boxes behind them. Not the game's fog, because Distant Horizons ignores that for its terrain.
     */
    /**
     * Inside a cloud or in mist (G2.3.1.2): the veil, so fog also covers Distant Horizons terrain. Mist takes the
     * overcast grey; skipped with a shader pack on (the pack draws its own fog).
     */
    @SubscribeEvent
    public static void veil(RenderLevelStageEvent e) {
        if (e.getStage() != RenderLevelStageEvent.Stage.AFTER_WEATHER || ShaderPacks.inUse()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        float cloud = veilCloud, mist = ClientWeather.live() ? ClientWeather.mist() : 0;
        veilCloud = 0;
        if (cloud < 0.01f && mist < 0.02f) return;
        float day = daylight(mc.level, partial(e));
        if (cloud >= mist) { drawVeil(e, day, cloud, null); return; }
        drawVeil(e, day, mist, ClientWeather.grey(partial(e)));
    }

    private static void drawVeil(RenderLevelStageEvent e, float day, float strength, float[] colour) {
        if (veil == null) {
            try (ByteBufferBuilder mem = new ByteBufferBuilder(1 << 14)) {
                BufferBuilder b = new BufferBuilder(mem, VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
                for (int n = VEIL_SHELLS; n >= 1; n--) box(b, n * VEIL_STEP);
                veil = new VertexBuffer(VertexBuffer.Usage.STATIC);
                veil.bind();
                veil.upload(b.buildOrThrow());
            }
        }
        float s = insideShade;
        if (colour == null) RenderSystem.setShaderColor(s * (day * 0.9f + 0.1f), s * (day * 0.9f + 0.1f), s * (day * 0.85f + 0.15f), VEIL_ALPHA * strength);
        else RenderSystem.setShaderColor(colour[0] * 1.15f + 0.04f, colour[1] * 1.15f + 0.04f, colour[2] * 1.1f + 0.05f, VEIL_ALPHA * strength);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.enableDepthTest();
        RenderSystem.depthFunc(GL11.GL_LEQUAL);
        RenderSystem.disableCull();
        RenderSystem.depthMask(false);
        veil.bind();
        veil.drawWithShader(MODEL_VIEW.set(e.getModelViewMatrix()), e.getProjectionMatrix(), veilShader);
        VertexBuffer.unbind();
        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
        RenderSystem.setShaderColor(1, 1, 1, 1);
        RenderSystem.disableBlend();
    }

    private static void box(BufferBuilder b, float r) {
        for (int axis = 0; axis < 3; axis++) for (int side = -1; side <= 1; side += 2) for (int k = 0; k < 4; k++) {
            float u = k == 1 || k == 2 ? r : -r, v = k >= 2 ? r : -r, w = side * r;
            b.addVertex(axis == 0 ? w : u, axis == 1 ? w : axis == 0 ? u : v, axis == 2 ? w : v);
        }
    }

    @SubscribeEvent
    public static void debugText(CustomizeGuiOverlayEvent.DebugText e) {
        if (!active()) return;
        e.getLeft().add(cost());
    }

    private static String cost() {
        if (showingSoft) return String.format("E-rrain clouds: volumetric %s, map %.1f ms (worker), upload %.2f ms, draw call %.3f ms", CloudConfig.quality(), buildMs, uploadMs, drawMs);
        return String.format("E-rrain clouds: %,d quads, build %.1f ms (worker), upload %.2f ms, draw call %.3f ms", quads, buildMs, uploadMs, drawMs);
    }
}
