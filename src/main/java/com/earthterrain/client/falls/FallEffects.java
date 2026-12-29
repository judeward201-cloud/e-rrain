package com.earthterrain.client.falls;

import com.earthterrain.EarthTerrain;
import com.earthterrain.weather.client.CloudConfig;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * Mist and roar at waterfalls (G1.9.15.2.11), client only: falls are found in the blocks of the loaded chunks, a few
 * chunks a tick, so any fall counts, also one a player built. See {@link Falls} for what a fall is and how strong.
 */
@EventBusSubscriber(modid = EarthTerrain.MODID, value = Dist.CLIENT)
public final class FallEffects {
    private static final int RADIUS = Falls.MAX_RANGE / 16;
    /** Chunk offsets, nearest first; the first {@link #NEAR} are searched more often, so a new fall close by shows up in seconds. */
    private static final int[][] OFFSETS = offsets();
    private static final int NEAR = 49;
    /** Falls heard at once, the loudest ones. The game has only 8 channels for streamed sounds, music included. */
    private static final int MAX_SOUNDS = 3;
    /** Mist puffs a tick, all falls together (they live 1.5 to 5 seconds). */
    private static final double MAX_MIST = 10;
    /** {@code -Dearth_terrain.fallStats=true}: logs time per tick, falls and sounds every 10 s. */
    private static final boolean STATS = Boolean.getBoolean("earth_terrain.fallStats");

    private static final Long2ObjectOpenHashMap<List<Falls.Column>> found = new Long2ObjectOpenHashMap<>();
    private static final List<FallSound> sounds = new ArrayList<>();
    private static List<Falls.Fall> falls = List.of();
    private static ClientLevel level;
    private static boolean changed;
    private static int near, far, ticks;
    private static long statSum, statMax;
    private static int statTicks, statMist;

    private FallEffects() {}

