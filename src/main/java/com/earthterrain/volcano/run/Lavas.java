package com.earthterrain.volcano.run;

import com.earthterrain.EarthTerrain;
import com.earthterrain.gen.core.Volcanoes.Volcano;
import com.earthterrain.gen.region.RegionManager;
import com.earthterrain.volcano.core.EruptionClock.Eruption;
import com.earthterrain.volcano.core.LavaCover;
import com.earthterrain.volcano.core.LavaFlow;
import com.earthterrain.volcano.core.PyroFlow;
import com.earthterrain.volcano.core.Vents;
import com.earthterrain.volcano.run.SavedLavas.Lava;
import com.mojang.serialization.Codec;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/**
 * Lava in the running world (G4.1.1.8). Each {@link LavaFlow} runs on at the pace of its eruption, whether its land is loaded or not; what it has laid and
 * how far that has cooled is then brought into the blocks of loaded chunks, under a budget. Other chunks get theirs when they load, however much later.
 */
public final class Lavas {
    /** Blocks a flow runs on and blocks changed in the world a tick at most, and nanoseconds after which each stops earlier. */
    private static final int RUNS = 400, CHANGES = 400, RUN_TIME = 1_500_000, CHANGE_TIME = 3_000_000;
    /** Blocks run on and blocks changed between two looks at the clock. A long walk over old lava lays little: {@link LavaFlow#step} goes 64 columns for each block. */
    private static final int RUN_PART = 4, CHANGE_PART = 48;
    /** Ticks of the eruption run at once while a flow catches up; chunks a tick looked at for cooling; flows kept. */
    private static final int LEAP = 20, COOLED = 4, KEPT = 64;

