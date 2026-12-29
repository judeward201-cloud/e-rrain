package com.earthterrain.volcano.client;

import com.earthterrain.EarthTerrain;
import com.earthterrain.mixin.BiomeColorsMixin;
import com.earthterrain.volcano.core.Plume;
import com.earthterrain.volcano.core.Restless;
import com.earthterrain.volcano.core.SteamPuffs;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * Crater lakes of restless volcanoes (G4.1.1.22): grey, then milky green, and steaming. The colour is laid over the biome's where the water's colour is looked up, by
 * place, so no biome changes and no other water does. In steps, and only the lake's own pieces of land are drawn anew.
 */
@EventBusSubscriber(modid = EarthTerrain.MODID, value = Dist.CLIENT)
public final class LakeLook {
    /** Steps from no change to an outbreak; pieces of land drawn anew a tick. */
    private static final int STEPS = 24, SECTIONS = 4;
    /** Where the colour fades out, in crater radii: water that runs out of the lake clears. */
    private static final double FULL = 0.9, GONE = 1.35;
    /** Places on a lake steam can rise from, and blocks from which it is seen. */
    private static final int PLACES = 72, SEEN = 700;

    /** Of one lake: middle, crater radius, top, and {@link Restless} in steps. */
    private record Lake(long key, int x, int y, int z, float radius, int step) {}

    private record Place(int x, int y, int z, float strength) {}

    /** Read by the threads that build the land. */
    private static volatile Lake[] lakes = {};
    private static volatile List<Place> places = List.of();
    private static final ArrayDeque<long[]> stale = new ArrayDeque<>();
    private static final Plume.Puff PUFF = new Plume.Puff();
    private static ClientLevel level;

    private LakeLook() {}

    @SubscribeEvent
    public static void setup(FMLClientSetupEvent e) {
        e.enqueueWork(() -> {
            ColorResolver plain = BiomeColors.WATER_COLOR_RESOLVER;
            BiomeColorsMixin.earth_terrain$setWater((biome, x, z) -> colour(plain.getColor(biome, x, z), x, z));
        });
    }

    private static int colour(int water, double x, double z) {
        for (Lake l : lakes) {
            double far = Math.hypot(x - l.x, z - l.z) / l.radius;
            if (far >= GONE) continue;
            int own = Restless.water(water, l.step / (double) STEPS);
            double share = Math.min(1, (GONE - far) / (GONE - FULL));
            int out = 0;
            for (int s = 16; s >= 0; s -= 8) out |= (int) Math.round((water >> s & 255) + share * ((own >> s & 255) - (water >> s & 255))) << s;
            return out;
        }
        return water;
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post e) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != level) {
            level = mc.level;
            lakes = new Lake[0];
            places = List.of();
            stale.clear();
        }
        if (level == null) return;
        for (int n = 0; n < SECTIONS && !stale.isEmpty(); n++) {
            long[] s = stale.poll();
            mc.levelRenderer.setSectionDirty((int) s[0], (int) s[1], (int) s[2]);
        }
        if (level.getGameTime() % 20 != 3 || lakes.length == 0 && ClientVolcanoes.shown.isEmpty()) return;
        List<Lake> now = new ArrayList<>();
        // Water that has lost its colour keeps its old one no longer than its volcano is shown.
        for (ClientVolcanoes.Shown s : ClientVolcanoes.shown.values()) {
            int step = (int) Math.round(STEPS * s.restless);
            if (Restless.cloudy(step / (double) STEPS) > 0) now.add(new Lake(s.to.key(), s.to.x(), s.to.y(), s.to.z(), Math.max(16, s.to.width()), step));
        }
        // One step of all lakes at a time, once the last has been drawn.
        if (stale.isEmpty()) {
            Lake[] old = lakes, next = now.toArray(new Lake[0]);
            List<Lake> redraw = new ArrayList<>();
            for (Lake l : next) if (!has(old, l)) redraw.add(l);
            for (Lake l : old) if (now.stream().noneMatch(o -> o.key == l.key)) redraw.add(l);
            if (!redraw.isEmpty()) {
                lakes = next;
                level.clearTintCaches();
                for (Lake l : redraw) redraw(l);
            }
        }
        if (level.getGameTime() % 100 == 3) places = places(mc.gameRenderer.getMainCamera().getPosition());
    }

    private static boolean has(Lake[] all, Lake l) {
        for (Lake o : all) if (o.equals(l)) return true;
        return false;
    }

    /** Only pieces of land with water in them, at the lake's height. */
    private static void redraw(Lake l) {
        int r = (int) (GONE * l.radius) + 8, lo = SectionPos.blockToSectionCoord(l.y - 24), hi = SectionPos.blockToSectionCoord(l.y);
        for (int cz = l.z - r >> 4; cz <= l.z + r >> 4; cz++) for (int cx = l.x - r >> 4; cx <= l.x + r >> 4; cx++) {
            LevelChunk c = level.getChunkSource().getChunk(cx, cz, false);
            if (c == null) continue;
            for (int sy = Math.max(lo, level.getMinSection()); sy <= Math.min(hi, level.getMaxSection() - 1); sy++) {
                var s = c.getSection(level.getSectionIndexFromSectionY(sy));
                if (!s.hasOnlyAir() && s.maybeHas(b -> b.getFluidState().is(FluidTags.WATER))) stale.add(new long[]{cx, sy, cz});
            }
        }
    }

    /** Where steam rises: points spread evenly over the crater, those that are on water now. */
    private static List<Place> places(Vec3 eye) {
        List<Place> out = new ArrayList<>();
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (ClientVolcanoes.Shown s : ClientVolcanoes.shown.values()) {
            double much = Restless.lakeSteam(s.restless);
            if (much <= 0 || Math.hypot(eye.x - s.to.x(), eye.z - s.to.z()) > SEEN + s.to.width()) continue;
            for (int k = 0; k < PLACES * much; k++) {
                // The first ones in the middle: there it starts.
                double r = s.to.width() * Math.sqrt((k + 0.5) / PLACES), a = k * 2.399963;
                int x = s.to.x() + (int) (r * Math.cos(a)), z = s.to.z() + (int) (r * Math.sin(a));
                if (!level.hasChunk(x >> 4, z >> 4)) continue;
                for (int y = s.to.y(); y >= s.to.y() - Restless.SINKS; y--) if (level.getFluidState(at.set(x, y, z)).is(FluidTags.WATER)) {
                    out.add(new Place(x, y + 1, z, (float) (0.3 + 0.7 * much)));
                    break;
                }
            }
        }
        return out;
    }

    /** Hands out every puff there is on the lakes. The same object each time. */
    static void steam(double ticks, Consumer<Plume.Puff> to) {
        for (Place p : places) for (int i = 0; i < SteamPuffs.PUFFS; i++) {
            // Lower, wider and slower than over hot rock.
            SteamPuffs.puff(i, ticks / 2.5, p.x, p.y, p.z, p.strength, 0.05, 0.03, PUFF);
            PUFF.radius *= 2;
            PUFF.y = p.y + (PUFF.y - p.y) * 0.5;
            PUFF.alpha *= 0.7;
            if (PUFF.alpha > 0) to.accept(PUFF);
        }
    }
}
