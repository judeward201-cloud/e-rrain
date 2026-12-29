package com.earthterrain.volcano.run;

import com.earthterrain.EarthTerrain;
import com.earthterrain.gen.core.LostTop;
import com.earthterrain.gen.chunk.ColumnSampler;
import com.earthterrain.gen.core.BiomeGaps;
import com.earthterrain.gen.core.Volcanoes.Volcano;
import com.earthterrain.gen.region.RegionManager;
import com.earthterrain.volcano.core.PyroFlow;
import com.earthterrain.volcano.core.StreamPlan;
import com.earthterrain.volcano.run.SavedFlows.Flow;
import com.mojang.serialization.Codec;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.IntBinaryOperator;
import java.util.function.Supplier;
import net.minecraft.Util;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/**
 * Pyroclastic flows in the running world (G4.1.1.13). Their way is worked out on a background thread before they break out; then the server
 * only looks up when it comes where: it burns and lays ash in loaded chunks under a budget, in others when they load, and hurts who is in it.
 */
public final class Flows {
    /** Columns changed a tick at most, and nanoseconds after which it stops earlier; parcel steps between two looks whether to stop; ticks between two rounds of harm. */
    private static final int COLUMNS = 1200, TIME = 5_000_000, STEPS = 50_000, HARM = 10;
    /** Ticks from the way being known to the outbreak; quarter seconds the cloud lies over a place after the last parcel. */
    private static final int AHEAD = 100, LINGERS = 24;
    /** Ticks after which land that loads gets no ash of an old flow any more, and flows kept. */
    private static final long OLD = 40 * 24000;
    /** Ticks from the outbreak in which no water freezes where a flow goes: the ground there is hot. */
    private static final long WARM = 12000;
    private static final int KEPT = 12;