    private static final DeferredRegister<AttachmentType<?>> TYPES = DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, EarthTerrain.MODID);
    /** What a chunk has of the last flow that came over it. */
    private static final Supplier<AttachmentType<LavaCover>> COVER = TYPES.register("volcano_lava", () -> AttachmentType.builder(() -> new LavaCover(0))
            .serialize(Codec.BYTE_BUFFER.xmap(b -> {
                byte[] all = new byte[b.remaining()];
                b.duplicate().get(all);
                return LavaCover.fromBytes(all);
            }, c -> ByteBuffer.wrap(c.toBytes()))).build());

    private static final class Running {
        final Lava lava;
        final LavaLand land;
        /** Chunks that got new lava or have just loaded; loaded chunks still to be looked at for cooling in this round. */
        final Set<Long> fresh = new LinkedHashSet<>();
        final ArrayDeque<Long> round = new ArrayDeque<>();
        /** Set by the background thread that looks for the vent: the vent, or an empty array if there is none. */
        volatile int[] found;

        Running(Lava lava, LavaLand land) {
            this.lava = lava;
            this.land = land;
        }
    }

    /** Oldest first: a chunk is done with one before the next. */
    private static final List<Running> running = new ArrayList<>();
    private static final LongSet loaded = new LongOpenHashSet();
    private static volatile RegionManager world;
    private static boolean read;
    private static long lastTime = Long.MIN_VALUE;
    private static double millis, worst;

    private Lavas() {}

    static void register(IEventBus modBus, IEventBus game) {
        MoltenRock.register(modBus);
        TYPES.register(modBus);
        game.addListener((ChunkEvent.Load e) -> {
            if (!(e.getLevel() instanceof ServerLevel l) || l.dimension() != Level.OVERWORLD || !(e.getChunk() instanceof LevelChunk)) return;
            long k = e.getChunk().getPos().toLong();
            loaded.add(k);
            for (Running r : running) if (r.lava.flow != null && r.lava.flow.chunks().contains(k)) r.fresh.add(k);
        });
        game.addListener((ChunkEvent.Unload e) -> {
            if (e.getLevel() instanceof ServerLevel l && l.dimension() == Level.OVERWORLD) loaded.remove(e.getChunk().getPos().toLong());
        });
        game.addListener((ServerTickEvent.Post e) -> tick(e.getServer().overworld()));
        game.addListener((ServerStoppedEvent e) -> {
            for (Running r : running) r.land.close();
            running.clear();
            loaded.clear();
            world = null;
            read = false;
            lastTime = Long.MIN_VALUE;
            millis = worst = 0;
        });
    }

    /** Whether the lava of an eruption has begun, or is over. */
    static boolean has(ServerLevel level, long seed) {
        return SavedLavas.of(level).seen.contains(seed);
    }

    /** Where the lava of an eruption comes out now (x, y, z), or null if none does or that land is not known. */
    static int[] out(long seed) {
        for (Running r : running) {
            Lava l = r.lava;
            if (l.eruption.seed() == seed && l.flow != null && !l.flow.ended() && r.land.kind(l.vent[0], l.vent[1]) == com.earthterrain.volcano.core.Ground.Kind.OPEN)
                return new int[]{l.vent[0], r.land.height(l.vent[0], l.vent[1]), l.vent[1]};
        }
        return null;
    }

    /** Whether a flow still has to do with a place. */
    static boolean runs(BlockPos pos) {
        long k = ChunkPos.asLong(pos);
        for (Running r : running) if (r.lava.flow == null || r.lava.flow.chunks().contains(k)) return true;
        return false;
    }

    /** Lava begins to flow, or did so {@code ago} ticks of the day ago. */
    static void start(ServerLevel level, RegionManager rm, Volcano v, Eruption e, long ago) {
        SavedLavas s = SavedLavas.of(level);
        Lava l = new Lava(s.next++, v.key(), (int) Math.floor(v.x()), (int) Math.floor(v.z()), v.shield(), e);
        l.clock = Math.max(0, ago);
        s.saw(e.seed());
        s.all.add(l);
        s.setDirty();
        run(level, rm, l);
        if (running.size() > KEPT) end(level, running.get(0));
    }

    /** No more lava comes out in this eruption; what is out cools. */
    static void stop(ServerLevel level, long seed) {
        for (Running r : List.copyOf(running)) {
            if (r.lava.eruption.seed() != seed) continue;
            if (r.lava.flow == null) end(level, r); else r.lava.flow.stop();
        }
    }

    private static void run(ServerLevel level, RegionManager rm, Lava l) {
        world = rm;
        Running r = new Running(l, new LavaLand(level, rm));
        running.add(r);
        if (l.vent != null) {
            flow(r);
            return;
        }
        Volcano v = rm.noise.volcanoes.in(l.x - 2, l.z - 2, l.x + 3, l.z + 3).stream().filter(o -> o.key() == l.key).findFirst().orElse(null);
        if (v == null) r.found = new int[0];
        else Util.backgroundExecutor().execute(() -> find(rm, r, v, LavaLand.made(rm, null), System.nanoTime()));
    }

    /** Looks where the lava comes out, coming back later while that land is being made. */
    private static void find(RegionManager rm, Running r, Volcano v, MadeGround g, long since) {
        try {
            if (world != rm) return;
            boolean[] missing = {false};
            int[] vent = Vents.find(v, r.lava.eruption, new com.earthterrain.volcano.core.Ground() {
                public Kind kind(int x, int z) {
                    Kind k = g.kind(x, z);
                    missing[0] |= k == Kind.UNKNOWN;
                    return k;
                }

                public int height(int x, int z) { return g.height(x, z); }
            });
            if (vent == null && missing[0]) {
                CompletableFuture.delayedExecutor(500, TimeUnit.MILLISECONDS, Util.backgroundExecutor()).execute(() -> find(rm, r, v, g, since));
                return;
            }
            r.found = vent == null ? new int[0] : vent;
            EarthTerrain.LOGGER.info("Lava of the volcano at {} {}: {} after {} ms", r.lava.x, r.lava.z, vent == null ? "nowhere to come out" : "comes out at " + vent[0] + " " + vent[1],
                    (System.nanoTime() - since) / 1_000_000);
        } catch (Throwable t) {
            r.found = new int[0];
            EarthTerrain.LOGGER.error("Lava given up", t);
        }
    }

    private static void flow(Running r) {
        Lava l = r.lava;
        LavaFlow f = new LavaFlow(r.land, l.vent[0], l.vent[1], l.eruption.lava(), l.runny, l.eruption.seed());
        if (l.state != null) {
            try {
                f.read(new DataInputStream(new ByteArrayInputStream(l.state)));
            } catch (java.io.IOException e) {
                EarthTerrain.LOGGER.error("Saved lava cannot be read, it stays as it is", e);
                f.stop();
            }
            l.state = null;
        }
        l.flow = f;
        for (long k : f.chunks()) if (loaded.contains(k)) r.fresh.add(k);
    }

    private static void end(ServerLevel level, Running r) {
        r.land.close();
        running.remove(r);
        SavedLavas s = SavedLavas.of(level);
        s.all.remove(r.lava);
        s.setDirty();
    }

    private static void tick(ServerLevel level) {
        if (level == null) return;
        if (!read) {
            read = true;
            RegionManager rm = Volcanism.land(level);
            if (rm != null) for (Lava l : SavedLavas.of(level).all) run(level, rm, l);
        }
        // The day's time, so sleeping counts; if it is set back the lava just goes on from there.
        long time = level.getDayTime(), gone = lastTime == Long.MIN_VALUE ? 0 : Math.max(0, time - lastTime);
        lastTime = time;
        if (running.isEmpty()) return;
        long t0 = System.nanoTime();
        LavaBlocks blocks = new LavaBlocks(level, world);
        for (Running r : List.copyOf(running)) {
            Lava l = r.lava;
            l.clock += gone;
            if (l.flow == null) {
                int[] vent = r.found;
                if (vent == null) continue;
                if (vent.length == 0) {
                    end(level, r);
                    continue;
                }
                l.vent = vent;
                flow(r);
            }
            r.land.tick(level.getGameTime());
            if (!l.flow.ended()) forward(r, t0 + RUN_TIME);
        }
        long stop = System.nanoTime() + CHANGE_TIME;
        int left = CHANGES;
        for (int k = 0; k < running.size() && left > 0; k++) if (running.get(k).lava.flow != null) left = change(level, blocks, k, left, stop);
        for (Running r : List.copyOf(running)) if (r.lava.flow != null && r.lava.flow.ended() && r.lava.flow.chunks().isEmpty()) end(level, r);
        SavedLavas.of(level).setDirty();
        double ms = (System.nanoTime() - t0) / 1e6;
        millis += (ms - millis) * 0.02;
        worst = Math.max(worst * 0.999, ms);
    }

    /** Lets the flow run on to the present, in leaps if it is behind, so what came out long ago is as cold as it should be. */
    private static void forward(Running r, long stop) {
        Lava l = r.lava;
        int left = RUNS;
        while (true) {
            left -= l.flow.step(Math.min(left, RUN_PART), l.eruption.out(l.eruption.start() + l.ran / 24000.0), (int) Math.min(l.ran, Integer.MAX_VALUE), (x, y, z) -> {
                long k = ChunkPos.asLong(x >> 4, z >> 4);
                if (loaded.contains(k)) r.fresh.add(k);
            });
            if (l.flow.ended() || l.flow.waiting() || left <= 0 || System.nanoTime() > stop) return;
            if (!l.flow.resting()) continue;
            if (l.ran >= l.clock) return;
            l.ran = Math.min(l.clock, l.ran + LEAP);
        }
    }

    private static int change(ServerLevel level, LavaBlocks blocks, int n, int left, long stop) {
        Running r = running.get(n);
        // A copy: another mod may load a chunk when a block changes.
        for (long k : List.copyOf(r.fresh)) {
            if (left <= 0 || System.nanoTime() > stop) break;
            int part, done;
            do {
                part = Math.min(left, CHANGE_PART);
                done = sync(level, blocks, n, k, part);
                left -= Math.max(0, done);
            } while (done >= part && left > 0 && System.nanoTime() < stop);
            if (done < part && done >= 0 || !loaded.contains(k)) r.fresh.remove(k);
        }
        if (r.round.isEmpty() && level.getGameTime() % 20 == 0) for (long k : r.lava.flow.chunks()) if (loaded.contains(k)) r.round.add(k);
        for (int i = 0; i < COOLED && left > 0 && !r.round.isEmpty() && System.nanoTime() < stop; i++) left -= Math.max(0, sync(level, blocks, n, r.round.poll(), Math.min(left, CHANGE_PART)));
        return left;
    }

    /** Brings a chunk up to the flow. Blocks changed, or -1 if it cannot be done now. */
    private static int sync(ServerLevel level, LavaBlocks blocks, int n, long k, int budget) {
        Lava l = running.get(n).lava;
        int cx = ChunkPos.getX(k), cz = ChunkPos.getZ(k);
        LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
        if (chunk == null) return -1;
        // Burning a trunk or a build tells its neighbours, which would load their chunk.
        for (int i = 0; i < 4; i++) if (level.getChunkSource().getChunkNow(cx + (i - 1) % 2, cz + (i - 2) % 2) == null) return -1;
        for (int i = 0; i < n; i++) if (running.get(i).lava.flow != null && running.get(i).lava.flow.chunks().contains(k)) return -1; // older lava first
        LavaCover c = chunk.getExistingDataOrNull(COVER.get());
        if (c != null && (c.id > l.id || c.id == l.id && c.closed())) {
            if (l.flow.ended()) l.flow.drop(k);
            return 0;
        }
        if (c == null || c.id < l.id) chunk.setData(COVER.get(), c = new LavaCover(l.id));
        // Which streams it may cross has to be known first.
        if (Beds.get(world, k) == null) return -1;
        blocks.ago = l.clock;
        // A flow that has not caught up yet shows its lava as cold as it is by then.
        int done = c.sync(l.flow, cx, cz, Math.max(l.ran, l.flow.ended() ? l.clock : 0), budget, blocks);
        if (done < budget && l.flow.ended() && c.close(l.flow, cx, cz)) {
            l.flow.drop(k);
            chunk.setUnsaved(true);
        }
        if (done > 0) chunk.setUnsaved(true);
        return done;
    }

    /** For /tc volcano: where lava runs and what it costs the server thread, or null without any. */
    public static String about() {
        if (running.isEmpty()) return null;
        StringBuilder s = new StringBuilder(String.format(Locale.ROOT, "Lava: %.2f ms a tick lately, worst %.1f", millis, worst));
        for (Running r : running) {
            Lava l = r.lava;
            s.append(String.format(Locale.ROOT, "\n from the volcano at %d %d: ", l.x, l.z));
            if (l.flow == null) s.append("looking for a way out");
            else s.append(String.format(Locale.ROOT, "comes out at %d %d; %,d of %,d blocks on land, %,d lost in water, %s; %d chunks not done", l.vent[0], l.vent[1], l.flow.laid(), l.eruption.lava(),
                    l.flow.lost(), l.flow.ended() ? "no more comes" : l.flow.waiting() ? "waiting for land to be made" : "running", l.flow.chunks().size()));
        }
        return s.toString();
    }
}