    private static int[][] offsets() {
        List<int[]> l = new ArrayList<>();
        for (int z = -RADIUS; z <= RADIUS; z++) for (int x = -RADIUS; x <= RADIUS; x++) if (x * x + z * z <= RADIUS * RADIUS) l.add(new int[] {x, z});
        l.sort(Comparator.comparingInt(o -> o[0] * o[0] + o[1] * o[1]));
        return l.toArray(int[][]::new);
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post e) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != level) reset(mc.level);
        if (level == null || mc.player == null || mc.isPaused()) return;
        boolean mist = CloudConfig.fallMist(), sound = CloudConfig.fallSound();
        if (!mist && !sound) {
            if (!found.isEmpty() || !sounds.isEmpty()) reset(level);
            return;
        }
        long t0 = STATS ? System.nanoTime() : 0;
        ticks++;
        Vec3 eye = mc.gameRenderer.getMainCamera().getPosition();
        int cx = (int) Math.floor(eye.x) >> 4, cz = (int) Math.floor(eye.z) >> 4;
        search(cx, cz, near = (near + 1) % NEAR);
        for (int i = 0; i < 2; i++) search(cx, cz, far = far + 1 < OFFSETS.length ? far + 1 : NEAR);
        if (ticks % 10 == 0) regroup(cx, cz);
        if (ticks % 5 == 0) listen(mc, sound, eye);
        if (mist && !falls.isEmpty()) mist(mc, eye);
        if (STATS) stats(System.nanoTime() - t0);
    }

    private static void reset(ClientLevel l) {
        level = l;
        found.clear();
        falls = List.of();
        for (FallSound s : sounds) s.end();
        sounds.clear();
        changed = false;
        near = far = 0;
    }

    private static boolean falling(FluidState f) {
        return f.getType() == Fluids.FLOWING_WATER && f.getValue(FlowingFluid.FALLING);
    }

    private static boolean falling(BlockState s) {
        return falling(s.getFluidState());
    }

    /** Looks through one chunk again. Sections without any falling water, nearly all, cost only a look at their palette. */
    private static void search(int cx, int cz, int offset) {
        int x = cx + OFFSETS[offset][0], z = cz + OFFSETS[offset][1];
        LevelChunk chunk = level.getChunkSource().getChunk(x, z, ChunkStatus.FULL, false);
        List<Falls.Column> columns = chunk == null ? List.of() : columns(chunk, x, z);
        long key = ChunkPos.asLong(x, z);
        List<Falls.Column> old = columns.isEmpty() ? found.remove(key) : found.put(key, columns);
        if (!columns.equals(old == null ? List.of() : old)) changed = true;
    }

    private static List<Falls.Column> columns(LevelChunk chunk, int cx, int cz) {
        LevelChunkSection[] sections = chunk.getSections();
        Falls.ChunkColumns out = null;
        for (int i = sections.length - 1; i >= 0; i--) {
            LevelChunkSection s = sections[i];
            if (s.hasOnlyAir() || !s.maybeHas(FallEffects::falling)) continue;
            if (out == null) {
                BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
                out = new Falls.ChunkColumns(cx, cz, (x, y, z) -> {
                    BlockState b = chunk.getBlockState(p.set(x, y, z));
                    return !b.getFluidState().isEmpty() || b.blocksMotion();
                });
            }
            int y0 = chunk.getSectionYFromSectionIndex(i) << 4;
            for (int y = 15; y >= 0; y--) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                if (falling(s.getBlockState(x, y, z))) out.falling(x, y0 + y, z);
            }
        }
        return out == null ? List.of() : out.finish();
    }

    private static void regroup(int cx, int cz) {
        if (found.isEmpty() && !changed) return;
        var it = found.long2ObjectEntrySet().fastIterator();
        while (it.hasNext()) {
            Long2ObjectMap.Entry<List<Falls.Column>> c = it.next();
            int dx = ChunkPos.getX(c.getLongKey()) - cx, dz = ChunkPos.getZ(c.getLongKey()) - cz;
            if (dx * dx + dz * dz > (RADIUS + 2) * (RADIUS + 2)) { it.remove(); changed = true; }
        }
        if (!changed) return;
        changed = false;
        List<Falls.Column> all = new ArrayList<>();
        for (List<Falls.Column> c : found.values()) all.addAll(c);
        falls = Falls.group(all);
    }

    private record Heard(Falls.Fall fall, float volume) {}

    /** Gives the loudest falls a sound each; the others fade out. */
    private static void listen(Minecraft mc, boolean on, Vec3 eye) {
        if (falls.isEmpty() && sounds.isEmpty()) return;
        List<Heard> heard = new ArrayList<>();
        if (on) for (Falls.Fall f : falls) {
            float v = (float) Falls.volume(f.strength(), f.distance(eye.x, eye.y, eye.z));
            if (v > 0.005f) heard.add(new Heard(f, v * openAir(f, eye)));
        }
        heard.sort(Comparator.comparingDouble(h -> -h.volume));
        for (FallSound s : sounds) s.target = 0;
        for (Heard h : heard.subList(0, Math.min(MAX_SOUNDS, heard.size()))) {
            FallSound s = soundOf(h.fall);
            if (s == null) {
                if (sounds.size() >= MAX_SOUNDS + 1) continue; // wait until a fading one is gone
                sounds.add(s = new FallSound(h.fall));
                mc.getSoundManager().play(s);
            }
            s.follow(h.fall);
            s.target = h.volume;
        }
        // Ended, or never started or cut off by the game (volume at 0, sounds reloaded): the latter begin again later.
        sounds.removeIf(s -> s.isStopped() || (s.age += 5) > 40 && !mc.getSoundManager().isActive(s));
    }

    /** The sound a fall already has: found again after its blocks changed or more of it loaded. */
    private static FallSound soundOf(Falls.Fall f) {
        FallSound best = null;
        double bestD = 12 * 12;
        for (FallSound s : sounds) {
            if (s.target > 0) continue;
            double dx = s.fall.x() - f.x(), dy = s.fall.y() - f.y(), dz = s.fall.z() - f.z(), d = dx * dx + dy * dy + dz * dz;
            if (d < bestD) { bestD = d; best = s; }
        }
        return best;
    }

    /** Quieter when one of fall and listener is under the sky and the other is not: rock is in between. */
    private static float openAir(Falls.Fall f, Vec3 eye) {
        Falls.Column c = f.columns().get(f.columns().size() / 2);
        int there = level.getBrightness(LightLayer.SKY, new BlockPos(c.x(), c.top() + 2, c.z()));
        int here = level.getBrightness(LightLayer.SKY, BlockPos.containing(eye));
        return 1 - 0.7f * Math.abs(there - here) / 15;
    }

    private static void mist(Minecraft mc, Vec3 eye) {
        ParticleStatus setting = mc.options.particles().get();
        double share = setting == ParticleStatus.ALL ? 1 : setting == ParticleStatus.DECREASED ? 0.4 : 0;
        if (share == 0) return;
        double sum = 0;
        for (Falls.Fall f : falls) sum += Falls.mistRate(f.strength(), f.distance(eye.x, eye.y, eye.z));
        if (sum <= 0) return;
        share *= Math.min(1, MAX_MIST / sum);
        RandomSource r = level.random;
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (Falls.Fall f : falls) {
            double strength = f.strength(), d = f.distance(eye.x, eye.y, eye.z), rate = share * Falls.mistRate(strength, d);
            if (rate <= 0) continue;
            for (double n = rate; n > r.nextDouble(); n--) {
                // Most places next to a column are other columns or rock: a few tries.
                for (int i = 0; i < 4 && !puff(mc, f, (float) strength, r, p); i++);
            }
            // Drops around the foot; the game itself leaves these out beyond 32 blocks.
            if (d < 32) for (double n = rate; n > r.nextDouble(); n--) drop(f, strength, r, p);
        }
    }

    private static boolean puff(Minecraft mc, Falls.Fall f, float strength, RandomSource r, BlockPos.MutableBlockPos p) {
        Falls.Column c = f.columns().get(r.nextInt(f.columns().size()));
        double size = Falls.mistSize(f.width());
        double a = r.nextDouble() * Math.PI * 2, out = 0.8 + r.nextDouble() * (0.7 + strength) * size;
        double x = c.x() + 0.5 + Math.cos(a) * out, z = c.z() + 0.5 + Math.sin(a) * out;
        double y = c.bottom() + 0.1 + r.nextDouble() * r.nextDouble() * 0.3 * c.height();
        if (!level.getBlockState(p.set((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z))).isAir()) return false;
        double v = (0.01 + 0.04 * strength) * size * (0.5 + r.nextDouble());
        mc.particleEngine.add(new MistParticle(level, x, y, z, Math.cos(a) * v, 0.015 + 0.05 * strength * r.nextDouble(), Math.sin(a) * v, strength, (float) size));
        statMist++;
        return true;
    }

    private static void drop(Falls.Fall f, double strength, RandomSource r, BlockPos.MutableBlockPos p) {
        Falls.Column c = f.columns().get(r.nextInt(f.columns().size()));
        double a = r.nextDouble() * Math.PI * 2, out = 0.7 + r.nextDouble() * (0.5 + strength);
        double x = c.x() + 0.5 + Math.cos(a) * out, z = c.z() + 0.5 + Math.sin(a) * out;
        if (!level.getBlockState(p.set((int) Math.floor(x), c.bottom(), (int) Math.floor(z))).isAir()) return;
        double v = 0.05 + 0.1 * strength;
        level.addParticle(ParticleTypes.SPLASH, x, c.bottom() + 0.1, z, Math.cos(a) * v, 0, Math.sin(a) * v);
    }

    private static void stats(long ns) {
        statSum += ns;
        statMax = Math.max(statMax, ns);
        if (++statTicks < 200) return;
        StringBuilder b = new StringBuilder();
        Vec3 eye = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        for (FallSound s : sounds) b.append(String.format(" [%.0f,%.0f,%.0f h%d w%d at %.0f: volume %.2f of %.2f, pitch %.2f, playing %s]", s.fall.x(), s.fall.y(), s.fall.z(),
                s.fall.height(), s.fall.width(), s.fall.distance(eye.x, eye.y, eye.z), s.loudness(), s.target, s.getPitch(), Minecraft.getInstance().getSoundManager().isActive(s)));
        EarthTerrain.LOGGER.info("Falls: {} us a tick, at most {}; {} falls, {} puffs in 200 ticks, {} sounds{}",
                String.format("%.1f", statSum / 1000.0 / statTicks), statMax / 1000, falls.size(), statMist, sounds.size(), b);
        statSum = statMax = 0;
        statTicks = statMist = 0;
    }
}