    private static final DeferredRegister<AttachmentType<?>> TYPES = DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, EarthTerrain.MODID);
    /** The id of the last flow a chunk is done with. */
    private static final Supplier<AttachmentType<Long>> DONE = TYPES.register("volcano_flow", () -> AttachmentType.builder(() -> 0L).serialize(Codec.LONG).build());

    /** A chunk still to be changed, and which of its cells are. */
    private static final class Work {
        final long chunk;
        int cells;

        Work(long chunk) {
            this.chunk = chunk;
        }
    }

    /** A saved flow whose way is being worked out or known. */
    private static final class Running {
        Flow flow;
        volatile PyroFlow way;
        volatile boolean failed;
        /** Whether the chunks that were loaded before its way was known are in {@link #work}. */
        boolean placed;
        final Map<Long, Work> work = new HashMap<>();
        final Set<UUID> told = new HashSet<>();

        Running(Flow flow) {
            this.flow = flow;
        }

        boolean out() {
            return way != null && flow.start() != SavedFlows.SOON;
        }

        /** Quarter seconds since the outbreak. */
        long time(long now) {
            return (now - flow.start()) / (20 / PyroFlow.PER_SECOND);
        }

        boolean moving(long now) {
            return out() && now >= flow.start() && time(now) <= way.over() + LINGERS;
        }
    }

    /** Oldest first: a chunk is done with one before the next. */
    private static final List<Running> running = new ArrayList<>();
    private static final LongSet loaded = new LongOpenHashSet();
    /** The generation of threads that may still go on. */
    private static volatile RegionManager world;
    private static boolean read;
    private static double millis, worst;

    private Flows() {}

    static void register(IEventBus modBus, IEventBus game) {
        TYPES.register(modBus);
        game.addListener((ChunkEvent.Load e) -> {
            if (!(e.getLevel() instanceof ServerLevel l) || l.dimension() != Level.OVERWORLD || !(e.getChunk() instanceof LevelChunk)) return;
            long k = e.getChunk().getPos().toLong();
            loaded.add(k);
            for (Running r : running) add(r, k);
        });
        game.addListener((ChunkEvent.Unload e) -> {
            if (!(e.getLevel() instanceof ServerLevel l) || l.dimension() != Level.OVERWORLD) return;
            long k = e.getChunk().getPos().toLong();
            loaded.remove(k);
            for (Running r : running) r.work.remove(k);
        });
        // Their client forgets the flows with the old level.
        game.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> forget(e.getEntity().getUUID()));
        game.addListener((PlayerEvent.PlayerChangedDimensionEvent e) -> forget(e.getEntity().getUUID()));
        game.addListener((ServerTickEvent.Post e) -> tick(e.getServer().overworld()));
        game.addListener((ServerStoppedEvent e) -> {
            running.clear();
            loaded.clear();
            world = null;
            read = false;
        });
    }

    private static void forget(UUID player) {
        for (Running r : running) r.told.remove(player);
    }

    private static void add(Running r, long chunk) {
        PyroFlow.Chunk hit = r.out() ? r.way.chunks().get(chunk) : null;
        if (hit == null) return;
        r.work.computeIfAbsent(chunk, Work::new);
        // Asked for now, so its streams are known when the flow comes.
        if (world != null && fills(hit)) Beds.get(world, chunk);
    }

    /** Whether a flow went over this chunk a short while ago, so nothing freezes there. */
    public static boolean warm(long chunk, long now) {
        for (Running r : running) if (r.out() && now >= r.flow.start() && now < r.flow.start() + WARM && r.way.chunks().containsKey(chunk)) return true;
        return false;
    }

    /** Whether a flow on its way or still to be shown has to do with a loaded chunk. */
    static boolean comes(long chunk) {
        for (Running r : running) if (r.work.containsKey(chunk)) return true;
        return false;
    }

    /** For {@link Mudflows}: the flows whose way is known and that have a time to break out, or did. */
    static void each(java.util.function.BiConsumer<Flow, PyroFlow> to) {
        for (Running r : running) if (r.out()) to.accept(r.flow, r.way);
    }

    /** Whether the eruption with this seed has sent its flow already. */
    static boolean has(ServerLevel level, long key, long seed) {
        for (Flow f : SavedFlows.of(level).all) if (f.key() == key && f.seed() == seed) return true;
        return false;
    }

    /** A flow breaks out as soon as its way is known, or did so {@code ago} ticks ago. */
    static void start(ServerLevel level, RegionManager rm, Volcano v, long seed, long ago) {
        SavedFlows s = SavedFlows.of(level);
        Flow f = new Flow(s.next++, v.key(), (int) Math.floor(v.x()), (int) Math.floor(v.z()), seed, SavedFlows.SOON, level.getGameTime() - ago);
        s.all.add(f);
        s.setDirty();
        run(rm, f);
    }

    private static void run(RegionManager rm, Flow f) {
        world = rm;
        Running r = new Running(f);
        running.add(r);
        Volcano v = rm.noise.volcanoes.in(f.x() - 2, f.z() - 2, f.x() + 3, f.z() + 3).stream().filter(o -> o.key() == f.key()).findFirst().orElse(null);
        if (v == null) {
            r.failed = true;
            return;
        }
        double deeper = rm.lostTops().stream().anyMatch(t -> t.key() == v.key()) ? LostTop.DEEP * v.height() : 0;
        Util.backgroundExecutor().execute(() -> go(rm, r, new PyroFlow(v, f.seed(), new FlowLand(rm), deeper), System.nanoTime()));
    }

    /** Works out a way, coming back later while its land is being made. */
    private static void go(RegionManager rm, Running r, PyroFlow way, long since) {
        try {
            while (world == rm && way.step(STEPS)) { }
            if (world != rm) return;
            if (way.done()) {
                r.way = way;
                EarthTerrain.LOGGER.info("Pyroclastic flow of the volcano at {} {}: way known after {} ms, {} chunks, {} s", r.flow.x(), r.flow.z(),
                        (System.nanoTime() - since) / 1_000_000, way.chunks().size(), way.over() / PyroFlow.PER_SECOND);
            } else {
                java.util.concurrent.CompletableFuture.delayedExecutor(500, java.util.concurrent.TimeUnit.MILLISECONDS, Util.backgroundExecutor())
                        .execute(() -> go(rm, r, way, since));
            }
        } catch (Throwable t) {
            r.failed = true;
            EarthTerrain.LOGGER.error("Pyroclastic flow given up", t);
        }
    }

    private static void tick(ServerLevel level) {
        if (level == null) return;
        if (!read) {
            read = true;
            RegionManager rm = Volcanism.land(level);
            if (rm != null) for (Flow f : SavedFlows.of(level).all) run(rm, f);
        }
        if (running.isEmpty()) return;
        long t0 = System.nanoTime(), now = level.getGameTime();
        for (int k = 0; k < running.size(); k++) {
            Running r = running.get(k);
            if (r.way == null || r.placed) continue;
            if (r.flow.start() == SavedFlows.SOON) begin(level, r, now);
            for (long c : loaded) add(r, c);
            r.placed = true;
        }
        burn(level, now);
        if (now % HARM == 0) for (Running r : running) if (r.moving(now)) harm(level, r, r.time(now));
        if (now % 20 == 0) {
            for (Running r : running) if (r.moving(now)) tell(level, r);
            prune(level, now);
        }
        double ms = (System.nanoTime() - t0) / 1e6;
        millis += (ms - millis) * 0.02;
        worst = Math.max(worst * 0.999, ms);
    }

    private static void begin(ServerLevel level, Running r, long now) {
        Flow f = r.flow;
        // One that was due long ago went down unseen.
        long start = now - f.since() > 4000 ? f.since() : now + AHEAD;
        r.flow = new Flow(f.id(), f.key(), f.x(), f.z(), f.seed(), start, f.since());
        SavedFlows s = SavedFlows.of(level);
        s.all.replaceAll(o -> o.id() == f.id() ? r.flow : o);
        s.setDirty();
    }

    private static void prune(ServerLevel level, long now) {
        SavedFlows s = SavedFlows.of(level);
        for (Iterator<Running> it = running.iterator(); it.hasNext(); ) {
            Running r = it.next();
            if (!r.failed && !(r.out() && (now - r.flow.start() > OLD || running.size() > KEPT && !r.moving(now) && now > r.flow.start()))) continue;
            it.remove();
            if (r.failed) continue; // tried again at the next start
            s.all.removeIf(f -> f.id() == r.flow.id());
            s.setDirty();
        }
    }

    private static void burn(ServerLevel level, long now) {
        RegionManager rm = world;
        if (rm == null) return;
        ColumnSampler sampler = new ColumnSampler(rm);
        ColumnSampler.Column column = new ColumnSampler.Column();
        IntBinaryOperator water = (x, z) -> {
            sampler.prepareRivers(x, z, x, z);
            sampler.sample(x, z, column);
            return column.waterTop;
        };
        int margin = (BiomeGaps.ASK + 3) * rm.settings.cellSize();
        int left = COLUMNS;
        long stop = System.nanoTime() + TIME;
        for (int k = 0; k < running.size() && left > 0; k++) {
            Running r = running.get(k);
            if (r.way == null && !r.failed && r.flow.start() != SavedFlows.SOON) break; // after a restart: its ash comes before that of later ones
            if (r.work.isEmpty() || now < r.flow.start()) continue;
            long time = r.time(now);
            // A copy: changing blocks can load a neighbouring chunk at once, which adds to the work.
            for (Work w : List.copyOf(r.work.values())) {
                if (left <= 0) break;
                int cx = ChunkPos.getX(w.chunk), cz = ChunkPos.getZ(w.chunk);
                LevelChunk c = level.getChunkSource().getChunkNow(cx, cz);
                if (c == null || !surrounded(level, cx, cz) || earlier(k, w.chunk)) continue;
                Long done = c.getExistingDataOrNull(DONE.get());
                if (done != null && done >= r.flow.id()) {
                    r.work.remove(w.chunk);
                    continue;
                }
                // The water's level is read from the land's maps, which must be there: never waited for.
                if (!rm.requestArea(cx << 4, cz << 4, (cx << 4) + 15, (cz << 4) + 15, margin).isDone()) continue;
                PyroFlow.Chunk hit = r.way.chunks().get(w.chunk);
                StreamPlan plan = null;
                if (fills(hit) && (plan = Beds.get(rm, w.chunk)) == null) continue;
                boolean all = true;
                for (int cell = 0; cell < 16; cell++) {
                    if (hit.from[cell] < 0 || (w.cells >> cell & 1) != 0) continue;
                    if (hit.from[cell] > time || left <= 0 || System.nanoTime() > stop) {
                        left = hit.from[cell] > time ? left : 0;
                        all = false;
                        continue;
                    }
                    w.cells |= 1 << cell;
                    left -= 16;
                    for (int n = 0; n < 16; n++) FlowGround.column(level, (cx << 4) + cell % 4 * 4 + n % 4, (cz << 4) + cell / 4 * 4 + n / 4, hit.speed[cell], hit.ash(cell), water);
                    if (plan != null) left -= Buryings.flow(level, c, plan, cell, hit.parcels(cell), hit.ash(cell), now - r.flow.start());
                }
                if (!all) continue;
                c.setData(DONE.get(), r.flow.id());
                c.setUnsaved(true);
                r.work.remove(w.chunk);
            }
        }
    }

    /** Whether enough of it comes through a chunk to fill water. */
    private static boolean fills(PyroFlow.Chunk hit) {
        for (int cell = 0; cell < 16; cell++) if (hit.parcels(cell) >= StreamPlan.LEAST) return true;
        return false;
    }

    /** Whether the chunks round one are there: a block that goes at its edge would otherwise load or make its neighbour at once, for seconds. */
    static boolean surrounded(ServerLevel level, int cx, int cz) {
        for (int i = -1; i <= 1; i++) for (int j = -1; j <= 1; j++) if (level.getChunkSource().getChunkNow(cx + i, cz + j) == null) return false;
        return true;
    }

    private static boolean earlier(int k, long chunk) {
        for (int i = 0; i < k; i++) if (running.get(i).work.containsKey(chunk)) return true;
        return false;
    }

    private static void harm(ServerLevel level, Running r, long time) {
        List<LivingEntity> in = new ArrayList<>();
        for (Entity e : level.getAllEntities()) {
            if (e instanceof LivingEntity l && l.isAlive() && !l.isSpectator() && over(r, l, time) >= 0) in.add(l);
        }
        for (LivingEntity l : in) {
            float a = FlowGround.harm(level, l, r.way.chunks().get(l.chunkPosition().toLong()), over(r, l, time));
            if (a <= 0) continue;
            if (l.hurt(level.damageSources().inFire(), a * HARM / 20)) l.igniteForSeconds(3);
        }
    }

    /** The cell of the flow somebody is in now, or -1. */
    private static int over(Running r, Entity e, long time) {
        PyroFlow.Chunk c = r.way.chunks().get(e.chunkPosition().toLong());
        if (c == null) return -1;
        int cell = (e.getBlockZ() >> 2 & 3) * 4 + (e.getBlockX() >> 2 & 3);
        return c.from[cell] >= 0 && time >= c.from[cell] && time <= c.to[cell] + LINGERS ? cell : -1;
    }

    private static void tell(ServerLevel level, Running r) {
        for (ServerPlayer p : level.players()) {
            if (Math.hypot(p.getX() - r.flow.x(), p.getZ() - r.flow.z()) > Volcanism.REACH || !r.told.add(p.getUUID())) continue;
            PacketDistributor.sendToPlayer(p, new FlowSync(r.flow.id(), r.flow.start(), r.way.tracks()));
        }
    }

    /** For /tc volcano: what flows cost the server thread, or null without any. */
    public static String cost() {
        if (running.isEmpty()) return null;
        int chunks = 0;
        for (Running r : running) chunks += r.work.size();
        return String.format(Locale.ROOT, "Pyroclastic flows known: %d, %d loaded chunks still to change; %.2f ms a tick lately, worst %.1f", running.size(), chunks, millis, worst);
    }
}
