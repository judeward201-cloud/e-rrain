package com.earthterrain.volcano.client;

import com.earthterrain.EarthTerrain;
import com.earthterrain.quake.client.GroundShake;
import com.earthterrain.volcano.core.SteamBlast;
import com.earthterrain.volcano.core.Tremor;
import com.earthterrain.volcano.run.VolcanoSync;
import com.earthterrain.weather.client.CloudConfig;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** The volcanoes near the player that smoke or rumble (G4.1.1.7): eases what the server tells, and makes the rumbling and shaking. */
@EventBusSubscriber(modid = EarthTerrain.MODID, value = Dist.CLIENT)
public final class ClientVolcanoes {
    private static final ResourceLocation RUMBLE = ResourceLocation.fromNamespaceAndPath(EarthTerrain.MODID, "volcano_rumble");
    /** Most of a change in a tick: smoke swells in about ten seconds; the wind turns the whole plume, so it changes slowly. */
    private static final float EASE = 0.005f, WIND_EASE = 0.002f, SPOUT_EASE = 1.5f;
    private static final ResourceLocation FOUNTAIN = ResourceLocation.fromNamespaceAndPath(EarthTerrain.MODID, "volcano_fountain");

    /** A volcano as it is drawn now, and what it is on the way to. */
    static final class Shown {
        VolcanoSync.One to;
        float smoke, dark, windU, windV;
        /** Blocks the fountain in the crater reaches now, and strength of the one where the lava runs out. */
        float high, out;
        /** How thick the cloud over a mountain losing its top is, 0..1, and its radius. */
        float veil, veilWide;
        /** How near the magma is, eased. */
        float restless;
        /** The blast of steam going on: the tick it went off, or none yet. */
        long blast = Long.MIN_VALUE;
        float blastHard;
        /** Share of each puff that no cloud hides. */
        final float[] clear = new float[com.earthterrain.volcano.core.Plume.ALL];

        Shown(VolcanoSync.One v) {
            to = v;
            smoke = v.smoke();
            dark = v.dark();
            windU = v.windU();
            windV = v.windV();
            high = v.high();
            out = v.out();
            restless = v.restless();
            java.util.Arrays.fill(clear, 1);
        }

        private void tick() {
            smoke = ease(smoke, to.smoke(), EASE);
            dark = ease(dark, to.dark(), EASE);
            high = ease(high, to.high(), SPOUT_EASE);
            out = ease(out, to.out(), 0.02f);
            restless = ease(restless, to.restless(), 0.002f);
            // Up in 25 seconds, before the land changes; slowly away.
            if (to.veil() > 0) veilWide = to.veil();
            veil = to.veil() > 0 ? ease(veil, 1, 0.002f) : ease(veil, 0, 0.0008f);
            windU = ease(windU, to.windU(), WIND_EASE);
            windV = ease(windV, to.windV(), WIND_EASE);
        }
    }

    private record Felt(Tremor tremor, double x, double z) {}

    static final Map<Long, Shown> shown = new HashMap<>();
    private static final List<Felt> tremors = new ArrayList<>();
    private static ClientLevel level;

    static {
        GroundShake.add((x, z, tick) -> {
            double sum = 0;
            for (Felt f : tremors) sum += f.tremor.shake(Math.hypot(f.x - x, f.z - z), tick);
            return sum;
        });
    }

    private ClientVolcanoes() {}

    public static void receive(VolcanoSync sync) {
        if (Minecraft.getInstance().level != level) reset();
        for (Shown s : shown.values()) {
            s.to = s.to.quiet();
        }
        for (VolcanoSync.One v : sync.volcanoes()) {
            Shown s = shown.get(v.key());
            if (s == null) shown.put(v.key(), new Shown(v));
            else s.to = v;
        }
    }

