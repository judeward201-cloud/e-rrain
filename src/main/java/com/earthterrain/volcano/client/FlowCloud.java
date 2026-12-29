package com.earthterrain.volcano.client;

import com.earthterrain.EarthTerrain;
import com.earthterrain.volcano.core.FlowPuffs;
import com.earthterrain.volcano.core.Plume;
import com.earthterrain.volcano.core.PyroFlow;
import com.earthterrain.volcano.run.FlowSync;
import com.earthterrain.weather.client.CloudConfig;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;

/** The pyroclastic flows a player sees and hears (G4.1.1.13); {@link VolcanoSmoke} draws their puffs with the smoke. */
@EventBusSubscriber(modid = EarthTerrain.MODID, value = Dist.CLIENT)
public final class FlowCloud {
    private static final ResourceLocation ROAR = ResourceLocation.fromNamespaceAndPath(EarthTerrain.MODID, "volcano_flow");
    /** Blocks at which the roar is loudest and gone; ticks between two parts of it. */
    private static final double LOUD = 60, SILENT = 900;
    private static final int PART = 24;

    private static final List<FlowSync> flows = new ArrayList<>();
    private static final Plume.Puff PUFF = new Plume.Puff();
    /** Per flow, {@link FlowPuffs#company}. */
    private static final Map<Long, float[][]> company = new HashMap<>();
    private static ClientLevel level;
    /** How deep the eye is in the cloud, 0..1. */
    private static float inside;

    private FlowCloud() {}

    public static void receive(FlowSync flow) {
        if (Minecraft.getInstance().level != level) reset();
        flows.removeIf(f -> f.id() == flow.id());
        flows.add(flow);
        company.keySet().retainAll(flows.stream().map(FlowSync::id).toList());
        company.put(flow.id(), FlowPuffs.company(flow.tracks()));
    }

    private static void reset() {
        level = Minecraft.getInstance().level;
        flows.clear();
        company.clear();
        inside = 0;
    }

    /** How deep the eye is in a cloud, 0..1. */
    public static float inside() {
        return inside;
    }

    static boolean none() {
        return flows.isEmpty();
    }

    /** Hands out every puff there is at a time in game ticks. The same object each time. */
    static void puffs(double ticks, Consumer<Plume.Puff> to) {
        // One flow is at most about 1900 puffs. With more of them ways are left out by the number of flows, not of puffs: that would flicker.
        int leave = (flows.size() + 1) / 2;
        for (FlowSync f : flows) {
            double time = (ticks - f.start()) / 20;
            for (int w = 0; w < f.tracks().size(); w += leave) {
                PyroFlow.Track t = f.tracks().get(w);
                for (int n = FlowPuffs.first(t, time), end = FlowPuffs.end(t, time); n < end; n++) {
                    FlowPuffs.puff(t, w, n, time, PUFF);
                    PUFF.alpha *= company.get(f.id())[w][n];
                    if (PUFF.alpha > 0) to.accept(PUFF);
                }
            }
        }
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post e) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != level) reset();
        if (flows.isEmpty() || level == null || mc.isPaused()) return;
        long now = level.getGameTime();
        flows.removeIf(f -> now > f.start() + 20 * (300 + FlowPuffs.LIFE));
        Vec3 eye = mc.gameRenderer.getMainCamera().getPosition();
        double[] near = {Double.MAX_VALUE, 0, 0, 0, 0};
        puffs(now, p -> {
            double d = Math.sqrt(eye.distanceToSqr(p.x, p.y, p.z));
            if (d < near[0]) { near[0] = d; near[1] = p.x; near[2] = p.y; near[3] = p.z; }
            near[4] = Math.max(near[4], p.alpha * Math.min(1, 1.6 * (1 - d / p.radius)));
        });
        inside += Math.max(-0.04f, Math.min(0.08f, (float) near[4] - inside));
        if (now % PART != 0 || near[0] >= SILENT || !CloudConfig.volcanoSound()) return;
        float loud = (float) Math.pow(1 - Math.max(0, near[0] - LOUD) / (SILENT - LOUD), 2);
        if (loud > 0.02f) mc.getSoundManager().play(new SimpleSoundInstance(ROAR, SoundSource.AMBIENT, loud, 0.5f + 0.08f * level.random.nextFloat(),
                SoundInstance.createUnseededRandom(), false, 0, SoundInstance.Attenuation.NONE, near[1], near[2], near[3], false));
    }

    /** Within the cloud hardly anything is seen. */
    @SubscribeEvent
    public static void fog(ViewportEvent.RenderFog e) {
        if (inside < 0.02f || e.getType() != FogType.NONE) return;
        float far = e.getFarPlaneDistance() + (7 - e.getFarPlaneDistance()) * (float) Math.sqrt(Math.min(1, inside));
        if (far >= e.getFarPlaneDistance()) return;
        e.setFarPlaneDistance(far);
        e.setNearPlaneDistance(Math.min(e.getNearPlaneDistance(), 0));
        e.setCanceled(true);
    }

    @SubscribeEvent
    public static void colour(ViewportEvent.ComputeFogColor e) {
        if (inside < 0.02f || e.getCamera().getFluidInCamera() != FogType.NONE) return;
        float k = Math.min(1, inside * 1.5f);
        e.setRed(e.getRed() + (0.13f - e.getRed()) * k);
        e.setGreen(e.getGreen() + (0.115f - e.getGreen()) * k);
        e.setBlue(e.getBlue() + (0.105f - e.getBlue()) * k);
    }
}
