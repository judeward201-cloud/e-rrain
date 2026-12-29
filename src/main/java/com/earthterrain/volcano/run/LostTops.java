package com.earthterrain.volcano.run;

import com.earthterrain.EarthTerrain;
import com.earthterrain.flood.run.Floods;
import com.earthterrain.gen.chunk.ColumnSampler;
import com.earthterrain.gen.chunk.TerrainChunkGenerator;
import com.earthterrain.gen.core.BiomeGaps;
import com.earthterrain.gen.core.LostTop;
import com.earthterrain.gen.core.Volcanoes.Volcano;
import com.earthterrain.gen.region.RegionManager;
import com.earthterrain.volcano.run.SavedTops.Entry;
import com.earthterrain.weather.WeatherConfig;
import com.mojang.serialization.Codec;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import net.minecraft.Util;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/**
 * Volcanoes that blow their tops off, in the running world (G4.1.1.12). What is lost is written down once ({@link SavedTops}). New land is made in the new shape
 * ({@link RegionManager#lostTops()}); each chunk already there keeps how far it has been changed, and is brought up to date while loaded, under a budget, nearest to a
 * player first. A cloud of ash hides it from those who watch.
 */
public final class LostTops {
    /** Blocks changed a tick at most, and nanoseconds after which it stops earlier. */
    private static final int CHANGES = 4000, TIME = 8_000_000;
    /** Ticks the cloud grows before the land behind it changes, stays at least, and stays at most. */
    private static final int HIDES = 500, STAYS = 400, LONGEST = 12000;
    /** Days after which a top counts as lost while nobody looked. */
    private static final double PAST = 0.1;
    private static final int WHOLE = 256;
    private static final DeferredRegister<AttachmentType<?>> TYPES = DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, EarthTerrain.MODID);
    /** By volcano: columns of the chunk that have the new shape. */
    private static final Supplier<AttachmentType<Map<Long, Integer>>> DONE = TYPES.register("volcano_lost_tops", () -> AttachmentType.<Map<Long, Integer>>builder(() -> new HashMap<>())
            .serialize(Codec.LONG.listOf().xmap(l -> {
                Map<Long, Integer> m = new HashMap<>();
                for (int i = 0; i + 1 < l.size(); i += 2) m.put(l.get(i), l.get(i + 1).intValue());
                return m;
            }, m -> {
                List<Long> l = new ArrayList<>();
                m.forEach((k, n) -> {
                    l.add(k);
                    l.add((long) n);
                });
                return l;
            }), m -> !m.isEmpty()).build());

    private static final LongSet loaded = new LongOpenHashSet(), todo = new LongOpenHashSet();
    /** Volcanoes whose new shape is being worked out. */
    private static final Set<Long> working = new HashSet<>();
    /** Entries the land goes by already. */
    private static final Set<Long> out = new HashSet<>();
    private static volatile RegionManager world;
    private static long current = ChunkPos.INVALID_CHUNK_POS;
    private static TopBlocks blocks;
    private static long blocksOf;
    private static double millis, worst;

    private LostTops() {}

    static void register(IEventBus modBus, IEventBus game) {
        TYPES.register(modBus);
        // Before the first chunk is made.
        game.addListener((LevelEvent.Load e) -> {
            if (!(e.getLevel() instanceof ServerLevel l) || l.dimension() != Level.OVERWORLD || !(l.getChunkSource().getGenerator() instanceof TerrainChunkGenerator g)) return;
            world = g.manager();
            publish(l);
        });
        game.addListener((ChunkEvent.Load e) -> {
            if (!(e.getLevel() instanceof ServerLevel l) || l.dimension() != Level.OVERWORLD || !(e.getChunk() instanceof LevelChunk c)) return;
            loaded.add(c.getPos().toLong());
            if (next(c) != null) todo.add(c.getPos().toLong());
        });
        game.addListener((ChunkEvent.Unload e) -> {
            if (!(e.getLevel() instanceof ServerLevel l) || l.dimension() != Level.OVERWORLD) return;
            long k = e.getChunk().getPos().toLong();
            loaded.remove(k);
            todo.remove(k);
            if (k == current) drop();
        });
        game.addListener((ServerTickEvent.Post e) -> tick(e.getServer().overworld()));
        game.addListener((ServerStoppedEvent e) -> {
            loaded.clear();
            todo.clear();
            working.clear();
            out.clear();
            world = null;
            millis = worst = 0;
            drop();
        });
    }

    private static void drop() {
        current = ChunkPos.INVALID_CHUNK_POS;
        blocks = null;
    }

    /** A chunk was just made with these tops gone: nothing is left to do in it. Any thread. */
    public static void made(ChunkAccess chunk, List<LostTop> tops) {
        ChunkPos p = chunk.getPos();
        for (LostTop t : tops) if (t.touches(p.getMinBlockX(), p.getMinBlockZ(), p.getMaxBlockX(), p.getMaxBlockZ())) chunk.getData(DONE.get()).put(t.key(), WHOLE);
    }

    /** The first top that a chunk does not show the loss of yet, or null. */
    private static LostTop next(LevelChunk c) {
        RegionManager rm = world;
        if (rm == null || rm.lostTops().isEmpty()) return null;
        ChunkPos p = c.getPos();
        Map<Long, Integer> done = c.getExistingDataOrNull(DONE.get());
        for (LostTop t : rm.lostTops())
            if (t.touches(p.getMinBlockX(), p.getMinBlockZ(), p.getMaxBlockX(), p.getMaxBlockZ()) && (done == null || done.getOrDefault(t.key(), 0) < WHOLE)) return t;
        return null;
    }

    /** Lets the land go by all tops whose time has come. */
    private static List<Entry> publish(ServerLevel level) {
        List<Entry> fresh = new ArrayList<>();
        List<LostTop> tops = new ArrayList<>();
        for (Entry e : SavedTops.of(level).all) {
            if (e.from() > level.getGameTime()) continue;
            tops.add(e.top());
            if (out.add(e.top().key())) fresh.add(e);
        }
        if (!fresh.isEmpty()) world.lostTops(tops);
        return fresh;
    }

    static Entry get(ServerLevel level, long key) {
        return SavedTops.of(level).get(key);
    }

    /** Whether the land goes by a loss, and all of it that is loaded has changed. */
    static boolean settled(Entry e) {
        return out.contains(e.top().key()) && left(e.top()) == 0;
    }

    private static int left(LostTop t) {
        int n = 0;
        for (long k : todo) {
            int x = ChunkPos.getX(k) << 4, z = ChunkPos.getZ(k) << 4;
            if (t.touches(x, z, x + 15, z + 15)) n++;
        }
        return n;
    }

    /** Whether the cloud that hides the mountain stands now. */
    static boolean hidden(ServerLevel level, Entry e) {
        long t = level.getGameTime() - e.from();
        return e.seen() && t < LONGEST && (t < STAYS || !settled(e));
    }

    /** Whether an eruption still has to be asked whether it takes the top off. */
    static boolean open(ServerLevel level, long key, long eruption) {
        SavedTops s = SavedTops.of(level);
        return s.get(key) == null && !s.spared.contains(eruption) && !working.contains(key);
    }

    /** Whether a loaded chunk still has land that is to go. */
    static boolean waits(long chunk) {
        return todo.contains(chunk);
    }

    static double since(ServerLevel level) {
        return SavedTops.of(level).since;
    }

    /** Whether a block at a place would hang over a bowl: for lava that was on its way there. */
    static boolean above(int x, int y, int z) {
        RegionManager rm = world;
        if (rm == null) return false;
        for (LostTop t : rm.lostTops()) if (t.touches(x, z, x, z) && t.cap(x, z) < y - 8) return true;
        return false;
    }

    /** A volcano loses its top as soon as its new shape is worked out: on a background thread, that waits for no region. */
    static void lose(ServerLevel level, RegionManager rm, Volcano v, long eruption, double day) {
        if (!open(level, v.key(), eruption)) return;
        working.add(v.key());
        world = rm;
        Util.backgroundExecutor().execute(() -> find(level, rm, v, eruption, day, new ColumnSampler(rm), System.nanoTime()));
    }

    private static void find(ServerLevel level, RegionManager rm, Volcano v, long eruption, double day, ColumnSampler sampler, long since) {
        if (world != rm) return;
        LostTop top;
        try {
            int margin = (BiomeGaps.ASK + 3) * rm.settings.cellSize();
            ColumnSampler.Column c = new ColumnSampler.Column();
            top = LostTop.of(v, eruption, (x, z) -> {
                if (!rm.requestArea(x, z, x, z, margin).isDone()) return Double.NaN;
                sampler.sample(x, z, c);
                return Math.max(c.surfaceY, c.waterTop);
            });
        } catch (Throwable t) {
            EarthTerrain.LOGGER.error("The volcano at {} {} keeps its top: no shape for it", (int) v.x(), (int) v.z(), t);
            return; // stays in "working": not tried again until the next start
        }
        if (top == null) CompletableFuture.delayedExecutor(500, TimeUnit.MILLISECONDS, Util.backgroundExecutor()).execute(() -> find(level, rm, v, eruption, day, sampler, since));
        else level.getServer().execute(() -> {
            if (world == rm) found(level, v, top, eruption, day, (System.nanoTime() - since) / 1_000_000);
        });
    }

    private static void found(ServerLevel level, Volcano v, LostTop top, long eruption, double day, long ms) {
        working.remove(v.key());
        SavedTops s = SavedTops.of(level);
        if (s.get(v.key()) != null) return;
        if (!WeatherConfig.destroyBuilds() && built(level, top)) {
            s.spared.add(eruption);
            s.setDirty();
            EarthTerrain.LOGGER.info("The volcano at {} {} keeps its top: a build stands on it and destroyBuilds is off", (int) v.x(), (int) v.z());
            return;
        }
        boolean seen = Volcanism.day(level) - day < PAST;
        s.all.add(new Entry(top, eruption, day, level.getGameTime() + (seen ? HIDES : 0), seen, Lavas.has(level, eruption)));
        s.setDirty();
        EarthTerrain.LOGGER.info("The volcano at {} {} loses its top ({}); floor at Y {}, opens toward {} {}, worked out in {} ms", (int) v.x(), (int) v.z(), seen ? "now" : "long ago", (int) top.floor(),
                String.format(Locale.ROOT, "%.2f", top.ux()), String.format(Locale.ROOT, "%.2f", top.uz()), ms);
        if (seen) for (int n = 0; n < 3; n++) level.playSound(null, v.x(), top.floor(), v.z(), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.AMBIENT, 100, 0.5f + 0.05f * n);
        Volcanism.changed(level, v.key());
    }

    private static boolean built(ServerLevel level, LostTop top) {
        List<int[]> found = new ArrayList<>();
        for (long k : loaded) {
            int x = ChunkPos.getX(k), z = ChunkPos.getZ(k);
            LevelChunk c = top.touches(x << 4, z << 4, (x << 4) + 15, (z << 4) + 15) ? level.getChunkSource().getChunkNow(x, z) : null;
            if (c != null) TopBlocks.builds(c, top, found);
            found.removeIf(b -> top.cap(b[0], b[1]) == LostTop.NONE); // beside the rubble it only stays free of it
            if (!found.isEmpty()) return true;
        }
        return false;
    }

    private static void tick(ServerLevel level) {
        if (level == null || world == null) return;
        if (SavedTops.of(level).all.size() > out.size()) for (Entry e : publish(level)) falls(level, e);
        if (todo.isEmpty()) return;
        long t0 = System.nanoTime(), stop = t0 + TIME;
        int left = CHANGES;
        while (left > 0 && System.nanoTime() < stop) {
            if (current == ChunkPos.INVALID_CHUNK_POS && (current = nearest(level)) == ChunkPos.INVALID_CHUNK_POS) break;
            left -= change(level, left, stop);
        }
        double ms = (System.nanoTime() - t0) / 1e6;
        millis += (ms - millis) * 0.02;
        worst = Math.max(worst * 0.999, ms);
    }

    /** The moment the mountain goes. */
    private static void falls(ServerLevel level, Entry e) {
        LostTop t = e.top();
        for (long k : loaded) {
            LevelChunk c = level.getChunkSource().getChunkNow(ChunkPos.getX(k), ChunkPos.getZ(k));
            if (c != null && next(c) != null) todo.add(k);
        }
        Lavas.stop(level, e.eruption());
        Beds.forget();
        Volcanism.changed(level, t.key());
        Floods.landChanged();
        if (!e.seen()) return;
        List<LivingEntity> on = new ArrayList<>();
        for (Entity o : level.getAllEntities()) if (o instanceof LivingEntity l && l.isAlive() && t.cap(l.getBlockX(), l.getBlockZ()) < l.getBlockY()) on.add(l);
        for (LivingEntity l : on) l.hurt(level.damageSources().explosion(null, null), 60);
    }

    /** The chunk nearest to a player that can be changed now. */
    private static long nearest(ServerLevel level) {
        long best = ChunkPos.INVALID_CHUNK_POS;
        double least = Double.MAX_VALUE;
        for (long k : todo) {
            int x = ChunkPos.getX(k), z = ChunkPos.getZ(k);
            double d = Double.MAX_VALUE / 2;
            for (ServerPlayer p : level.players()) d = Math.min(d, p.distanceToSqr((x << 4) + 8, p.getY(), (z << 4) + 8));
            if (d < least && Flows.surrounded(level, x, z)) {
                least = d;
                best = k;
            }
        }
        return best;
    }

    /** Goes on with the {@link #current} chunk; blocks changed, at least 1. */
    private static int change(ServerLevel level, int budget, long stop) {
        LevelChunk c = level.getChunkSource().getChunkNow(ChunkPos.getX(current), ChunkPos.getZ(current));
        LostTop t = c == null ? null : next(c);
        if (t == null) {
            todo.remove(current);
            drop();
            return 1;
        }
        if (!Flows.surrounded(level, c.getPos().x, c.getPos().z)) {
            drop();
            return 1;
        }
        if (blocks == null || blocksOf != t.key()) {
            blocks = new TopBlocks(level, c, t, world.seed);
            blocksOf = t.key();
        }
        Map<Long, Integer> done = c.getData(DONE.get());
        int n = done.getOrDefault(t.key(), 0), changes = 1;
        while (n < WHOLE && changes < budget && System.nanoTime() < stop) changes += blocks.column(n++);
        done.put(t.key(), n);
        c.setUnsaved(true);
        if (n == WHOLE) blocks = null;
        return changes;
    }

    /** For /tc volcano: what is still to be changed and what that costs, or null without any. */
    public static String about() {
        return todo.isEmpty() ? null : String.format(Locale.ROOT, "Lost tops: %d loaded chunks still to change; %.2f ms a tick lately, worst %.1f", todo.size(), millis, worst);
    }
}