    private static void reset() {
        level = Minecraft.getInstance().level;
        shown.clear();
        tremors.clear();
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post e) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != level) reset();
        if (shown.isEmpty() && tremors.isEmpty() || level == null || mc.player == null || mc.isPaused()) return;
        long now = level.getGameTime();
        Vec3 eye = mc.gameRenderer.getMainCamera().getPosition();
        for (Iterator<Shown> it = shown.values().iterator(); it.hasNext(); ) {
            Shown s = it.next();
            s.tick();
            if (s.smoke <= 0 && s.to.smoke() <= 0 && s.to.rumble() <= 0 && s.high <= 0 && s.veil <= 0 && s.restless <= 0 && s.to.restless() <= 0) {
                it.remove();
                continue;
            }
            if (now % 20 == 0) {
                spout(mc, s.high / 40, s.to.x(), s.to.y(), s.to.z(), eye, 500);
                spout(mc, s.out, s.to.outX(), s.to.outY(), s.to.outZ(), eye, 120);
            }
            // Smoke: none comes out of a crater under the sea.
            if (s.to.smoke() > 0 && SteamBlast.at(s.to.key(), now, s.to.restless())) blast(mc, s, now, eye);
            Tremor t = Tremor.at(s.to.key(), now, s.to.rumble(), s.to.restless());
            if (t == null) continue;
            tremors.add(new Felt(t, s.to.x(), s.to.z()));
            double far = Math.hypot(s.to.x() - eye.x, s.to.z() - eye.z);
            float loud = (float) t.loudness(far);
            if (loud > 0.02f && CloudConfig.volcanoSound()) {
                mc.getSoundManager().playDelayed(new SimpleSoundInstance(RUMBLE, SoundSource.AMBIENT, loud, 0.5f + 0.1f * level.random.nextFloat(),
                        SoundInstance.createUnseededRandom(), false, 0, SoundInstance.Attenuation.NONE, s.to.x(), s.to.y(), s.to.z(), false), t.soundAfter(far));
            }
        }
        tremors.removeIf(f -> f.tremor.over(Math.hypot(f.x - eye.x, f.z - eye.z), now));
        if (now % 5 == 0) VolcanoSmoke.lookForClouds(eye, now);
    }

    /** A blast of steam goes off: a dull bang, later further away. */
    private static void blast(Minecraft mc, Shown s, long now, Vec3 eye) {
        s.blast = now;
        s.blastHard = s.to.restless();
        double far = eye.distanceTo(new Vec3(s.to.x(), s.to.y(), s.to.z()));
        float loud = (float) (0.8 * Math.pow(Math.max(0, 1 - far / 2500), 2));
        if (loud > 0.02f && CloudConfig.volcanoSound()) mc.getSoundManager().playDelayed(new SimpleSoundInstance(SoundEvents.GENERIC_EXPLODE.value().getLocation(), SoundSource.AMBIENT, loud,
                0.5f + 0.1f * level.random.nextFloat(), SoundInstance.createUnseededRandom(), false, 0, SoundInstance.Attenuation.NONE, s.to.x(), s.to.y(), s.to.z(), false), (int) (far / 17));
    }

    /** The hiss and roar of a fountain, heard so far. */
    private static void spout(Minecraft mc, float strong, double x, double y, double z, Vec3 eye, double reach) {
        double far = eye.distanceTo(new Vec3(x, y, z));
        if (strong <= 0 || far >= reach || !CloudConfig.volcanoSound()) return;
        float loud = (float) (Math.min(1, strong) * Math.pow(1 - far / reach, 1.5));
        if (loud > 0.02f) mc.getSoundManager().play(new SimpleSoundInstance(FOUNTAIN, SoundSource.AMBIENT, loud, 0.5f + 0.1f * level.random.nextFloat(),
                SoundInstance.createUnseededRandom(), false, 0, SoundInstance.Attenuation.NONE, x, y, z, false));
    }

    private static float ease(float a, float b, float by) {
        return Math.abs(b - a) <= by ? b : a + Math.signum(b - a) * by;
    }
}
